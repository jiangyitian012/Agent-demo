"""在平台临时库内验证长期记忆、复杂事件、写入任务和历史归属。所有文字由用例构造。"""
import json
import secrets
import time

import pymysql

from tool_center_smoke import Fixture


class EventFixture(Fixture):
    """只替代模型返回，规则、图、抽取调度、时间解析、事件关联和持久化均由真实后端执行。"""

    def model(self, body):
        system = body["messages"][0].get("content", "")
        if "仅从本轮用户原话" not in system:
            return super().model(body)
        text = body["messages"][-1]["content"]
        items = []
        for date, city in (("下周三", "杭州"), ("下周四", "北京")):
            event = date + "去" + city + "出差"
            if event in text:
                items.append(dict(type="EVENT", content=event, eventTime=date, eventState="PLANNED", operation="ADD"))
        if text == "那趟改到下周五":
            items.append(dict(type="EVENT", content=text, eventTime="下周五", eventState="PLANNED",
                              operation="UPDATE", target=""))
        # 受控格式错误触发真实调度器的失败重试，不修改任务表状态。
        reply = "模拟提取格式异常" if self.server.invalid_output else json.dumps(items, ensure_ascii=False)
        self.send_json({"id": "mock", "model": body["model"], "object": "chat.completion",
                        "choices": [{"index": 0, "message": {"role": "assistant", "content": reply}, "finish_reason": "stop"}]})


def library(ctx, name, agent, auto=True):
    """一名智能体、一个实体字段、一条可写事实规则。返回库和规则编号。"""
    call = ctx.call
    record = call("POST", "/memory-libraries", dict(name=name, description="短期测试"))
    lid = int(record["libraryId"])
    base = f"/memory-libraries/{lid}"
    call("PUT", base, dict(name=name, description="仅合成数据"))
    assert any(int(l["libraryId"]) == lid for l in call("GET", "/memory-libraries")["items"])
    rule = dict(name="事实与事件", type="FACT", autoUpdate=auto)
    rid = int(call("POST", base + "/rules", rule)["ruleId"])
    call("PUT", f"{base}/rules/{rid}", dict(rule, instruction="只提取明确的个人事实和行程。"))
    assert any(int(r["ruleId"]) == rid for r in call("GET", base + "/rules"))
    mounts = f"/memory-libraries/agents/{agent}/mounts"
    call("PUT", f"{mounts}/{lid}", dict(accessMode="READ_WRITE", entityIdField="userId", ruleIds=[rid]))
    assert call("GET", mounts)[0]["entityIdField"] == "userId"
    return lid, rid


def access(ctx, agent, subject):
    """先以长期凭据换取用户令牌。调用记忆接口时不接受客户端擅自指定的其他实体。"""
    key = ctx.call("POST", "/access-keys", {"name": "记忆测试", "agentId": agent})
    issued = ctx.smoke.guest.call("POST", "/open/v1/user-tokens", dict(agentId=agent, userId=subject), token=key["token"])
    return key["id"], issued["accessToken"]


def submit(ctx, path, data, token, request_id):
    """直接与异步写入共用幂等标识。内容不同或标识超出当前实体时由后端拒绝。"""
    response = ctx.smoke.guest.web.post("http://127.0.0.1:18115/api" + path, json=data,
        headers={"Authorization": "Bearer " + token, "Idempotency-Key": request_id},
        timeout=20, allow_redirects=False)
    assert response.status_code in (200, 201, 202), f"POST {path} HTTP {response.status_code}"
    return response.json()


