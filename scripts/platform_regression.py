"""真实 HTTP 功能回归。仅启动本机隔离服务，既有业务库与真实外部厂商不参与。

python scripts/platform_regression.py 可执行全部用例。用 AIC4J_TEST_MODULES 指定逗号分隔的模块名。
测试组彼此独立；一组失败先继续其余组，再报告失败步骤。每次从新的临时库和空 Redis DB10 开始。
如需保存覆盖证据，指定唯一的 AIC4J_TEST_AUDIT 编号，再运行 python scripts/route_coverage.py 编号。
"""
from http.server import ThreadingHTTPServer
import os
import io
import zipfile
from pathlib import Path
import re
import secrets
import threading
import traceback

import graph_v2_smoke as graph
from regression_memory import memory, events, migration, tasks
from regression_knowledge import KnowledgeFixture, models, preview, knowledge, rag


def identity(ctx):
    """平台、租户、成员三种身份均走实际密码、Cookie、CSRF 与菜单权限流程。"""
    platform = ctx.smoke.platform.call
    admin = ctx.smoke.add_tenant()
    tenant = admin.identity["subjectTenantId"]
    base = f"/platform/tenants/{tenant}"
    call = admin.call
    assert len(call("GET", "/auth/workspaces")) == 1
    assert call("GET", "/auth/session")["subjectTenantId"] == tenant
    call("POST", "/auth/workspace", {"tenantId": tenant})
    call("POST", "/auth/workspace", {"tenantId": ctx.smoke.owner["subjectTenantId"]}, expect=(403,))
    platform("POST", "/auth/workspace", {"tenantId": tenant}, expect=(403,))
    assert any(r["id"] == tenant for r in platform("GET", "/platform/tenants"))
    call("GET", "/platform/tenants", expect=(403,))
    platform("GET", "/model-configs", expect=(403,))
    admins = platform("GET", base + "/admins")
    assert admins and admins[0]["id"] == admin.identity["userId"]
    platform("POST", base + "/admins", {"username": "auditoperator", "password": secrets.token_hex(18)})
    other = next(a for a in platform("GET", base + "/admins") if a["username"] == "auditoperator")
    target = base + "/admins/" + str(other["id"])
    for enabled in (False, True):
        platform("PUT", target + "/status", {"enabled": enabled})
    platform("POST", target + "/password", {"password": secrets.token_hex(18)})
    definitions = platform("GET", "/platform/permissions")
    menu = next(item for item in definitions if item["code"] == "menu.tenant.tools")
    platform("PUT", "/platform/permissions/" + menu["code"], dict(label=menu["label"], enabled=True))
    codes = platform("GET", base + "/permissions")["codes"]
    assert "tenant.tools.read" in codes and "tenant.tools.grant" in codes
    platform("PUT", base + "/permissions", {"codes": codes})

    role = call("POST", "/roles", {"name": "查看工具", "description": "只读权限"})
    role_url = "/roles/" + str(role["id"])
    call("PUT", role_url, {"name": "工具观察员", "description": "仅查看目录"})
    assert any(row["id"] == role["id"] for row in call("GET", "/roles"))
    assert any(row["code"] == "tenant.tools.read" for row in call("GET", "/roles/catalog"))
    call("PUT", role_url + "/permissions", {"codes": ["tenant.tools.bind"]}, expect=(400,))
    read = ["menu.tenant.tools", "tenant.tools.read"]
    call("PUT", role_url + "/permissions", {"codes": read})
    assert set(call("GET", role_url + "/permissions")["codes"]) == set(read)
    password = secrets.token_hex(18)
    account = call("POST", "/members", {"username": "reader", "password": password, "role": "TENANT_MEMBER"})
    member = "/members/" + str(account["id"])
    assert any(row["id"] == account["id"] for row in call("GET", "/members"))
    assert call("GET", member + "/roles") == []
    reader = graph.Api().login("reader", password, admin.code, "TENANT_MEMBER")
    reader.call("GET", "/tool-servers", expect=(403,))
    call("PUT", member + "/roles", {"roleIds": [role["id"]]})
    assert call("GET", member + "/roles") == [role["id"]]
    assert reader.call("GET", "/tool-servers") == []
    reader.call("POST", "/tool-servers", {"name": "越权", "protocol": "LOCAL"}, expect=(403,))
    reader.call("GET", "/model-configs", expect=(403,))
    platform("PUT", base + "/permissions", {"codes": [c for c in codes if "tools" not in c]})
    reader.call("GET", "/tool-servers", expect=(403,))
    platform("PUT", base + "/permissions", {"codes": codes})
    call("PUT", member + "/roles", {"roleIds": []})
    reader.call("GET", "/tool-servers", expect=(403,))
    call("DELETE", role_url)
    call("PUT", member + "/status", {"enabled": False})
    reader.call("GET", "/auth/session", expect=(401,))
    call("PUT", member + "/status", {"enabled": True})
    new = secrets.token_hex(18)
    call("POST", member + "/password", {"password": new})
    logged = graph.Api().login("reader", new, admin.code, "TENANT_MEMBER")
    logged.call("POST", "/auth/logout")
    logged.call("GET", "/auth/session", expect=(401,))
    platform("PUT", base + "/status", {"enabled": False})
    call("GET", "/auth/session", expect=(401,))
    platform("PUT", base + "/status", {"enabled": True})


