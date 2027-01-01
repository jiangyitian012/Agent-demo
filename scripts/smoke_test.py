"""验证资源管理、条件分支、会话恢复和记忆隔离。需要先启动前后端依赖。"""
import json
import getpass
import http.cookiejar
import sys
import urllib.error
import urllib.parse
import urllib.request
import uuid

BASE = sys.argv[1] if len(sys.argv) > 1 else "http://127.0.0.1:28092"
created = []
threads = []
model_configs = []
csrf = ""
client = urllib.request.build_opener(urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar()))


def api(method, path, data=None, headers=None):
    body = None if data is None else json.dumps(data, ensure_ascii=False).encode("utf-8")
    req = urllib.request.Request(BASE + "/api" + path, data=body, method=method)
    if body is not None:
        req.add_header("Content-Type", "application/json; charset=utf-8")
    if csrf and method not in ("GET", "HEAD", "OPTIONS"):
        req.add_header("X-AIC4J-CSRF", csrf)
    for key, value in (headers or {}).items():
        req.add_header(key, value)
    with client.open(req, timeout=25) as response:
        text = response.read().decode("utf-8")
        return json.loads(text) if text else None


def create(kind, body):
    result = api("POST", "/catalog/" + kind, body)
    created.append((kind, result["id"]))
    return result


def chat(agent, user, session, message):
    thread = (agent, user, session)
    if thread not in threads:
        threads.append(thread)
    return api("POST", "/graph/chat", {"agentId": agent, "userKey": user, "sessionId": session, "message": message})


