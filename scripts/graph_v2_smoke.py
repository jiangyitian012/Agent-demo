"""在独立测试环境中验证 Vite 到图服务的登录、身份隔离、请求幂等和跨进程断点恢复。

在项目根目录执行 python scripts/graph_v2_smoke.py，依赖 pymysql、requests、
已安装的前端依赖和 Maven 测试产物。只使用本机 MySQL 3307 的一次性库与 Redis 的空库 10。
可用 AIC4J_TEST_REDIS_PORT 指向本机独立 Redis，默认 6380。
前端 18115、后端 28095 有占用时中止。测试不启动容器、不依赖第三方模型密钥。
"""
from contextlib import contextmanager
import os
from pathlib import Path
import re
import json
import hashlib
import secrets
import shutil
import socket
import subprocess
import tempfile
import time
from urllib.parse import urlencode
import xml.etree.ElementTree as ET
import zipfile

import pymysql
import requests

ROOT = Path(__file__).resolve().parents[1]


class Api:
    """每位控制台用户使用独立会话。开放接口另建无 Cookie 的客户端。"""

    def __init__(self):
        self.web = requests.Session()
        self.web.trust_env = False
        if os.getenv("AIC4J_TEST_AUDIT"):
            from route_coverage import record
            self.web.hooks["response"].append(record)
        self.web.headers["X-AIC4J-Request"] = "1"

    def call(self, method, path, body=None, *, token=None, expect=(200, 201, 204)):
        headers = {"Authorization": "Bearer " + token} if token else {}
        response = self.web.request(method, "http://127.0.0.1:18115/api" + path, json=body,
                                    headers=headers, timeout=30, allow_redirects=False)
        if response.status_code not in expect:
            # 不在异常中输出请求正文、回包、密钥、密码或 Cookie。
            raise AssertionError(f"{method} {path.split('?')[0]} HTTP {response.status_code}, expected {expect}")
        if response.content and response.status_code < 300:
            return response.json()

    def login(self, username, password, tenant="", kind=None):
        """用户首次登录后走真实改密、重新登录和 CSRF 流程。"""
        body = {"tenantCode": tenant, "username": username, "password": password,
                "loginType": kind or ("TENANT_ADMIN" if tenant else "PLATFORM")}
        identity = self.call("POST", "/auth/login", body)
        self.web.headers["X-AIC4J-CSRF"] = identity["csrfToken"]
        assert identity["mustChangePassword"]
        self.call("GET", "/catalog/agents", expect=(403,))
        body["password"] = secrets.token_hex(18)
        self.call("POST", "/auth/password", {"oldPassword": password, "newPassword": body["password"]})
        self.identity = self.call("POST", "/auth/login", body)
        self.web.headers["X-AIC4J-CSRF"] = self.identity["csrfToken"]
        assert not self.identity["mustChangePassword"]
        return self