def workspace(ctx):
    """工作区保存关联更新必须原子提交。无效短期记忆轮数不能改掉原智能体名称。"""
    call = ctx.call
    prompt = {"name": "测试模板", "content": "请围绕可核对的资料作答。"}
    pid = call("POST", "/catalog/prompts", prompt)["id"]
    call("PUT", f"/catalog/prompts/{pid}", dict(prompt, name="实验模板"))
    assert any(row["name"] == "实验模板" for row in call("GET", "/catalog/prompts"))
    row = {"name": "工作区助手", "provider": "DEMO", "model": "demo", "promptId": pid}
    agent = call("POST", "/catalog/agents", row)["id"]
    url = f"/agents/{agent}/options"
    call("PUT", url, dict(historyTurns=0, voiceMode="TEXT", reviewMode="OFF"))
    assert call("GET", url)["historyTurns"] == 0
    opts = dict(historyTurns=3, voiceMode="TEXT", reviewMode="ALWAYS", historyArchiveEnabled=True)
    saved = call("PUT", url + "/workspace", dict(agent=row, options=opts))
    assert all(saved[k] == v for k, v in opts.items())
    call("PUT", url + "/workspace", dict(agent=dict(row, name="未提交"), options=dict(opts, historyTurns=31)), expect=(400,))
    assert next(v for v in call("GET", "/catalog/agents") if v["id"] == agent)["name"] == row["name"]
    assert call("GET", url)["historyTurns"] == 3
    ctx.smoke.foreign.call("GET", url, expect=(400,))
    path = f"/agents/{agent}/plugins"
    body = dict(toolId="legacy_http", name="旧版 HTTP JSON", description="独立插件回归", protocol="HTTP_JSON",
                endpointUrl=ctx.base + "/fixture", schema={"type": "object", "properties": {}})
    plugin = call("POST", path, body)
    entry = path + "/" + str(plugin["id"])
    call("PUT", entry, dict(body, enabled=False))
    assert not call("GET", path)[0]["enabled"]
    call("DELETE", entry)
    assert call("GET", path) == []
    call("DELETE", f"/catalog/agents/{agent}")
    call("DELETE", f"/catalog/prompts/{pid}")


def tools(ctx):
    """工具目录生命周期，联网过程仅访问回环测试服务。"""
    call = ctx.call
    server = dict(name="测试连接", protocol="MCP_HTTP", endpointUrl=ctx.base + "/mcp", authType="NONE", enabled=True)
    saved = call("POST", "/tool-servers", server)
    srv = f"/tool-servers/{saved['id']}"
    updated = call("PUT", srv, dict(server, name="测试目录", revision=saved["revision"]))
    probe = call("POST", srv + "/probe", {"revision": updated["revision"]})
    assert probe["verifyStatus"] == "PASSED" and len(probe["tools"]) == 2
    ready = call("PUT", srv + "/selection", dict(revision=probe["revision"], names=["lookup"]))
    assert next(row for row in call("GET", "/tool-servers") if row["id"] == saved["id"])["ready"]
    agent = ctx.agent("目录授权测试")
    chosen = call("POST", f"/agents/{agent}/tool-bindings",
                  dict(name="lookup", toolId="lookup", serverId=saved["id"], revision=ready["revision"]))
    token = call("POST", "/access-keys", {"name": "只读接入", "agentId": agent})
    base = f"/access-keys/{token['id']}"
    assert any(r["id"] == token["id"] for r in call("GET", "/access-keys"))
    initial = call("GET", base + "/tools")
    assert not initial["items"][0]["granted"]
    grant = dict(version=initial["version"], pluginIds=[chosen["id"]])
    assert call("PUT", base + "/tools", grant)["items"][0]["granted"]
    call("PUT", base + "/tools", grant, expect=(409,))
    replacement = call("POST", base + "/rotate", {})
    assert replacement["token"] != token["token"]
    ctx.smoke.guest.call("POST", "/open/v1/user-tokens", {"agentId": agent, "userId": "fixture"},
                         token=token["token"], expect=(401,))
    call("DELETE", f"/agents/{agent}/plugins/{chosen['id']}")
    call("DELETE", srv + "?revision=" + str(ready["revision"]))