def main():
    global csrf
    # 发布前的归属与状态检查依赖断言，禁止在关闭断言时操作测试资源。
    if not __debug__:
        raise RuntimeError("请勿使用 -O 关闭测试断言")
    tenant = input("租户编码（平台账号留空）: ").strip()
    username = input("管理账号: ").strip()
    password = getpass.getpass("密码: ")
    identity = api("POST", "/auth/login", {"tenantCode": tenant, "username": username, "password": password, "loginType":"TENANT_ADMIN" if tenant else "PLATFORM"},
                   {"X-AIC4J-Request": "1"})
    password = None
    if identity["mustChangePassword"]:
        raise RuntimeError("请先在控制台修改初始密码后再运行验证")
    csrf = identity["csrfToken"]
    print("测试会在当前工作区创建并清理带随机标识的临时数据：" + identity["workspaceName"])
    marker = uuid.uuid4().hex
    fake_key = "test-only-" + marker
    model_config = api("POST", "/model-configs", {"name": "smoke-" + marker, "provider": "DEEPSEEK",
                       "model": "smoke-" + marker, "apiKey": fake_key})
    model_configs.append(model_config["id"])
    assert fake_key not in json.dumps(model_config) and "keyCiphertext" not in model_config
    saved = api("PUT", "/model-configs/" + str(model_config["id"]),
                {"name": model_config["name"], "provider": "DEEPSEEK", "model": model_config["model"], "apiKey": ""})
    assert saved["keyConfigured"] and fake_key not in json.dumps(api("GET", "/model-configs"))
    knowledge = create("knowledge", {"name": "smoke-kb-" + marker})
    document = create("documents", {"knowledgeId": knowledge["id"], "name": "guide",
                                    "content": "LangGraph4j provides graph state and checkpoints."})
    # 目录接口保存正文时已分片并生成草稿。只发布本次新建文档的唯一草稿，图检索才能读取它。
    versions = api("GET", f'/knowledge/documents/{document["id"]}/versions')["list"]
    assert len(versions) == 1, "新建文档应只有一个版本"
    draft = versions[0]
    assert draft["documentId"] == document["id"] and draft["publishStatus"] == "DRAFT", "只能发布本次新建文档的草稿"
    published = api("POST", f'/knowledge/versions/{draft["versionId"]}/publish', {"reason": "发布本轮冒烟测试样本"})
    assert published["versionId"] == draft["versionId"] and published["publishStatus"] == "PUBLISHED", "测试版本尚未发布成功"
    library = create("memory-libraries", {"name": "smoke-memory-" + marker})
    create("memory-entries", {"libraryId": library["id"], "userKey": "user-a", "content": "我喜欢简短的回答"})
    create("memory-entries", {"libraryId": library["id"], "userKey": "user-b", "content": "我喜欢详细的回答"})
    agent = create("agents", {"name": "smoke-agent-" + marker, "provider": "DEMO", "model": "local-demo",
                              "knowledgeId": knowledge["id"], "memoryLibraryId": library["id"]})
    first = chat(agent["id"], "user-a", marker, "文档中的 LangGraph4j graph state 是什么？我喜欢什么回答？ language=Chinese")
    assert first["dst"]["turn"] == 1 and first["dpl"]["mode"] == "CONTEXT"
    assert first["nlu"]["entities"]["language"] == "Chinese"
    print("检索状态",first["retrieval"].get("knowledgeStatus"),first["retrieval"].get("memoryStatus"),len(first["evidence"]),len(first["memories"]),flush=True)
    assert len(first["evidence"]) == 1 and first["memories"] == ["我喜欢简短的回答"]
    second = chat(agent["id"], "user-a", marker, "next question")
    assert second["dst"]["turn"] == 2 and second["dst"]["historySize"] == 3
    assert second["dst"]["slots"]["language"] == "Chinese"
    other = chat(agent["id"], "user-b", marker, "我喜欢什么回答？")
    assert other["dst"]["turn"] == 1 and other["memories"] == ["我喜欢详细的回答"]
    assert "language" not in other["dst"]["slots"]
    other_params = urllib.parse.urlencode({"agentId": agent["id"], "userKey": "user-b", "sessionId": marker})
    api("DELETE", "/graph/history?" + other_params)
    restarted = chat(agent["id"], "user-b", marker, "hello")
    assert restarted["dst"]["turn"] == 1
    params = urllib.parse.urlencode({"agentId": agent["id"], "userKey": "user-a", "sessionId": marker})
    history = api("GET", "/graph/history?" + params)
    assert len(history) >= 8 and any(item["node"] == "context" for item in history)
    agent["knowledgeId"] = None
    agent["memoryLibraryId"] = None
    api("PUT", "/catalog/agents/" + str(agent["id"]), agent)
    # 记忆挂载变化后，旧会话已绑定原实体，服务端必须阻止沿用旧会话。
    try:
        chat(agent["id"], "user-a", marker, "another question")
        raise AssertionError("解除挂载后不应继续读取旧会话")
    except urllib.error.HTTPError as error:
        assert error.code == 409, error.code
    third = chat(agent["id"], "user-a", marker + "-unmounted", "another question")
    assert third["dst"]["turn"] == 1 and third["dpl"]["mode"] == "DIRECT"
    assert third["evidence"] == [] and third["memories"] == []
    print("PASS: model configuration, CRUD, both graph routes, checkpoints, user isolation, unmount")


if __name__ == "__main__":
    try:
        main()
    finally:
        for agent_id, user_key, session_id in threads:
            try:
                params = urllib.parse.urlencode({"agentId": agent_id, "userKey": user_key, "sessionId": session_id})
                api("DELETE", "/graph/history?" + params)
            except (urllib.error.HTTPError, urllib.error.URLError) as error:
                print("Checkpoint cleanup failed:", error, file=sys.stderr)
        for kind, item_id in reversed(created):
            try:
                if kind == "documents":
                    versions = api("GET", "/knowledge/documents/" + str(item_id) + "/versions")
                    for version in versions["list"]:
                        if version["publishStatus"] == "PUBLISHED":
                            api("POST", "/knowledge/versions/" + str(version["versionId"]) + "/offline", {"reason": "清理本次测试数据"})
                    api("DELETE", "/knowledge/documents/" + str(item_id))
                else:
                    api("DELETE", "/catalog/" + kind + "/" + str(item_id))
            except (urllib.error.HTTPError, urllib.error.URLError) as error:
                print("Cleanup failed:", kind, item_id, error, file=sys.stderr)
        for config_id in model_configs:
            try:
                api("DELETE", "/model-configs/" + str(config_id))
            except (urllib.error.HTTPError, urllib.error.URLError) as error:
                print("Model config cleanup failed:", error, file=sys.stderr)