def memory(ctx):
    """验证成员审核、确认、编辑、历史、同名外部用户隔离、撤销与遗忘。"""
    call = ctx.call
    agent = ctx.agent("实体隔离验收")
    lid, rid = library(ctx, "记忆审核", agent, auto=False)
    path = f"/memory-libraries/{lid}"
    call("PUT", path + "/semantic", {"enabled": False})
    assert not call("GET", path + "/semantic")["enabled"]
    _, first = access(ctx, agent, "same-person")
    _, second = access(ctx, agent, "same-person")
    remote = ctx.smoke.guest.call
    url = f"/open/v1/agents/{agent}/memory-libraries/{lid}"
    create = dict(content="我喜欢茉莉花茶", type="FACT", ruleId=rid)
    event = submit(ctx, url + "/entries", create, first, "test01")
    assert event["eventId"] == submit(ctx, url + "/entries", create, first, "test01")["eventId"]
    search = url + "/entries/search"
    remote("POST", search, {"entityId": "another-person"}, token=first, expect=(401,))
    assert not remote("POST", search, {}, token=first)["items"]
    items = call("POST", path + "/entries/search", {})["items"]
    assert len(items) == 1 and items[0]["status"] == "PENDING"
    entry = str(items[0]["entryId"])
    row = path + "/entries/" + entry
    call("PUT", row + "/confirm", {})
    assert remote("POST", search, {}, token=first)["items"][0]["content"] == create["content"]
    assert not remote("POST", search, {}, token=second)["items"]
    assert call("GET", path + "/subjects")["total"] == 1
    call("PUT", row, {"content": "我喜欢绿茶"})
    assert call("GET", row + "/history")
    remote("PUT", url + "/entries/" + entry, {"content": "我喜欢乌龙茶"}, token=first)
    assert remote("POST", search, {}, token=first)["items"][0]["content"] == "我喜欢乌龙茶"
    remote("DELETE", url + "/entries/" + entry, {}, token=first)
    assert not remote("POST", search, {}, token=first)["items"]
    submit(ctx, url + "/entries", create, first, "test02")
    remote("DELETE", url + "/subject-memories", {}, token=first)
    assert not call("POST", path + "/entries/search", {})["items"]
    assert call("GET", path + "/audit")["items"]
    # 专用空库用于验证卸载及删除，避免被已有任务或历史关联影响。
    cleanup_agent = ctx.agent("清理测试")
    blank, rule = library(ctx, "未使用的临时记忆库", cleanup_agent)
    call("DELETE", f"/memory-libraries/agents/{cleanup_agent}/mounts/{blank}")
    call("DELETE", f"/memory-libraries/{blank}/rules/{rule}")
    call("DELETE", f"/memory-libraries/{blank}")


def wait_state(check, target, seconds=35):
    """等待调度器实际处理，给异步写入留出时间，完成即退出。"""
    deadline = time.monotonic() + seconds
    while time.monotonic() < deadline:
        state = check()
        if state in target:
            return state
        time.sleep(0.45)
    raise AssertionError("异步任务没有进入预期状态")


def memory_model(ctx, title):
    """测试提供方使用回环地址和无效示例凭据，不可连接外部服务。"""
    name = "memory-" + secrets.token_hex(4)
    ctx.call("POST", "/model-configs", dict(provider="NEW_API", model=name, name=title, engine="DIRECT",
        enabled=True, baseUrl=ctx.base + "/v1", apiKey="smoke-local-only", toolsEnabled=True))
    return ctx.agent(title, provider="NEW_API", model=name)


def events(ctx):
    """同会话两项行程，变更语句不明确时保留待关联记录。人工关联后检查原事件与修改历史。"""
    agent = memory_model(ctx, "行程关联")
    lid, _ = library(ctx, "事件关联", agent)
    base = f"/memory-libraries/{lid}"
    call = ctx.call
    session = secrets.token_hex(12)
    user = "travel-test"
    for question in ("下周三去杭州出差，下周四去北京出差", "那趟改到下周五"):
        turn = ctx.smoke.chat(ctx.smoke.tenant, dict(agentId=agent, message=question,
                              sessionId=session, requestId=secrets.token_hex(12), userId=user))
        assert turn["memoryWrite"]["status"] == "QUEUED"
        task = str(turn["memoryWrite"]["tasks"][0]["taskId"])

        def status():
            return call("GET", base + "/tasks/" + task)["status"]
        assert wait_state(status, {"COMPLETED", "COMPLETED_EMPTY", "FAILED"}) == "COMPLETED"

    def entries():
        return call("POST", base + "/entries/search", {"externalUserId": user})["items"]

    deferred = next(item for item in entries() if item["status"] == "DEFERRED")
    entry = f"{base}/entries/{deferred['entryId']}"
    targets = call("GET", entry + "/event-candidates")
    assert len(targets) == 2
    selected = next(row for row in targets if "杭州" in row["content"])["entryId"]
    call("POST", entry + "/resolve-event", dict(targetEntryId=selected))
    resolved = next(row for row in entries() if row["entryId"] == selected)
    assert resolved["eventTime"] == "下周五"
    assert next(row for row in entries() if "北京" in row["content"])["eventTime"] == "下周四"
    assert len(call("GET", f"{base}/entries/{selected}/history")) == 1
    call("DELETE", entry)
    call("DELETE", base + "/subject-memories", dict(entityId=user))
    assert not entries()


