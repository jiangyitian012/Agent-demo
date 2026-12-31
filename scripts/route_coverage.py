"""按 Spring 控制器声明汇总本机 HTTP 回归覆盖。只记录模板路径与响应状态，不记录真实 ID、参数或内容。"""
import argparse
from collections import Counter
from datetime import datetime
from functools import lru_cache
import json
import os
from pathlib import Path
import re
import threading
from urllib.parse import urlsplit


ROOT = Path(__file__).resolve().parents[1]
TESTS = ROOT / ".run"
# 并发确认会在多个线程触发响应回调，整行写入同一份测试报告要串行。
REPORT_LOCK = threading.Lock()


@lru_cache(maxsize=1)
def mappings():
    """解析当前项目实际使用的单路径控制器注解，固定路径优先匹配动态参数。"""
    paths = []
    for src in sorted((ROOT / "backend/src/main/java/com/aic4j/controller").rglob("*Controller.java")):
        code = src.read_text("utf-8")
        match = re.search(r'^@RequestMapping\("([^"]*)"\)', code, re.M)
        base = match[1] if match else ""
        methods = re.findall(r'^\s*@(Post|Delete|Patch|Put|Get)Mapping(?:\((?:value\s*=\s*|path\s*=\s*)?"([^"]*)")?', code, re.M)
        for verb, suffix in methods:
            path = base + suffix
            assert path.startswith("/api/") and "//" not in path
            pattern = "/".join("[^/]+" if part.startswith("{") else re.escape(part) for part in path.split("/"))
            paths.append((verb.upper(), path, re.compile(pattern), src.stem.removesuffix("Controller")))
    assert len({(m, p) for m, p, _, _ in paths}) == len(paths)
    return sorted(paths, key=shape)


def shape(route):
    """静态段较多者优先，例如 /skills/runs 比 /skills/{id} 更具体。"""
    return route[1].count("{"), route[1], route[0]


def report_path(name):
    if not re.fullmatch("[a-zA-Z0-9_-]{1,64}", name):
        raise ValueError("报告编号只允许字母、数字、下划线和短横线")
    return TESTS / ("routes-" + name + ".jsonl")


def record(response, *args, **kwargs):
    """由回归测试的 requests 会话触发。没有显式指定编号时不写入报告。"""
    name = os.getenv("AIC4J_TEST_AUDIT")
    if not name:
        return
    url = urlsplit(response.url)
    if url.netloc != "127.0.0.1:18115":
        return
    for verb, path, pattern, module in mappings():
        if response.request.method == verb and pattern.fullmatch(url.path):
            with REPORT_LOCK, report_path(name).open("a", encoding="utf-8") as output:
                output.write(json.dumps([verb, path, response.status_code]) + "\n")
            break


def status_text(values):
    """状态码按数字排序，只在核对后记录聚合次数。"""
    return "、".join(f"{code} × {values[code]}" for code in sorted(values)) or "未请求"


def write_report(name, rows, total, success, failures):
    """报告始终写入忽略目录，发布前人工核对。禁止记录真实 URL、查询参数和请求正文。"""
    target = report_path(name).with_suffix(".md")
    lines = [
        "# 接口回归清单", "",
        f"按 HTTP 方法和 Spring 控制器路径模板去重，共 {len(rows)} 条。"
        f"其中 {success} 条至少有一次 2xx 响应，共记录 {sum(total.values())} 次请求，5xx 共 {failures} 次。", "",
        "来源为隔离测试中经 Vite 代理发送的 Python HTTP 请求。表内只收录方法、模板和状态码。"
        "浏览器交互、后台任务、模型和工具的出站请求由单独的测试验证，不计入这里。", "",
        "4xx 包括主动验证参数校验、身份失效、越权、冲突重放和限流。"
        "成功响应表明该入口至少有一条可执行路径，无法推导每个分支、权限组合和供应商都已覆盖。", "",
        "汇总为 " + status_text(total) + "。", ""
    ]
    grouped = {}
    for verb, path, _, module in mappings():
        grouped.setdefault(module, []).append((path, verb))
    for module in sorted(grouped):
        lines.extend([f"## {module}Controller", "", "| 方法 | 路径模板 | 响应码与次数 |", "|---|---|---|"])
        for path, verb in sorted(grouped[module]):
            lines.append(f"| {verb} | `{path}` | {status_text(rows[verb, path])} |")
        lines.append("")
    target.write_text("\n".join(lines), encoding="utf8")


def summarize(names, output=None, strict=False, optional=()):
    """区分成功返回、只验证了拒绝分支、尚无证据。拒绝重复计入同一组结果。"""
    if len(set(names)) != len(names):
        raise ValueError("重复的测试编号")
    rows = {(verb, path): Counter() for verb, path, _, _ in mappings()}
    total = Counter()
    for name in names:
        for line in report_path(name).read_text("utf8").splitlines():
            verb, path, status = json.loads(line)
            if (verb, path) not in rows or type(status) is not int or not 100 <= status <= 599:
                raise ValueError("状态码错误或报告包含当前版本不存在的路由")
            rows[verb, path][status] += 1
            total[status] += 1
    success = 0
    missing = set()
    for (verb, path), values in rows.items():
        if any(200 <= code < 300 for code in values):
            success += 1
        else:
            missing.add((verb, path))
            print(verb, path, sorted(values))
    failures = sum(n for code, n in total.items() if code >= 500)
    print(f"路由数 {len(rows)}，已请求 {sum(bool(v) for v in rows.values())}，有 2xx 响应 {success}，5xx 次数 {failures}")
    print(status_text(total))
    if strict and (missing.difference(optional) or not rows or failures):
        raise SystemExit("存在未覆盖的路由或服务端失败")
    if output:
        write_report(output, rows, total, success, failures)
        # 仅生成完整回归的界面摘要。保留在隔离目录，人工核对后再随文档发布。
        # 汇总中没有接口地址、租户标识、响应体或头信息，不读取实时生产数据。
        if strict and rows and not missing and not failures:
            last = max(report_path(name).stat().st_mtime for name in names)
            summary = {"date": datetime.fromtimestamp(last).date().isoformat(),
                       "routes": len(rows), "passed": success, "statuses": dict(sorted(total.items()))}
            target = report_path(output).with_suffix(".summary.json")
            target.write_text(json.dumps(summary, indent=2) + "\n", encoding="utf8")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("names", nargs="+", help="已完成测试的审计编号")
    parser.add_argument("--markdown", help="生成 .run/routes-编号.md")
    parser.add_argument("--require-all", action="store_true", help="存在未成功路由或 5xx 时判定失败")
    params = parser.parse_args()
    summarize(params.names, params.markdown, params.require_all)
