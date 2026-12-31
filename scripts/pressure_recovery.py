"""压力与冷恢复回归。仅使用回归脚本创建的临时库、本机独立 Redis 和合成 DEMO 请求。

先打包后端并设置 AIC4J_TEST_REDIS_EXE 为 redis-server 路径。本脚本不接管任何已有服务。
"""
from concurrent.futures import ThreadPoolExecutor
import math
import os
from pathlib import Path
import secrets
import socket
import subprocess
import tempfile
import time

import graph_v2_smoke as graph


class Recovery:
    """将断点持久化到临时 AOF，重启专用 Redis 后由另一个 JVM 继续执行。"""

    def __init__(self, folder, port, exe):
        self.folder = folder
        self.port = port
        self.exe = exe
        self.process = None

    def start(self):
        """使用新目录和动态回环端口。启动失败时不回退到工作区 Redis。"""
        args = [self.exe, "--bind", "127.0.0.1", "--port", str(self.port), "--appendonly", "yes",
                "--appendfsync", "everysec", "--daemonize", "no", "--maxmemory", "320mb",
                "--maxmemory-policy", "noeviction", "--pidfile", "pressure.pid"]
        self.process = subprocess.Popen(args, cwd=self.folder, stdout=subprocess.DEVNULL,
                                        stderr=subprocess.STDOUT, creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
        for attempt in range(100):
            time.sleep(0.1)
            if self.process.poll() is not None:
                raise RuntimeError("专用 Redis 启动失败，请核对可执行文件及端口")
            try:
                if graph.Checkpoints().redis("PING") == "PONG":
                    return
            except OSError:
                pass
        raise TimeoutError("等待本次测试 Redis 超时")

    def stop(self):
        """仅回收由本次 Popen 启动的子进程，绝不通过名称或端口停止服务。"""
        if self.process and self.process.poll() is None:
            self.process.terminate()
            self.process.wait(15)

    def configure(self, env):
        """提高隔离压测的短时额度。限流和超额拒绝另有工具回归用例。"""
        assert env["REDIS_PORT"] == str(self.port) and env["REDIS_DATABASE"] == "10"
        self.backend = env
        env.update(AIC4J_TENANT_RPM="1200", AIC4J_KEY_RPM="600")

    def before_restart(self, smoke, checkpoints):
        """第一进程停在 DST 前。等待 AOF 刷盘后重启，再由通用回归核对恢复路径。"""
        # 首次在空库建立样本，第二次用相同制品按生产配置恢复，不能在启动时再次写入脚本。
        self.backend["SPRING_PROFILES_ACTIVE"] = "prod"
        size = checkpoints.redis("DBSIZE")
        assert size > 0
        time.sleep(2)
        self.stop()
        self.start()
        assert checkpoints.redis("DBSIZE") == size
        print("PASS 独立 Redis 进程重启，AOF 恢复会话和断点", flush=True)

    def after_restart(self, smoke, checkpoints):
        """以真实短期令牌发起第三方请求，检查同号重试以及凭据轮换后的授权。"""
        key = smoke.tenant.call("POST", "/access-keys", {"agentId": smoke.agent, "name": "临时压力测试"})
        body = {"agentId": smoke.agent, "userId": "load-user"}
        issued = smoke.guest.call("POST", "/open/v1/user-tokens", body, token=key["token"])
        self.token = issued["accessToken"]
        self.request = dict(body, message="简短说明会话的用途", requestId="sample", sessionId=secrets.token_hex(14))
        start = checkpoints.scan(checkpoints.RECEIPT + "*")
        try:
            self.sample(self.request)
            self.stage(4, 32)
            self.stage(12, 96)
            self.stage(24, 384)
            self.stage(12, 48, repeat=True)
            smoke.tenant.call("POST", "/access-keys/" + str(key["id"]) + "/rotate", {})
            smoke.guest.call("POST", "/open/v1/chat", self.request, token=self.token, expect=(401,))
            print("PASS 轮换后旧用户令牌不能重放回执", flush=True)
        finally:
            # 即使独占临时 Redis，也只登记本次凭据下的会话与新增回执。
            names = checkpoints.external_threads(smoke.agent, key["id"])
            for name in names:
                checkpoints.register(name[len(checkpoints.PREFIX + "thread:name:"):-len(":active")])
            receipts = checkpoints.scan(checkpoints.RECEIPT + "*") - start
            checkpoints.receipts.update(receipts)
        assert len(receipts) == len(names) == 514, (len(receipts), len(names))
        print("PASS 48 次同号重试只新增一份回执和一条会话", flush=True)

    def sample(self, request):
        """每次新建独立 HTTP 会话，计时覆盖代理、鉴权、图执行和检查点写入。"""
        with graph.Api().web as client:
            started = time.perf_counter()
            response = client.post("http://127.0.0.1:18115/api/open/v1/chat", json=request, timeout=45,
                                   headers={"Authorization": "Bearer " + self.token}, allow_redirects=False)
            elapsed = (time.perf_counter() - started) * 1000
            assert response.status_code == 200, response.status_code
            result = response.json()
            assert result["status"] == "COMPLETED" and result["requestId"] == request["requestId"]
            assert result["response"] and "threadId" not in result
            return elapsed, result["response"]

    def stage(self, workers, total, repeat=False):
        """百分位使用最近秩，重复场景校验业务返回一致，超时或错误直接使整组失败。"""
        requests = []
        for _ in range(total):
            nonce = "race" if repeat else secrets.token_hex(12)
            requests.append(dict(self.request, requestId=nonce, sessionId=nonce))
        started = time.perf_counter()
        with ThreadPoolExecutor(max_workers=workers) as pool:
            results = list(pool.map(self.sample, requests))
        seconds = time.perf_counter() - started
        if repeat:
            assert len({reply for _, reply in results}) == 1
        durations = sorted(cost for cost, _ in results)
        metrics = [round(durations[math.ceil(p * total) - 1]) for p in (0.5, 0.95, 0.99)]
        scene = "并发重试" if repeat else "独立请求"
        print(f"PASS {scene} 并发={workers} 请求={total} 吞吐={total / seconds:.2f}/s P50/95/99(ms)={metrics}", flush=True)


def main():
    """复用一次性 MySQL 库和两次 JVM 启动逻辑，退出时回收本次 AOF。"""
    if not __debug__:
        raise RuntimeError("不允许关闭断言")
    exe = Path(os.environ["AIC4J_TEST_REDIS_EXE"]).resolve(strict=True)
    if exe.name.lower() not in ("redis-server", "redis-server.exe"):
        raise ValueError("需要明确指定本机 redis-server")
    with socket.socket() as probe:
        probe.bind(("127.0.0.1", 0))
        port = probe.getsockname()[1]
    os.environ.update(AIC4J_TEST_REDIS_PORT=str(port), REDIS_PASSWORD="", AIC4J_TEST_JAR="1")
    with tempfile.TemporaryDirectory(prefix="pressure-", dir=graph.ROOT / ".run") as folder:
        run = Recovery(folder, port, exe)
        try:
            run.start()
            graph.main(run)
        finally:
            run.stop()


if __name__ == "__main__":
    main()