class Smoke:
    """两阶段测试共用同一组内存会话。两阶段之间由隔离启动器完全停止并重启后端 JVM。"""

    def __init__(self, bootstrap, register, external):
        self.register = register
        self.external = external
        self.platform = Api().login("admin", bootstrap)
        self.platform.call("GET", "/catalog/agents", expect=(403,))
        self.tenant = self.add_tenant()
        self.foreign = self.add_tenant()
        self.owner = self.tenant.identity
        pwd = secrets.token_hex(18)
        self.platform.call("POST", f"/platform/tenants/{self.owner['subjectTenantId']}/admins",
                           {"username": "another", "password": pwd})
        self.peer = Api().login("another", pwd, self.tenant.code)
        self.guest = Api()
        self.session = secrets.token_hex(16)
        self.user = "probe-" + secrets.token_hex(6)

    def add_tenant(self):
        code = "smoke" + secrets.token_hex(5)
        pwd = secrets.token_hex(18)
        item = self.platform.call("POST", "/platform/tenants", {
            "name": code, "code": code, "adminUsername": "operator", "adminPassword": pwd})
        client = Api().login("operator", pwd, code)
        client.code = code
        assert client.identity["subjectTenantId"] == item["id"]
        return client

    def chat(self, client, question, token=None):
        path = "/open/v1/chat" if token else "/graph/chat"
        result = client.call("POST", path, question, token=token)
        if token:
            # 公开接口不应把内部线程、检查点或节点状态透传给第三方。
            self.external(question, self.key_ids[token])
            assert result["requestId"] == question["requestId"] and result["status"] == "COMPLETED"
            assert result["response"] and set(result) <= {"requestId", "status", "response", "evidence", "memoryWrite"}
            return result
        self.register(result["threadId"], result["turnId"])
        assert result["status"] == "COMPLETED" and result["graphVersion"] == "v2"
        assert result["response"] and "toolSession" not in result
        return result

    def before_restart(self):
        """真实新建 DEMO 智能体和记忆库，先完成普通会话，再让调试线程停在 DST 前。"""
        create = self.tenant.call
        library = create("POST", "/catalog/memory-libraries", {"name": "临时测试库"})
        self.agent = create("POST", "/catalog/agents", {
            "name": "断点冒烟", "model": "local-demo", "provider": "DEMO", "memoryLibraryId": library["id"]})["id"]
        self.request = {"agentId": self.agent, "userId": self.user, "sessionId": self.session,
                        "requestId": secrets.token_hex(12), "message": "我喜欢什么茶？"}
        self.history = "/graph/history?" + urlencode({
            "agentId": self.agent, "userKey": self.user, "sessionId": self.session})
        self.guest.call("POST", "/graph/chat", self.request, expect=(401,))
        self.foreign.call("POST", "/graph/chat", self.request, expect=(400, 403))
        self.first = self.chat(self.tenant, self.request)
        assert self.first["dst"]["turn"] == 1
        assert not self.peer.call("GET", self.history)
        assert self.chat(self.peer, self.request)["threadId"] != self.first["threadId"]
        self.peer.call("DELETE", self.history)
        assert self.tenant.call("GET", self.history)
        print("PASS platform, tenant, same-tenant peer and guest isolation", flush=True)
        initial = create("POST", "/graph/debug", {"agentId": self.agent, "userId": self.user,
                                                   "message": "我喜欢什么茶？"})
        run = initial["runId"]
        self.register(f"v2-debug-{self.owner['subjectTenantId']}-member-{self.owner['userId']}-{run}")
        self.path = "/graph/debug/" + run
        self.old = initial["checkpointId"]
        assert initial["nextNode"] == "nlu"
        self.saved = create("POST", self.path + "/step", {"checkpointId": self.old})
        assert self.saved["nextNode"] == "dst" and self.saved["checkpointId"] != self.old
        self.deny_foreign_debug()
        print("PASS pre-restart pause nlu -> dst", flush=True)

    def deny_foreign_debug(self):
        for stranger in (self.peer, self.foreign):
            stranger.call("GET", self.path, expect=(400,))
            stranger.call("POST", self.path + "/step", {"checkpointId": self.saved["checkpointId"]}, expect=(400,))
            stranger.call("DELETE", self.path)
        assert self.tenant.call("GET", self.path)["checkpointId"] == self.saved["checkpointId"]

    def after_restart(self):
        """从 Redis 重读检查点，在新 JVM 恢复到完成，拒绝旧检查点和重复执行。"""
        call = self.tenant.call
        assert call("GET", "/auth/session")["userId"] == self.owner["userId"]
        self.deny_foreign_debug()
        current = call("GET", self.path)
        assert current["trace"] == self.saved["trace"] and current["nextNode"] == "dst"
        call("POST", self.path + "/step", {"checkpointId": self.old}, expect=(400,))
        while current["status"] == "PAUSED":
            size = len(current["trace"])
            assert size < 24
            next_step = call("POST", self.path + "/step", {"checkpointId": current["checkpointId"]})
            assert next_step["checkpointId"] != current["checkpointId"] and len(next_step["trace"]) == size + 1
            assert next_step["trace"][-1]["node"] == current["nextNode"]
            current = next_step
        assert current["status"] == "COMPLETED" and current["response"]
        nodes = [item["node"] for item in current["trace"]]
        assert nodes[:3] == ["nlu", "dst", "dpl"] and nodes[-1] == "commit"
        assert {"context", "observe", "build", "nlg"}.issubset(nodes)
        call("POST", self.path + "/step", {"checkpointId": current["checkpointId"]}, expect=(400,))
        call("DELETE", self.path)
        call("GET", self.path, expect=(400,))
        print("PASS restored debug trace:", " -> ".join(nodes), flush=True)
        replay = self.chat(self.tenant, self.request)
        assert replay["turnId"] == self.first["turnId"] and replay["dst"]["turn"] == 1
        call("POST", "/graph/chat", dict(self.request, message="替换请求正文"), expect=(409,))
        next_turn = self.chat(self.tenant, dict(self.request, requestId=secrets.token_hex(12), message="继续解释"))
        assert next_turn["dst"]["turn"] == 2
        call("DELETE", self.history)
        # 删除会话后重复首个请求号，不能复用已清除会话的已完成回执。
        restarted = self.chat(self.tenant, self.request)
        assert restarted["turnId"] != replay["turnId"] and restarted["dst"]["turn"] == 1
        call("DELETE", self.history)
        print("PASS restored ordinary chat, replay, conflict, next turn and reset", flush=True)
        self.third_party()

    def third_party(self):
        """同一外部账号、会话和请求号分别签发到两份独立接入凭据，并验证用户伪造及凭据撤销。"""
        tokens = []
        keys = []
        for name in ("alpha", "beta"):
            key = self.tenant.call("POST", "/access-keys", {"agentId": self.agent, "name": name})
            body = {"agentId": self.agent, "userId": self.user}
            issued = self.guest.call("POST", "/open/v1/user-tokens", body, token=key["token"])
            tokens.append(issued["accessToken"])
            keys.append(key)
        # 管理端 Cookie、长期接入密钥、临时用户令牌各自仅可用于规定的入口。
        self.tenant.call("POST", "/open/v1/chat", self.request, expect=(401,))
        self.guest.call("POST", "/open/v1/chat", self.request, token=keys[0]["token"], expect=(401,))
        self.guest.call("GET", self.history, token=tokens[0], expect=(401,))
        for invalid in ({"userId": "another"}, {"memoryEntities": {"userId": "another"}},
                        {"agentId": self.agent + 999}):
            self.guest.call("POST", "/open/v1/chat", dict(self.request, **invalid), token=tokens[0], expect=(401,))
        self.key_ids = {token: key["id"] for token, key in zip(tokens, keys)}
        self.chat(self.guest, self.request, tokens[0])
        # 两个接入方的外部账号、会话、请求编号完全一致，第二个问题不同也不能冲突。
        another = dict(self.request, message="我偏好哪种颜色？")
        other = self.chat(self.guest, another, tokens[1])
        self.guest.call("POST", "/open/v1/chat", self.request, token=tokens[1], expect=(409,))
        self.tenant.call("DELETE", f"/access-keys/{keys[0]['id']}")
        self.guest.call("POST", "/open/v1/chat", self.request, token=tokens[0], expect=(401,))
        assert self.chat(self.guest, another, tokens[1]) == other
        print("PASS third-party subject, key, role, revocation and request isolation", flush=True)