def skills(ctx):
    """Markdown / ZIP 导入、审核驳回、修订发布、导出、挂载、授权、评测和下线。"""
    call = ctx.call
    for label in ("md", "zip"):
        code = "regression-" + label
        data = f"---\nname: {code}\ndescription: 文档总结\n---\n# 步骤\n提取原文要点。".encode("utf8")
        if label == "zip":
            buf = io.BytesIO()
            with zipfile.ZipFile(buf, "w") as package:
                package.writestr("SKILL.md", data)
                package.writestr("references/steps.md", "整理段落")
            data = buf.getvalue()
        uploaded = ctx.upload("/skills/import", "SKILL." + label, data)
        assert uploaded["skill"]["code"] == code and uploaded["version"]["status"] == "DRAFT"
    meta = {"name": "摘要", "description": "总结材料", "code": "regression-summary"}
    sid = call("POST", "/skills", meta)["id"]
    url = f"/skills/{sid}"
    call("PUT", url, dict(meta, category="文档"))
    assert any(item["id"] == sid for item in call("GET", "/skills"))
    body = dict(versionNo="1.0.0", markdown="---\nname: regression-summary\ndescription: 总结材料\n---\n# 执行\n输出三点。",
                knowledgeMode="INHERIT", memoryMode="INHERIT", triggers=["总结"])
    vid = call("POST", url + "/versions", body)["id"]
    version = url + "/versions/" + str(vid)
    call("PUT", version, dict(body, triggers=["摘要", "总结"]))
    assert call("GET", url + "/versions")[0]["id"] == vid
    for filename in ("one.md", "two.md"):
        ctx.upload(version + "/assets", filename, "仅用于回归".encode("utf8"), {"path": "references/" + filename})
    assets = call("GET", version + "/assets")
    assert len(assets) == 2
    call("DELETE", version + "/assets/" + str(assets[0]["id"]))
    assert len(call("GET", version + "/assets")) == 1
    call("GET", version + "/scan")
    call("POST", version + "/publish", {}, expect=(400,))
    assert call("POST", version + "/submit", {})["status"] == "PENDING"
    assert call("POST", version + "/reject", {"note": "回归审核驳回"})["status"] == "DRAFT"
    call("POST", version + "/submit", {})
    assert call("POST", version + "/publish", {})["status"] == "PUBLISHED"
    assert len(call("GET", version + "/reviews")) == 4
    package = ctx.download(version + "/export")
    with zipfile.ZipFile(io.BytesIO(package)) as exported:
        assert "SKILL.md" in exported.namelist() and len(exported.namelist()) >= 2
    agent = ctx.agent("评测智能体")
    bind = f"/agents/{agent}/skills"
    definition = dict(skillId=sid, versionId=vid, triggerMode="AUTO", priority=5)
    binding = call("POST", bind, definition)
    item = bind + "/" + str(binding["id"])
    call("PUT", item, dict(definition, priority=6))
    assert call("GET", bind)[0]["priority"] == 6
    key = call("POST", "/access-keys", {"name": "技能验收", "agentId": agent})
    permissions = f"/access-keys/{key['id']}/skills"
    assert not call("GET", permissions)[0]["granted"]
    call("PUT", permissions, {"skillIds": [sid]})
    assert call("GET", permissions)[0]["granted"]
    case = {"name": "评测", "inputText": "总结测试要求", "expectedText": "演示模式"}
    sample = url + "/cases/" + str(call("POST", url + "/cases", case)["id"])
    call("PUT", sample, dict(case, name="评测修订"))
    assert call("GET", url + "/cases")[0]["name"] == "评测修订"
    evaluation = call("POST", sample + "/run", dict(agentId=agent, userId="test-skill"))
    result = evaluation["result"]
    ctx.checkpoints.register(result["threadId"], result["turnId"])
    assert evaluation["status"] == "PASS"
    assert call("GET", url + "/evaluations")["passed"] == 1
    assert call("GET", f"/skills/runs?skillId={sid}")
    call("DELETE", sample)
    call("PUT", permissions, {"skillIds": []})
    call("DELETE", item)
    assert call("POST", version + "/offline", {})["status"] == "OFFLINE"
    call("DELETE", url)


