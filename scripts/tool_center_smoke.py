"""端到端回归，使用临时 MySQL 库、空 Redis DB10 和本机协议替身，不访问真实厂商。

先运行 Maven 的测试编译及图恢复集成测试，再设置 Playwright 的 NODE_PATH 和 CHROME_PATH。
运行 python scripts/tool_center_smoke.py，临时登录会话只通过管道传给本机浏览器。
"""
from concurrent.futures import ThreadPoolExecutor
import hashlib
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
import json
import os
import secrets
import subprocess
import threading
from urllib.parse import urlparse

import graph_v2_smoke as graph


class Fixture(BaseHTTPRequestHandler):
    """模拟一个标准对话模型和含两项工具的 MCP 服务，只接收本机测试请求。"""

    # 模拟持续连接的 MCP 服务，握手、通知和工具清单需要多次 HTTP 往返。
    protocol_version = "HTTP/1.1"

    def log_message(self, *_):
        # 禁止将凭据、内容、会话和工具参数写到日志。
        pass

    def send_json(self, data, code=200):
        raw = json.dumps(data).encode("utf8") if data is not None else b""
        self.send_response(code)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(raw)))
        # 在每个调用结束处显式释放测试连接，避免 JVM 退出等同于本机对端被重置。
        if self.path != "/mcp":
            self.send_header("Connection", "close")
        self.end_headers()
        self.wfile.write(raw)

    def do_POST(self):
        length = int(self.headers.get("Content-Length", "0"))
        # JDK 的 Spring AI 客户端可使用 HTTP 分块传输，直连客户端通常提供 Content-Length。
        if self.headers.get("Transfer-Encoding", "").lower() == "chunked":
            raw = bytearray()
            while True:
                size = int(self.rfile.readline(80).split(b";")[0].strip(), 16)
                assert size >= 0 and len(raw) + size < 1024 * 1024
                raw.extend(self.rfile.read(size))
                assert self.rfile.read(2) == b"\r\n"
                if size == 0:
                    break
            body = json.loads(raw)
        else:
            assert 0 < length < 1024 * 1024
            body = json.loads(self.rfile.read(length))
        path = urlparse(self.path).path
        if path == "/mcp":
            return self.mcp(body)
        if path == "/v1/chat/completions":
            return self.model(body)
        return self.send_json({}, 404)

    def mcp(self, body):
        method = body["method"]
        print("Fixture received", method if method in ("initialize", "notifications/initialized", "tools/list", "tools/call") else "unknown")
        if method == "initialize":
            result = {"protocolVersion": "2025-06-18", "capabilities": {"tools": {}},
                      "serverInfo": {"name": "fixture", "version": "1"}}
        elif method == "notifications/initialized":
            return self.send_json(None, 202)
        elif method == "tools/list":
            schema = {"type": "object", "properties": {"subject": {"type": "string"}},
                      "required": ["subject"], "additionalProperties": False}
            result = {"tools": [
                {"name": "lookup", "description": "查询已公开的文档目录", "inputSchema": schema},
                {"name": "unused", "description": "此工具不得被自动执行", "inputSchema": schema}]}
        elif method == "tools/call":
            assert body["params"] == {"name": "lookup", "arguments": {"subject": "示例"}}
            assert self.headers.get("Idempotency-Key")
            self.server.actions.append(self.headers["Idempotency-Key"])
            result = {"content": [{"type": "text", "text": "测试编号 419"}]}
        else:
            raise AssertionError("不允许调用其他方法")
        self.send_json({"jsonrpc": "2.0", "id": body["id"], "result": result})

    def model(self, body):
        assert self.headers.get("Authorization") == "Bearer smoke-local-only"
        functions = [item["function"]["name"] for item in body.get("tools", [])]
        message = {"role": "assistant", "content": "测试编号 419"}
        finish = "stop"
        if "submit_route_plan" in functions:
            visible = "lookup" in json.dumps(body["messages"], ensure_ascii=False)
            self.server.views.append(visible)
            args = {"intent": "QUERY", "summary": "查询示例资料", "sentiment": "中立", "entities": {},
                    "useMemory": False, "useKnowledge": False, "dependency": "INDEPENDENT", "skillCode": "",
                    "knowledgeQuery": "", "memoryQuery": "", "includeHistory": False, "toolIds": ["lookup"] if visible else []}
            message = self.propose("submit_route_plan", args)
            finish = "tool_calls"
        elif functions and not any(item["role"] == "tool" for item in body["messages"]):
            assert len(functions) == 1 and functions[0].startswith("plugin_")
            message = self.propose(functions[0], {"subject": "示例"})
            finish = "tool_calls"
        self.send_json({"id": "local-response", "object": "chat.completion", "created": 100, "model": body["model"],
                        "choices": [{"index": 0, "finish_reason": finish, "message": message}],
                        "usage": {"prompt_tokens": 9, "completion_tokens": 4, "total_tokens": 13}})

    @staticmethod
    def propose(name, args):
        return {"role": "assistant", "content": "", "tool_calls": [{"type": "function", "id": "op-1",
                "function": {"name": name, "arguments": json.dumps(args, ensure_ascii=False)}}]}