class Checkpoints:
    """仅跟踪当前脚本创建的调试、正式、开放接口线程和回执。未知键一律保留。"""

    PREFIX = "aic4j:langgraph4j:"
    RECEIPT = "aic4j:v2:receipt:"

    def __init__(self, database=10):
        if database not in (10, 11):
            raise ValueError("只能使用指定的隔离测试库")
        self.database = database
        # 清理脚本、Java 测试和启动的应用必须连到同一实例，禁止回退到工作区连接。
        self.port = int(os.environ.get("AIC4J_TEST_REDIS_PORT", "6380"))
        if not 1024 <= self.port <= 65535:
            raise ValueError("无效的本机测试端口")
        self.threads = set()
        self.receipts = set()
        self.compatible_sessions = set()
        self.namespace = "e2e_" + secrets.token_hex(12)

    def redis(self, *args):
        """通过 RESP2 使用 Redis DB10，避免本地测试额外依赖 redis-cli。"""
        with socket.create_connection(("127.0.0.1", self.port), 5) as sock, sock.makefile("rb") as reader:
            def read():
                line = reader.readline()
                kind, value = line[:1], line[1:-2]
                if kind == b"+":
                    return value.decode()
                if kind == b":":
                    return int(value)
                if kind == b"*":
                    return [read() for _ in range(int(value))]
                if kind == b"$":
                    return reader.read(int(value) + 2)[:-2].decode() if int(value) >= 0 else None
                raise RuntimeError("Redis 响应异常，已停止当前操作")

            def send(*parts):
                fields = [str(w).encode() for w in parts]
                sock.sendall(b"*%d\r\n" % len(fields) + b"".join(
                    b"$%d\r\n" % len(w) + w + b"\r\n" for w in fields))
                return read()

            if os.environ.get("REDIS_PASSWORD"):
                send("AUTH", os.environ["REDIS_PASSWORD"])
            if send("SELECT", self.database) != "OK":
                raise RuntimeError("无法选择临时 Redis 库")
            return send(*args)

    def scan(self, pattern):
        cursor = 0
        result = set()
        while True:
            cursor, items = self.redis("SCAN", cursor, "MATCH", pattern, "COUNT", 80)
            result.update(items)
            if int(cursor) == 0:
                return result

    def register(self, thread, receipt=None):
        self.threads.add(thread)
        if receipt:
            assert re.fullmatch("[a-f0-9]{64}", receipt)
            self.receipts.add(self.RECEIPT + receipt)

    def external_threads(self, agent, key):
        """授权知识资源时线程还带版本范围。只登记本脚本新建的智能体和凭据，不能误认前缀相同的其他凭据。"""
        assert type(agent) is int and type(key) is int
        prefix = self.PREFIX + "thread:name:"
        matches = self.scan(prefix + f"agent-{agent}-*:key:{key}*:active")
        expected = re.escape(prefix) + rf"agent-{agent}-[0-9a-f]{{64}}:key:{key}(?::rag:[0-9a-f-]{{36}})?:active"
        return {name for name in matches if re.fullmatch(expected, name)}

    def external(self, question, key):
        # 开放接口不返回 threadId / turnId，按当前新建智能体和接入方核对唯一的线程。
        # 串行运行，出现不匹配的键时停止清理，不能猜测归属。
        prefix = self.PREFIX + "thread:name:"
        matches = self.external_threads(question["agentId"], key)
        assert len(matches) == 1
        thread = matches.pop()[len(prefix):-len(":active")]
        added = self.scan(self.RECEIPT + "*") - self.receipts
        if thread in self.threads:
            assert not added
            return
        assert len(added) == 1
        self.register(thread, added.pop()[len(self.RECEIPT):])

    def compatibility(self, owner, agent, key, session):
        """兼容入口只登记由本次响应返回且归属已核实的会话。"""
        assert re.fullmatch("[a-f0-9]{32}", session)
        binding = json.loads(self.redis("GET", "aic4j:dashscope:session:" + session))
        assert binding["tenant"] == owner["subjectTenantId"] and binding["agent"] == agent
        identity = f"{owner['subjectTenantId']}\n{agent}\napp-session-{session}\n{session}"
        thread = f"dashscope-agent-{agent}-" + hashlib.sha256(identity.encode()).hexdigest() + f":key:{key}"
        assert self.redis("GET", self.PREFIX + "thread:name:" + thread + ":active")
        self.compatible_sessions.add(session)
        self.register(thread)
        # 每次只允许一个同步调用生成一份回执，且从空 DB10 开始。
        added = self.scan(self.RECEIPT + "*") - self.receipts
        assert len(added) <= 1
        if added:
            self.register(thread, added.pop()[len(self.RECEIPT):])

    def cleanup(self):
        for session in self.compatible_sessions:
            self.redis("DEL", "aic4j:dashscope:session:" + session, "aic4j:dashscope:attachments:" + session)
        for thread in self.threads:
            name = self.PREFIX + "thread:name:" + thread + ":active"
            uid = self.redis("GET", name)
            if uid is None:
                continue
            assert re.fullmatch("[0-9a-f-]{36}", uid)
            # 兼容入口在每个下层键的标识前也会加 dashscope- 前缀。
            label = "dashscope-" if thread.startswith("dashscope-") else ""
            store = self.PREFIX + "thread:" + label + uid
            members = self.redis("ZRANGE", store + ":checkpoints", 0, -1)
            assert all(re.fullmatch("[0-9a-f-]{36}", item) for item in members)
            self.redis("DEL", name, store, store + ":checkpoints",
                       *(self.PREFIX + "checkpoint:" + label + item for item in members))
        if self.receipts:
            self.redis("DEL", *self.receipts)
        # 限流键只清理本次生成的随机命名空间，其他键留在原地并让校验失败。
        rate_prefix = "aic4j:rate:{" + self.namespace + ":"
        buckets = self.scan(rate_prefix + "*")
        if buckets:
            assert all(re.fullmatch(re.escape(rate_prefix) + r"[0-9]+\}:(?:all|key:[0-9]+)", name) for name in buckets)
            self.redis("DEL", *buckets)
        if self.redis("DBSIZE"):
            raise RuntimeError("Redis DB10 中存在未能核对归属的记录，已保留")
        print("PASS Redis DB10 empty after targeted cleanup", flush=True)