def approvals(ctx):
    """开放用户批准、管理端取消。测试工具只在回环地址记录幂等键，绝不访问真实工具。"""
    import hashlib
    from regression_memory import access, memory_model

    call, public, store = ctx.call, ctx.smoke.guest.call, ctx.checkpoints
    before = len(ctx.fixture.actions)
    agent = memory_model(ctx, "待办确认验收")
    saved = call("POST", "/tool-servers", dict(name="审批测试", protocol="MCP_HTTP",
        endpointUrl=ctx.base + "/mcp", authType="NONE", enabled=True))
    server = f"/tool-servers/{saved['id']}"
    probe = call("POST", server + "/probe", dict(revision=saved["revision"]))
    selected = call("PUT", server + "/selection", dict(revision=probe["revision"], names=["lookup"]))
    chosen = call("POST", f"/agents/{agent}/tool-bindings",
                  dict(name="lookup", toolId="lookup", serverId=saved["id"], revision=selected["revision"]))
    key, token = access(ctx, agent, "subject")
    other, stranger = access(ctx, agent, "subject")
    grant = f"/access-keys/{key}/tools"
    call("PUT", grant, dict(version=call("GET", grant)["version"], pluginIds=[chosen["id"]]))
    identity = dict(agentId=agent, userId="subject", sessionId=secrets.token_hex(12))
    question = dict(identity, message="请调用已挂载的目录查询工具查找示例资料", requestId=secrets.token_hex(12))
    try:
        result = public("POST", "/open/v1/chat", question, token=token)
        assert result["status"] == "NEEDS_CONFIRMATION"
        pending = public("POST", "/open/v1/pending", identity, token=token)["confirmation"]
        assert pending["toolId"] == "lookup" and pending == result["confirmation"]
        assert public("POST", "/open/v1/pending", identity, token=stranger)["status"] == "NONE"
        decision = dict(identity, checkpointId=pending["checkpointId"], token=pending["token"], approved=True)
        public("POST", "/open/v1/confirm", decision, token=stranger, expect=(409,))
        public("POST", "/open/v1/confirm", dict(decision, token="invalid"), token=token, expect=(409,))
        assert len(ctx.fixture.actions) == before
        result = public("POST", "/open/v1/confirm", decision, token=token)
        assert result["status"] == "COMPLETED" and "trace" not in result
        public("POST", "/open/v1/confirm", decision, token=token, expect=(409,))
        assert public("POST", "/open/v1/chat", question, token=token)["response"] == result["response"]
        assert len(ctx.fixture.actions) == before + 1
        store.external(question, key)
    finally:
        prefix = store.PREFIX + "thread:name:"
        for active in store.external_threads(agent, key):
            store.register(active[len(prefix):-len(":active")])
    owner = ctx.smoke.owner
    tag = f"{owner['subjectTenantId']}\nadmin-{owner['userId']}\n{agent}\nsubject\n{identity['sessionId']}"
    store.register(f"agent-{agent}-" + hashlib.sha256(tag.encode()).hexdigest())
    result = call("POST", "/graph/chat", question)
    pending = call("POST", "/graph/pending", identity)["confirmation"]
    assert pending == result["confirmation"] and pending["toolId"] == "lookup"
    decision = dict(identity, checkpointId=pending["checkpointId"], token=pending["token"], approved=False)
    cancelled = call("POST", "/graph/confirm", decision)
    store.register(cancelled["threadId"], cancelled.get("turnId"))
    assert cancelled["status"] == "COMPLETED" and len(ctx.fixture.actions) == before + 1
    assert call("POST", "/graph/pending", identity)["status"] == "NONE"
    call("POST", "/graph/confirm", dict(decision, approved=True), expect=(409,))
    assert len(ctx.fixture.actions) == before + 1

    # 同一主体的另一个接入凭据从授权变为撤销，不能再看以前的工具参数或批准原动作。
    url = f"/access-keys/{other}/tools"
    current = call("PUT", url, dict(version=call("GET", url)["version"], pluginIds=[chosen["id"]]))
    initial = public("POST", "/open/v1/chat", question, token=stranger)["confirmation"]
    assert initial["approvalAllowed"] and initial["toolId"] == "lookup"
    call("PUT", url, dict(version=current["version"], pluginIds=[]))
    removed = public("POST", "/open/v1/pending", identity, token=stranger)["confirmation"]
    assert not removed["approvalAllowed"] and set(removed) == {"token", "expiresAt", "checkpointId", "approvalAllowed"}
    decision = dict(identity, checkpointId=initial["checkpointId"], token=initial["token"], approved=True)
    public("POST", "/open/v1/confirm", decision, token=stranger, expect=(409,))
    safe = public("POST", "/open/v1/confirm", dict(decision, approved=False), token=stranger)
    store.external(question, other)
    assert set(safe) == {"requestId", "status", "response"} and safe["status"] == "COMPLETED"
    assert len(ctx.fixture.actions) == before + 1