class Scenario:
    """在真实后端中切换直连与 Spring AI，并在副作用执行前中断、跨 JVM 完成。"""

    def __init__(self, fixture):
        self.fixture = fixture
        self.authority = "127.0.0.1:" + str(fixture.server_port)
        self.base = "http://" + self.authority

    def configure(self, env):
        env.update(AIC4J_KEY_RPM="12", AIC4J_MODEL_HOSTS=self.authority, AIC4J_TOOL_PRIVATE_HOSTS=self.authority, SERVER_ADDRESS="127.0.0.1")

    def before_restart(self, smoke, checkpoints):
        call = smoke.tenant.call
        providers = call("GET", "/models/providers")
        assert len(providers) == 26
        assert len({row["code"] for row in providers}) == 26
        model = {"name": "本机测试模型", "model": "fixture", "provider": "NEW_API", "apiKey": "smoke-local-only",
                 "engine": "DIRECT", "baseUrl": self.base + "/v1", "timeoutSeconds": 10, "enabled": True, "toolsEnabled": True}
        entry = call("POST", "/model-configs", model)
        assert entry["ready"] and "apiKey" not in entry and "keyCiphertext" not in entry
        self.config_path = "/model-configs/" + str(entry["id"])
        assert call("POST", self.config_path + "/test", {})["connected"]
        model.update(engine="SPRING_AI", apiKey="")
        assert call("PUT", self.config_path, model)["engine"] == "SPRING_AI"
        assert call("POST", self.config_path + "/test", {})["connected"]
        smoke.foreign.call("POST", self.config_path + "/test", {}, expect=(400,))
        agent = call("POST", "/catalog/agents", {"name": "协议回归助手", "model": "fixture", "provider": "NEW_API"})
        self.agent = agent["id"]
        issued = call("POST", "/access-keys", {"agentId": self.agent, "name": "协议测试接入"})
        self.key_id = issued["id"]
        self.secret = issued["token"]
        # 只准备这个空租户的合成资料。浏览器再从知识详情进入问答，检查用户确认目标后的真实接口调用。
        call("POST", "/memory-libraries", dict(name="浏览器验收记忆", description="仅有合成记录"))
        kid = call("POST", "/knowledge", {"knowledgeName": "浏览器验收资料"})["knowledgeId"]
        contents = "连接超时设置为 9 秒。超时后检查连接。测试编号 419。".encode("utf8")
        upload = smoke.tenant.web.post("http://127.0.0.1:18115/api/knowledge/documents/upload",
            data=dict(knowledgeId=kid, title="超时说明"), files={"file": ("manual.txt", contents, "text/plain")},
            timeout=30, allow_redirects=False)
        assert upload.status_code == 200
        version = upload.json()["version"]["versionId"]
        call("POST", f"/knowledge/versions/{version}/publish", {"reason": "浏览器验收"})
        ui = {"cookies": smoke.tenant.web.cookies.get_dict(), "code": smoke.tenant.code,
              "platformCookies": smoke.platform.web.cookies.get_dict(),
              "endpoint": self.base + "/mcp", "keyId": self.key_id}
        browser_env = {k: v for k, v in os.environ.items() if k.upper() in
                       {"PATH", "SYSTEMROOT", "USERPROFILE", "TEMP", "TMP", "NODE_PATH", "CHROME_PATH",
                        "LOCALAPPDATA", "APPDATA", "AIC4J_TEST_PREVIEWS", "PLAYWRIGHT_BROWSERS_PATH"}}
        subprocess.run(["node", "tests/tool-center-regression.cjs"], input=json.dumps(ui).encode("utf8"), env=browser_env,
                       cwd=graph.ROOT / "frontend", check=True, timeout=100)
        assert self.fixture.actions == []
        scope = call("GET", f"/access-keys/{self.key_id}/tools")
        assert len(scope["items"]) == 1 and scope["items"][0]["granted"]
        assert smoke.foreign.call("GET", "/tool-servers") == []
        smoke.foreign.call("GET", f"/access-keys/{self.key_id}/tools", expect=(400,))
        smoke.platform.call("GET", "/tool-servers", expect=(403,))
        self.question = {"agentId": self.agent, "userId": "mcp-user", "requestId": secrets.token_hex(12),
                         "sessionId": secrets.token_hex(12), "message": "请调用已挂载的目录查询工具查找示例资料"}
        owner = smoke.owner
        tag = f"{owner['subjectTenantId']}\nadmin-{owner['userId']}\n{self.agent}\nmcp-user\n{self.question['sessionId']}"
        self.thread = f"agent-{self.agent}-" + hashlib.sha256(tag.encode()).hexdigest()
        checkpoints.register(self.thread)
        result = call("POST", "/graph/chat", self.question)
        if result.get("turnId"):
            checkpoints.register(result["threadId"], result["turnId"])
        assert result["status"] == "NEEDS_CONFIRMATION", (result.get("status"), result.get("tool"), self.fixture.views)
        assert self.fixture.actions == [] and self.fixture.views[-1]
        action = result["confirmation"]
        assert action["toolId"] == "lookup"
        self.decision = {key: self.question[key] for key in ("agentId", "userId", "sessionId")}
        self.decision.update(checkpointId=action["checkpointId"], token=action["token"], approved=True)
        print("PASS 两种模型引擎、跨租户拒绝、发现不执行、待确认动作写入 Redis", flush=True)

    def concurrent_approval(self, owner):
        """四个标签页同时批准同一个待办，每个线程独立持有 HTTP 客户端。

        只有一个请求可以领取操作。其他请求必须返回冲突，不能触发第二次工具调用，
        也不能在后台重复推进图。使用屏障让所有客户端准备好后再发出请求。
        """
        count = 4
        ready = threading.Barrier(count, timeout=10)
        session_cookies = owner.web.cookies.get_dict()
        csrf = owner.web.headers["X-AIC4J-CSRF"]

        def send():
            client = graph.Api()
            try:
                client.web.cookies.update(session_cookies)
                client.web.headers["X-AIC4J-CSRF"] = csrf
                ready.wait()
                return client.call("POST", "/graph/confirm", dict(self.decision), expect=(200, 409))
            finally:
                client.web.close()

        with ThreadPoolExecutor(max_workers=count) as pool:
            calls = [pool.submit(send) for _ in range(count)]
            responses = [request.result(timeout=45) for request in calls]
        # Api.call 对 409 不返回正文，断言只有一个有效响应，且协议替身仅收到一次 tools/call。
        completed = [body for body in responses if body is not None]
        assert len(completed) == 1 and len(self.fixture.actions) == 1
        print("PASS 重启后四路同时确认，1 次完成、3 次冲突，仅执行 1 次 MCP 工具", flush=True)
        return completed[0]

    def after_restart(self, smoke, checkpoints):
        call = smoke.tenant.call
        result = self.concurrent_approval(smoke.tenant)
        if result.get("turnId"):
            checkpoints.register(result["threadId"], result["turnId"])
        assert result["status"] == "COMPLETED" and len(self.fixture.actions) == 1, result.get("status")
        assert result["modelEngine"] == "SPRING_AI"
        call("POST", "/graph/confirm", self.decision, expect=(409,))
        replay = call("POST", "/graph/chat", self.question)
        assert replay["response"] == result["response"] and len(self.fixture.actions) == 1
        path = f"/access-keys/{self.key_id}/tools"
        scope = call("GET", path)
        call("PUT", path, {"version": scope["version"], "pluginIds": []})
        assert not call("GET", path)["items"][0]["granted"]
        print("PASS 跨 JVM 恢复、幂等仅执行一次、回执重放、第三方撤权", flush=True)
        self.limits(smoke)

    def limits(self, smoke):
        """签发不同用户令牌，共用原始凭据额度。超限时仍允许撤销自己的令牌。"""
        guest = smoke.guest
        url = "/open/v1/user-tokens"
        for i in range(12):
            issued = guest.call("POST", url, {"agentId": self.agent, "userId": "rate-test-" + str(i)}, token=self.secret)
        access = issued["accessToken"]
        for path, token, body, sse in (
                (url, self.secret, {"agentId": self.agent, "userId": "extra"}, False),
                ("/open/v1/chat", access, {"agentId": self.agent, "message": "不会触发模型", "sessionId": "rate"}, False),
                (f"/v1/apps/{self.agent}/completion", self.secret, {"input": {"prompt": "超额"}}, True)):
            headers = {"Authorization": "Bearer " + token}
            if sse:
                headers["X-DashScope-SSE"] = "enable"
            response = guest.web.post("http://127.0.0.1:18115/api" + path, json=body,
                                      headers=headers, timeout=10, allow_redirects=False)
            assert response.status_code == 429 and response.json()["code"] == "RateLimitExceeded", response.status_code
            assert 1 <= int(response.headers["Retry-After"]) <= 60
            assert token not in response.text
        guest.call("DELETE", f"/open/v1/agents/{self.agent}/user-token", token=access)
        guest.call("POST", "/open/v1/chat", {"agentId": self.agent, "message": "撤销"}, token=access, expect=(401,))
        other = smoke.tenant.call("POST", "/access-keys", {"agentId": self.agent, "name": "独立额度", "scopeKeyId": self.key_id})
        guest.call("POST", url, {"agentId": self.agent, "userId": "extra"}, token=other["token"])
        print("PASS 第三方两类身份及兼容 SSE 均返回 429 和 Retry-After，撤销与独立凭据可用", flush=True)


if __name__ == "__main__":
    with ThreadingHTTPServer(("127.0.0.1", 0), Fixture) as fixture:
        fixture.actions = []
        fixture.views = []
        thread = threading.Thread(target=fixture.serve_forever, daemon=True)
        thread.start()
        try:
            graph.main(Scenario(fixture))
        finally:
            fixture.shutdown()
            thread.join(5)