def verify_compatible_session(smoke, checkpoints, agent, model):
    """复用相同的兼容入口断言。只传智能体和模型名，接入凭据不写入日志或报告。"""
    path = f"/v1/apps/{agent}/completion"
    key = smoke.tenant.call("POST", "/access-keys", {"name": "兼容调用", "agentId": agent})
    token = key["token"]
    data = {"input": {"prompt": "请记住本轮代号是山茶花。仅回复收到。"}, "parameters": {"model_id": model}}
    smoke.guest.call("POST", path, dict(data, parameters={"model_id": "other"}), token=token, expect=(401,))
    result = smoke.guest.call("POST", path, data, token=token)
    session = result["output"]["session_id"]
    checkpoints.compatibility(smoke.owner, agent, key["id"], session)
    assert result["output"]["text"] and result["output"]["finish_reason"] == "stop"
    other = smoke.tenant.call("POST", "/access-keys", {"name": "不同身份", "agentId": agent})
    data["input"] = {"session_id": session, "prompt": "上一轮的代号是什么？只回答代号。"}
    data["parameters"]["incremental_output"] = True
    smoke.guest.call("POST", path, data, token=other["token"], expect=(409,))
    response = smoke.guest.web.post("http://127.0.0.1:18115/api" + path, json=data,
        headers={"Authorization": "Bearer " + token, "X-DashScope-SSE": "enable"},
        timeout=40, allow_redirects=False, stream=True)
    assert response.status_code == 200 and response.headers["Content-Type"].startswith("text/event-stream")
    # 进度帧只含 request_id 与 stage，正文和最终状态只在 result 帧中出现。
    events = []
    stages = []
    event = None
    for line in response.iter_lines():
        if line.startswith(b"event:"):
            event = line[6:].strip()
        if line.startswith(b"data:"):
            assert event in (b"progress", b"result"), "上游 SSE 异常中止"
            payload = json.loads(line[5:])
            if event == b"progress":
                stages.append(payload["stage"])
            else:
                events.append(payload)
            event = None
    checkpoints.compatibility(smoke.owner, agent, key["id"], session)
    assert stages and len(events) >= 2, (len(stages), len(events))
    assert all(e["output"]["session_id"] == session for e in events)
    assert events[-1]["output"]["finish_reason"] == "stop"
    assert "山茶花" in "".join(event["output"]["text"] for event in events)