def legacy(ctx):
    """补测通用目录下的旧资源接口。编辑记忆只允许改内容，不能越过迁移审核更改实体或库。"""
    call = ctx.call
    catalog = "/catalog/"
    for kind in ("knowledge", "memory-libraries"):
        url = catalog + kind
        parent = call("POST", url, dict(name="独立历史资源"))["id"]
        call("PUT", f"{url}/{parent}", dict(name="历史资源回归"))
        assert any(row["id"] == parent for row in call("GET", url))
        entry = kind == "memory-libraries"
        leaf = catalog + ("memory-entries" if entry else "documents")
        attributes = dict(userKey="subject-A", libraryId=parent) if entry else dict(knowledgeId=parent, name="旧版文档")
        fields = dict(attributes, content="合成资料")
        target = leaf + "/" + str(call("POST", leaf, fields)["id"])
        if entry:
            second = call("POST", url, dict(name="本次另一个空库"))["id"]
            call("PUT", target, dict(fields, userKey="subject-a"), expect=(400,))
            call("PUT", target, dict(fields, libraryId=second), expect=(400,))
            call("DELETE", f"{url}/{second}")
        call("PUT", target, dict(fields, content="更新合成资料"))
        query = leaf + "?parentId=" + str(parent)
        assert call("GET", query)[0]["content"] == "更新合成资料"
        assert ctx.smoke.foreign.call("GET", query) == []
        if not entry:
            rows = call("GET", f"/knowledge/documents?knowledgeId={parent}")["list"]
            assert rows[0]["status"] == "DRAFT" and not rows[0].get("currentVersionId")
            profile = dict(knowledgeId=parent, queryText="合成资料", allowSqlFallback=True)
            assert not call("POST", "/knowledge/recall", profile)["hits"]
        call("DELETE", target)
        assert call("GET", query) == []
        call("DELETE", f"{url}/{parent}")


