"""构建并回归一次可交付的 JAR 和控制台，默认不连接模型厂商。详见 docs/接入改造与回归验收.md。"""
import argparse
import os
from pathlib import Path
import re
import secrets
import shutil
import subprocess
import sys
import tempfile

import pymysql

from graph_v2_smoke import Checkpoints, ROOT, local_database
from route_coverage import summarize


def executable(name):
    """不从项目路径推断工具位置，缺少依赖时在创建测试库前停止。"""
    path = shutil.which(name)
    if not path:
        raise RuntimeError("找不到命令 " + name)
    return path


def run(args, env, cwd=ROOT):
    """所有凭据仅通过环境或原配置文件传递，不拼入命令行。"""
    subprocess.run(args, cwd=cwd, check=True, env=env)


def backend(env, mvn, offline):
    """只处理本次创建且带有唯一所有权记录的库。遇到并发连接或标记变化时保留现场。"""
    store = Checkpoints(11)
    if store.redis("DBSIZE") != 0:
        raise RuntimeError("Redis DB11 非空，已取消 Java 集成测试")
    name = "aic4j_it_" + secrets.token_hex(8)
    namespace = "it_" + secrets.token_hex(10)
    marker = secrets.token_hex(16)
    if not re.fullmatch("aic4j_it_[a-f0-9]{16}", name):
        raise RuntimeError("临时数据库命名错误")
    with tempfile.TemporaryDirectory(dir=ROOT / ".run", prefix=name) as folder, pymysql.connect(
            host="127.0.0.1", port=3307, user=env["DB_USER"], password=env["DB_PASSWORD"], autocommit=True) as db:
        with db.cursor() as sql:
            sql.execute("CREATE DATABASE " + name + " CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci")
            sql.execute("CREATE TABLE " + name + ".aic4j_test_owner (token varchar(64) PRIMARY KEY COMMENT '本次测试的归属标识') COMMENT='一次性测试库标记'")
            sql.execute("INSERT INTO " + name + ".aic4j_test_owner VALUES (%s)", (marker,))
        url = f"jdbc:mysql://127.0.0.1:3307/{name}?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai"
        key = str(Path(folder) / "it.key")
        it = dict(env, AIC4J_IT_DB=url, AIC4J_IT_OWNER=marker, AIC4J_IT_KEY=key, SPRING_DATASOURCE_URL=url,
                  SPRING_CONFIG_NAME="application-example", REDIS_PORT=str(store.port), REDIS_DATABASE="11", AIC4J_RATE_NAMESPACE=namespace,
                  APP_SECURITY_INITIAL_ADMIN_FILE=str(Path(folder) / "it-admin.txt"),
                  AIC4J_MASTER_KEY_FILE=key, AIC4J_BOOTSTRAP_PASSWORD=secrets.token_hex(20),
                  JAVA_TOOL_OPTIONS="-Dfile.encoding=UTF-8")
        try:
            run([mvn, "-B", *(["-o"] if offline else []), "-f", "backend/pom.xml", "package"], it)
        finally:
            db.ping(reconnect=True)
            with db.cursor() as sql:
                sql.execute("SELECT token FROM " + name + ".aic4j_test_owner")
                if sql.fetchall() != ((marker,),):
                    raise RuntimeError("临时库归属已变化，保留现场")
                sql.execute("SELECT COUNT(*) FROM information_schema.processlist WHERE db=%s", (name,))
                if sql.fetchone()[0] != 0:
                    raise RuntimeError("临时库仍有连接，保留现场")
                sql.execute("DROP DATABASE " + name)
            # 仅回收随机命名空间下的本轮限流计数。检查点由创建它们的用例清理。
            prefix = "aic4j:rate:{" + namespace + ":"
            keys = store.scan(prefix + "*")
            if keys:
                if not all(re.fullmatch(re.escape(prefix) + r"[0-9]+\}:(?:all|key:[0-9]+)", key) for key in keys):
                    raise RuntimeError("存在未知限流计数，已保留")
                store.redis("DEL", *keys)
            if store.redis("DBSIZE") != 0:
                raise RuntimeError("Redis DB11 有未登记记录，已保留")
            print("PASS 本次 Java 测试库、检查点与限流记录已回收", flush=True)


def main():
    """串行复用空闲测试端口，测试报告使用随机标识，避免上一次的成功响应掩盖漏测。"""
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--offline", action="store_true", help="仅使用 Maven 本地缓存")
    parser.add_argument("--live", action="store_true", help="额外使用已配置的 DeepSeek 和百炼服务，会消耗额度")
    args = parser.parse_args()
    if not __debug__:
        raise RuntimeError("不得关闭测试断言")
    mvn, npm, node = executable("mvn"), executable("npm"), executable("node")
    user, password = local_database()
    # 防止继承在线服务地址、其他真实模型开关和调试参数。保留浏览器及本机 Redis 的连接能力。
    env = {k: v for k, v in os.environ.items() if not k.upper().startswith((
        "SPRING_", "AIC4J_", "DB_", "SERVER_", "APP_", "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "REDIS_",
        "DEEPSEEK_", "GLM_", "DASHSCOPE_", "BAILIAN_", "VITE_"))}
    stamp = secrets.token_hex(6)
    output = ROOT / ".run" / ("verify-" + stamp)
    output.mkdir(parents=True)
    env.update(PYTHONUTF8="1", PYTHONDONTWRITEBYTECODE="1", DB_USER=user, DB_PASSWORD=password,
               REDIS_PASSWORD=os.getenv("REDIS_PASSWORD", ""), AIC4J_TEST_JAR="1", AIC4J_TEST_PREVIEWS=str(output))
    env["AIC4J_TEST_REDIS_PORT"] = str(Checkpoints().port)
    if Checkpoints().redis("DBSIZE") != 0:
        raise RuntimeError("Redis DB10 非空，未执行测试")
    ui = ROOT / "frontend"
    run([node, "-e", "require.resolve('playwright')"], env, ui)
    run([node, "--test", "tests/navigation.test.mjs"], env, ui)
    run([npm, "run", "build"], env, ui)
    run([node, "tests/graph-regression.cjs"], env, ui)
    # 从当前组件导出离线文档，断网验证两组流程图可读且不加载工作区信息。
    run([node, "scripts/export-flow.mjs"], env, ui)
    run([node, "tests/flow-preview.cjs"], env, ui)
    backend(env, mvn, args.offline)
    scripts = ["platform_regression", "tool_center_smoke"]
    if args.live:
        scripts.append("live_provider_smoke")
    names = []
    for script in scripts:
        name = stamp + "-" + script
        settings = dict(env, AIC4J_TEST_AUDIT=name)
        if script == "live_provider_smoke":
            settings["AIC4J_LIVE_TESTS"] = "1"
            if os.getenv("AIC4J_LIVE_MASTER_KEY_FILE"):
                settings["AIC4J_LIVE_MASTER_KEY_FILE"] = os.environ["AIC4J_LIVE_MASTER_KEY_FILE"]
        run([sys.executable, "-B", "-u", "scripts/" + script + ".py"], settings)
        names.append(name)
    # 只有以下五条会直接触达厂商的媒体调用允许留待真实联调，其余接口必须实际成功。
    media = {("POST", path) for path in (
        "/api/tool-models/{id}/test", "/api/voice/asr", "/api/voice/tts",
        "/api/open/v1/agents/{agentId}/voice/asr", "/api/open/v1/agents/{agentId}/voice/tts")}
    summarize(names, stamp, strict=True, optional=() if args.live else media)
    print("本次接口清单", ".run/routes-" + stamp + ".md", flush=True)


if __name__ == "__main__":
    main()