@contextmanager
def server(name, args, port, cwd, env, run):
    """只终止本次创建的子进程，目标端口已有服务时退出。"""
    with socket.socket() as probe:
        probe.bind(("127.0.0.1", port))
    with (run / (name + ".log")).open("wb") as output:
        process = subprocess.Popen(args, cwd=cwd, stdout=output, stderr=subprocess.STDOUT, env=env,
                                   creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
        print(name, "PID", process.pid, flush=True)
        try:
            deadline = time.monotonic() + 120
            with requests.Session() as client:
                client.trust_env = False
                while time.monotonic() < deadline and process.poll() is None:
                    try:
                        path = "/api/auth/session" if port == 28095 else "/"
                        resp = client.get(f"http://127.0.0.1:{port}{path}", timeout=2, allow_redirects=False)
                        if resp.status_code == (401 if port == 28095 else 200):
                            break
                    except requests.RequestException:
                        pass
                    time.sleep(0.4)
                else:
                    raise RuntimeError(name + " 未能启动，请检查依赖和端口")
            yield process.pid
        finally:
            if process.poll() is None:
                process.terminate()
                process.wait(15)
            # 只显示服务端去敏后的固定诊断字段，不打印原始日志、账号或凭据信息。
            output.flush()
            if name.startswith("JVM"):
                for line in (run / (name + ".log")).read_text("utf8", errors="replace").splitlines():
                    if "MCP_DISCOVERY_FAILED id=" in line:
                        print("MCP_DISCOVERY_FAILED id=" + line.split("MCP_DISCOVERY_FAILED id=", 1)[1][:180])


def verify_archive(artifact):
    """只允许应用代码、公开模板和当前仓库内的 SQL / Mapper 出现在应用资源中。

    先比较路径集合，避免读取或打印意外混入的本机配置。再比较数据库资源原文，
    保证旧构建留下的同名脚本没有遮蔽新版。不同 Git 换行设置不影响本检查。
    """
    prefix = "BOOT-INF/classes/"
    files = {"application-example.yml": ROOT / "backend/src/main/resources/application-example.yml"}
    for path in (ROOT / "database/mysql").rglob("*"):
        if path.is_file() and path.suffix in (".sql", ".xml"):
            files[path.relative_to(ROOT).as_posix()] = path
    with zipfile.ZipFile(artifact) as archive:
        names = archive.namelist()
        resources = [name[len(prefix):] for name in names
                     if name.startswith(prefix) and not name.endswith(("/", ".class"))]
        if len(resources) != len(files) or set(resources) != set(files):
            raise RuntimeError("发布包存在重复、缺失或未登记的资源，请核对本机构建目录")
        if any(name.endswith(("/application.yml", "/application.yaml", "/application.properties",
                              ".key", ".pem", ".p12", ".jks", "/initial-admin.txt")) for name in names):
            raise RuntimeError("发布包存在本地配置或密钥文件")
        for name, path in files.items():
            if archive.read(prefix + name).replace(b"\r\n", b"\n") != path.read_bytes().replace(b"\r\n", b"\n"):
                raise RuntimeError("发布包资源与源文件不一致 " + name)


def exercise(db_name, run, user, password, checkpoints, scenario=None):
    """从已有编译产物生成一次性副本，两次启动使用相同代码、主密钥和数据库。"""
    target = ROOT / "backend/target"
    if os.getenv("AIC4J_TEST_JAR") == "1":
        # 两次独立冷启动使用相同的分发包，配置与数据库资源先和仓库原文比对。
        artifact = target / "ai-center-langgraph4j-1.0.0.jar"
        verify_archive(artifact)
        java = ["java", "-Xmx512m", "-Dfile.encoding=UTF-8", "-jar", str(artifact)]
        print("PASS packaged JAR configuration isolation", flush=True)
    else:
        report = target / "surefire-reports/TEST-com.aic4j.graph.ToolApprovalGraphIntegrationTest.xml"
        classpath = ET.parse(report).find('.//property[@name="java.class.path"]').get("value")
        dependencies = [part for part in classpath.split(os.pathsep) if part.endswith(".jar")]
        assert dependencies and all(Path(part).is_file() for part in dependencies)
        classes = shutil.copytree(target / "classes", run / "classes")
        java = ["java", "-Xmx512m", "-Dfile.encoding=UTF-8", "-cp", os.pathsep.join([str(classes), *dependencies]),
                "com.aic4j.AiCenterApplication"]
    vite = ["node", "--input-type=module", "-e", """
        import {createServer} from 'vite';
        const server = await createServer({cacheDir:process.env.SMOKE_CACHE,
            server:{host:'127.0.0.1',port:18115,strictPort:true}});
        await server.listen();
    """]
    common = {k: v for k, v in os.environ.items() if not k.upper().startswith((
        "SPRING_", "AIC4J_", "DB_", "SERVER_", "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "REDIS_",
        "DEEPSEEK_", "GLM_", "DASHSCOPE_", "BAILIAN_"))}
    front = dict(common, VITE_API_TARGET="http://127.0.0.1:28095", SMOKE_CACHE=str(run / "vite"))
    bootstrap = secrets.token_hex(18)
    url = f"jdbc:mysql://127.0.0.1:3307/{db_name}?useUnicode=true&characterEncoding=utf8&serverTimezone=Asia/Shanghai"
    back = dict(common, SPRING_DATASOURCE_URL=url, DB_USER=user, DB_PASSWORD=password, SERVER_PORT="28095",
                REDIS_PORT=str(checkpoints.port), REDIS_DATABASE="10", AIC4J_RATE_NAMESPACE=checkpoints.namespace,
                REDIS_PASSWORD=os.getenv("REDIS_PASSWORD", ""),
                AIC4J_BOOTSTRAP_PASSWORD=bootstrap, AIC4J_MASTER_KEY_FILE=str(run / "key"))
    # 可选的本机协议测试复用隔离数据库、随机密钥及受控的两次启动。
    if scenario is not None:
        scenario.configure(back)
    with server("Vite", vite, 18115, ROOT / "frontend", front, run):
        with server("JVM-1", java, 28095, run, back, run) as first:
            smoke = Smoke(bootstrap, checkpoints.register, checkpoints.external)
            smoke.before_restart()
            if scenario is not None:
                scenario.before_restart(smoke, checkpoints)
        with server("JVM-2", java, 28095, run, back, run) as second:
            assert first != second
            smoke.after_restart()
            if scenario is not None:
                scenario.after_restart(smoke, checkpoints)


def local_database():
    """测试只连接本机。优先使用环境变量，也兼容已有开发机配置。"""
    user = os.getenv("DB_USER", "root")
    password = os.getenv("DB_PASSWORD")
    local_config = ROOT / "backend/src/main/resources/application.yml"
    if not password and local_config.is_file():
        match = re.search(r"password: \$\{DB_PASSWORD:([^}]+)\}", local_config.read_text("utf8"))
        password = match[1] if match else None
    if not password:
        raise RuntimeError("请用 DB_PASSWORD 提供本机隔离测试数据库的口令")
    return user, password


def main(scenario=None):
    if not __debug__:
        raise RuntimeError("请勿使用 -O 关闭测试断言")
    env = ROOT / ".run"
    env.mkdir(exist_ok=True)
    user, password = local_database()
    checkpoints = Checkpoints()
    db_name = "aic4j_it_" + secrets.token_hex(8)
    if not re.fullmatch("aic4j_it_[a-f0-9]{16}", db_name) or checkpoints.redis("DBSIZE") != 0:
        raise RuntimeError("需要随机测试数据库和空的 Redis DB10")
    with tempfile.TemporaryDirectory(dir=env, prefix=db_name) as folder:
        with pymysql.connect(host="127.0.0.1", port=3307, user=user, password=password, autocommit=True) as db:
            # 不使用 IF NOT EXISTS；只有亲自创建成功的随机库，才能进入后面的删除逻辑。
            with db.cursor() as cursor:
                cursor.execute("CREATE DATABASE " + db_name + " CHARACTER SET utf8mb4")
            print("Temporary DB created:", db_name, flush=True)
            try:
                exercise(db_name, Path(folder), user, password, checkpoints, scenario)
            finally:
                db.ping(reconnect=True)
                with db.cursor() as cursor:
                    cursor.execute("DROP DATABASE " + db_name)
                print("Temporary DB removed:", db_name, flush=True)
                checkpoints.cleanup()


if __name__ == "__main__":
    main()