def integrated(ctx):
    """同一位第三方终端用户，联合检索知识、长期记忆和技能，经本人确认后调用一次 MCP。"""
    from regression_memory import access, library, submit
    call, public, checkpoints = ctx.call, ctx.smoke.guest.call, ctx.checkpoints
    ctx.fixture.assembly = []
    saved_actions = len(ctx.fixture.actions)

    # 两篇相似文档，只有第一篇已经发布。第二篇包含醒目的错误信息用于检测误召回。
    kid = call("POST", "/knowledge", {"knowledgeName": "联合资料"})["knowledgeId"]
    for title, contents in (("茶园海拔", "茶园海拔为七百米。茶园位于山坡。"),
                            ("茶园海拔补充", "茶园海拔为三千米，绝不可见的草稿。")):
        saved = ctx.upload("/knowledge/documents/upload", "garden.txt", contents.encode("utf8"),
                           dict(knowledgeId=kid, title=title), "text/plain")
        if title == "茶园海拔":
            call("POST", f"/knowledge/versions/{saved['version']['versionId']}/publish", {"reason": "合成资料复核"})
    model = "assembly-integration"
    call("POST", "/model-configs", dict(provider="NEW_API", model=model, name="联合验证", engine="SPRING_AI",
         enabled=True, baseUrl=ctx.base + "/v1", apiKey="smoke-local-only", toolsEnabled=True))
    agent = ctx.agent("联合验证", provider="NEW_API", model=model, knowledgeId=kid)
    lid, rid = library(ctx, "茶饮偏好", agent)
    remote = call("POST", "/tool-servers", dict(name="联合目录", protocol="MCP_HTTP",
        endpointUrl=ctx.base + "/mcp", authType="NONE", enabled=True))
    server = f"/tool-servers/{remote['id']}"
    probe = call("POST", server + "/probe", {"revision": remote["revision"]})
    selected = call("PUT", server + "/selection", dict(revision=probe["revision"], names=["lookup"]))
    chosen = call("POST", f"/agents/{agent}/tool-bindings",
                  dict(name="lookup", toolId="lookup", serverId=remote["id"], revision=selected["revision"]))

    # 版本声明必须使用两类资料并限制一个工具，挂载与接入凭据分别授权。
    code = "assembly-note"
    sid = call("POST", "/skills", dict(name="茶园资料", code=code, description="联合核对"))["id"]
    versions = f"/skills/{sid}/versions"
    source = "---\nname: assembly-note\ndescription: 联合核对\n---\n# 执行\n先列目录编号，再列海拔和茶饮偏好。"
    vid = call("POST", versions, dict(versionNo="1.0.0", markdown=source, knowledgeMode="REQUIRE",
               memoryMode="REQUIRE", toolIds=["lookup"], triggers=["茶园"]))["id"]
    call("POST", f"{versions}/{vid}/submit", {})
    call("POST", f"{versions}/{vid}/publish", {})
    call("POST", f"/agents/{agent}/skills", dict(skillId=sid, versionId=vid, triggerMode="EXPLICIT", priority=5))
    subject = "isolation-person"
    key, token = access(ctx, agent, subject)
    _, other = access(ctx, agent, subject)
    grant = f"/access-keys/{key}/tools"
    call("PUT", grant, dict(version=call("GET", grant)["version"], pluginIds=[chosen["id"]]))
    call("PUT", f"/access-keys/{key}/skills", {"skillIds": [sid]})
    url = f"/open/v1/agents/{agent}/memory-libraries/{lid}/entries"
    for ticket, tea in ((token, "我喜欢喝茉莉花茶"), (other, "我喜欢喝另一接入方专属花茶")):
        submit(ctx, url, dict(content=tea, type="FACT", ruleId=rid), ticket, "assembly-1")
        items = public("POST", url + "/search", {}, token=ticket)["items"]
        assert len(items) == 1 and items[0]["content"] == tea

    identity = dict(agentId=agent, userId=subject, sessionId=secrets.token_hex(12))
    question = dict(identity, message="请查茶园海拔，结合我喜欢喝的茶并用目录工具核对编号。",
                    skill=dict(code=code, version="1.0.0", input={}), requestId=secrets.token_hex(12))
    try:
        opened = public("POST", "/open/v1/chat", question, token=token)
        if opened["status"] == "COMPLETED":
            checkpoints.external(question, key)
        print("Assembly state", opened["status"], flush=True)
        assert opened["status"] == "NEEDS_CONFIRMATION" and saved_actions == len(ctx.fixture.actions)
        step = opened["confirmation"]
        assert step["toolId"] == "lookup"
        decision = dict(identity, checkpointId=step["checkpointId"], token=step["token"], approved=True)
        public("POST", "/open/v1/confirm", decision, token=other, expect=(409,))
        assert saved_actions == len(ctx.fixture.actions)
        done = public("POST", "/open/v1/confirm", decision, token=token)
        checkpoints.external(question, key)
        print("Assembly evidence flags", ctx.fixture.assembly, flush=True)
        assert done["status"] == "COMPLETED" and "419" in done["response"]
        assert "trace" not in done and "memories" not in done and "toolResults" not in done
        # 开放接口允许消费公开引用，不返回片段原文、内部路径、向量分数和记忆明细。
        assert done["evidence"] and done["evidence"][0]["index"] == 1
        for citation in done["evidence"]:
            assert set(citation) <= {"index", "title", "versionId", "page", "pageStart", "pageEnd"}
            assert citation.get("title") == "茶园海拔"
        assert (True, True, True, True, False, False) in ctx.fixture.assembly
        assert all(not any(flags[-2:]) for flags in ctx.fixture.assembly)
        assert public("POST", "/open/v1/chat", question, token=token)["response"] == done["response"]
        assert len(ctx.fixture.actions) == saved_actions + 1
        assert call("GET", f"/skills/runs?skillId={sid}")
    finally:
        prefix = checkpoints.PREFIX + "thread:name:"
        for active in checkpoints.external_threads(agent, key):
            checkpoints.register(active[len(prefix):-len(":active")])