def tasks(ctx):
    """异步抽取故障后分别通过管理端和受限第三方重试，确认只重放当前实体的原始任务。"""
    agent = memory_model(ctx, "抽取重试")
    lid, rid = library(ctx, "异步抽取", agent)
    base = f"/memory-libraries/{lid}/tasks"
    remote = ctx.smoke.guest.call
    path = f"/open/v1/agents/{agent}/memory-libraries/{lid}"
    _, token = access(ctx, agent, "async-test")
    _, foreign = access(ctx, agent, "async-test")
    ctx.fixture.invalid_output = True
    try:
        jobs = []
        for text in ("我计划下周三去杭州出差", "我计划下周四去北京出差"):
            response = submit(ctx, path + "/entries/extract-async", dict(text=text, ruleIds=[rid]), token, secrets.token_hex(6))
            assert response["status"] == "ACCEPTED"
            jobs.append(path + "/events/" + response["eventId"])

        def status():
            return remote("POST", jobs[0] + "/query", {}, token=token)["status"]
        wait_state(status, {"FAILED"})
        rows = ctx.call("GET", base)["items"]
        assert len(rows) == 2
        first = str(min(int(row["taskId"]) for row in rows))
        second = str(max(int(row["taskId"]) for row in rows))

        def other():
            return ctx.call("GET", base + "/" + second)["status"]
        wait_state(other, {"FAILED"})
        assert remote("POST", path + "/tasks/" + first + "/query", {}, token=token)["status"] == "FAILED"
        remote("POST", path + "/tasks/" + first + "/query", {}, token=foreign, expect=(401, 403))
    finally:
        ctx.fixture.invalid_output = False
    ctx.call("POST", base + "/" + first + "/retry", {})
    remote("POST", jobs[1] + "/retry", {}, token=token)
    wait_state(status, {"COMPLETED"})
    wait_state(other, {"COMPLETED"})
    assert len(remote("POST", path + "/entries/search", {}, token=token)["items"]) == 2


def migration(ctx):
    """只在本次新建空库的原始租户插入一条合成样本。验证预览、指纹、归属、重复迁移及原记录保留。"""
    tenant = ctx.smoke.owner["subjectTenantId"]
    agent = ctx.agent("归属迁移测试")
    library_id, rule_id = library(ctx, "归属目标库", agent)
    key, token = access(ctx, agent, "new-subject")
    with pymysql.connect(**ctx.db) as test, test.cursor() as db:
        db.execute("SELECT DATABASE(),code FROM aic4j_tenant WHERE id=%s", (tenant,))
        assert db.fetchone() == (ctx.db["database"], ctx.smoke.tenant.code)
        db.execute("INSERT INTO ai_memory_library(name,tenant_id) VALUES('临时来源库',1)")
        lib = db.lastrowid
        db.execute("INSERT INTO aic4j_memory_rule(library_id,type,name,fields_json,created_at,updated_at,tenant_id) "
                   "VALUES(%s,'FACT','测试事实','[]',NOW(),NOW(),1)", (lib,))
        rule = db.lastrowid
        db.execute("INSERT INTO ai_memory_entry(library_id,user_key,content,tenant_id) VALUES(%s,'legacy-sample','我喜欢蓝色',1)", (lib,))
        entry = db.lastrowid
        db.execute("INSERT INTO aic4j_memory_detail(id,rule_id,type,status,captured_at,tenant_id) "
                   "VALUES(%s,%s,'FACT','ACTIVE',NOW(),1)", (entry, rule))
        test.commit()
    endpoint = "/platform/memory-migrations"
    platform = ctx.smoke.platform.call
    ctx.call("GET", endpoint + "/legacy", expect=(403,))
    assert any(item["entryId"] == entry for item in platform("GET", endpoint + "/legacy")["list"])
    assert any(item["id"] == library_id for item in platform("GET", endpoint + f"/targets?tenantId={tenant}")["libraries"])
    plan = dict(sourceEntryId=entry, targetTenantId=tenant, targetLibraryId=library_id, targetRuleId=rule_id,
                accessKeyId=key, externalId="new-subject")
    preview = platform("POST", endpoint + "/preview", plan)
    assert not preview["alreadyMigrated"]
    plan.update(fingerprint=preview["fingerprint"])
    assert not platform("POST", endpoint, plan)["alreadyMigrated"]
    assert platform("POST", endpoint, plan)["alreadyMigrated"]
    path = f"/open/v1/agents/{agent}/memory-libraries/{library_id}/entries/search"
    assert ctx.smoke.guest.call("POST", path, {}, token=token)["items"][0]["content"] == "我喜欢蓝色"
    assert any(item["entryId"] == entry for item in platform("GET", endpoint + "/legacy")["list"])