class Suite:
    """隔离测试各自只操作新建的资源，失败时不输出任何请求头或输入正文。"""

    def __init__(self, fixture):
        self.fixture = fixture
        self.authority = "127.0.0.1:" + str(fixture.server_port)
        self.base = "http://" + self.authority
        self.errors = []

    def configure(self, env):
        match = re.fullmatch(r"jdbc:mysql://127\.0\.0\.1:3307/(aic4j_it_[0-9a-f]{16})\?.+", env["SPRING_DATASOURCE_URL"])
        assert match and env["REDIS_DATABASE"] == "10"
        self.db = dict(host="127.0.0.1", port=3307, user=env["DB_USER"], password=env["DB_PASSWORD"], database=match[1])
        env.update(AIC4J_MODEL_HOSTS=self.authority, AIC4J_TOOL_PRIVATE_HOSTS=self.authority,
                   APP_SECURITY_ALLOWED_VECTOR_HOSTS=self.authority, AIC4J_RETRIEVAL_HOSTS=self.authority, SERVER_ADDRESS="127.0.0.1")

    def upload(self, path, filename, content, form=None, mime="application/octet-stream"):
        """通过 Vite 代理发送当前租户的小型合成文件，不读取用户磁盘中的文档。"""
        response = self.smoke.tenant.web.post("http://127.0.0.1:18115/api" + path, data=form,
            files={"file": (filename, content, mime)}, timeout=30, allow_redirects=False)
        assert response.status_code in (200, 201, 204), f"POST {path} HTTP {response.status_code}"
        return response.json() if response.content else None

    def download(self, path):
        """下载已知测试记录并在内存中核对，不向本地写入二进制内容。"""
        response = self.smoke.tenant.web.get("http://127.0.0.1:18115/api" + path,
            timeout=30, allow_redirects=False)
        assert response.status_code == 200, f"GET {path} HTTP {response.status_code}"
        return response.content

    def agent(self, name, **extra):
        data = dict(name=name, provider="DEMO", model="demo")
        data.update(extra)
        return self.call("POST", "/catalog/agents", data)["id"]

    def before_restart(self, smoke, checkpoints):
        self.smoke, self.checkpoints, self.call = smoke, checkpoints, smoke.tenant.call
        checks = [identity, integrated, legacy, approvals, models, rag, preview, knowledge, memory, events, tasks, migration, skills, workspace, tools]
        selected = set(filter(None, os.getenv("AIC4J_TEST_MODULES", "").split(",")))
        assert selected <= {check.__name__ for check in checks}
        for check in checks:
            if selected and check.__name__ not in selected:
                continue
            try:
                check(self)
                print("PASS HTTP", check.__name__, flush=True)
            except Exception as error:
                self.errors.append(check.__name__)
                print("FAILED HTTP", check.__name__, type(error).__name__, flush=True)
                for frame in traceback.extract_tb(error.__traceback__):
                    print(" ", Path(frame.filename).name, frame.lineno, frame.name, flush=True)
                if type(error) is AssertionError and re.match(r"^(GET|POST|PUT|DELETE) /", str(error)):
                    print(re.sub(r"[0-9a-zA-Z_-]{24,}", "[省略]", str(error)), flush=True)

    def after_restart(self, smoke, checkpoints):
        if self.errors:
            raise AssertionError("未通过的模块 " + ", ".join(self.errors))


if __name__ == "__main__":
    with ThreadingHTTPServer(("127.0.0.1", 0), KnowledgeFixture) as fixture:
        fixture.collections = {}
        fixture.fail_index = False
        fixture.invalid_output = False
        fixture.actions, fixture.views = [], []
        thread = threading.Thread(target=fixture.serve_forever, daemon=True)
        thread.start()
        try:
            graph.main(Suite(fixture))
        finally:
            fixture.shutdown()
            thread.join(5)
