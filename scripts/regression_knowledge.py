"""知识库回归。文本、工作簿及单页 PDF 均在测试内构造，向量服务和兼容协议仅在回环地址模拟。"""
import io
import json
import secrets
import time
from urllib.parse import quote
import zipfile

from regression_memory import EventFixture, wait_state


class KnowledgeFixture(EventFixture):
    """用内存集合验证发往向量数据库的真实请求体及读回流程，不触碰本机已有的 Milvus 数据。"""

    def model(self, body):
        """联合路径只模拟模型的路由建议，逐项核实真实后端发给模型的上下文。"""
        if body.get("model", "").startswith("compatibility-") and body.get("stream"):
            return self.local_stream(body)
        if body.get("model") != "assembly-integration" or "仅从本轮用户原话" in body["messages"][0].get("content", ""):
            return super().model(body)
        prompt = json.dumps(body["messages"], ensure_ascii=False)
        functions = [item["function"]["name"] for item in body.get("tools", [])]
        if "submit_route_plan" not in functions:
            # 独特标记分别只出现在已发布正文、身份隔离的记忆、技能指令和真实 MCP 返回中。
            # 模拟器只记是否命中，不写入真实请求正文。
            markers = ("海拔为七百米", "茉莉花茶", "先列目录编号", "测试编号 419", "绝不可见的草稿", "另一接入方专属")
            self.server.assembly.append(tuple(key in prompt for key in markers))
            return super().model(body)
        args = dict(intent="QUERY", summary="核对茶园资料和口味偏好", sentiment="中立", entities={},
                    useMemory=True, useKnowledge=True, dependency="INDEPENDENT", skillCode="assembly-note",
                    knowledgeQuery="茶园海拔", memoryQuery="我喜欢喝什么茶", includeHistory=False,
                    toolIds=["lookup"] if "lookup" in prompt else [])
        message = self.propose("submit_route_plan", args)
        self.send_json({"id": "assembly", "object": "chat.completion", "created": 100, "model": body["model"],
                        "choices": [{"index": 0, "message": message, "finish_reason": "tool_calls"}],
                        "usage": {"prompt_tokens": 10, "completion_tokens": 6, "total_tokens": 16}})

    def local_stream(self, body):
        """模拟兼容协议分片。只在服务端实际传来上一轮历史时才返回正确代号。"""
        assert self.headers.get("Authorization") == "Bearer smoke-local-only"
        history = [item for item in body["messages"] if item["role"] == "user"]
        present = len(history) >= 2 and "山茶花" in json.dumps(history[:-1], ensure_ascii=False)
        self.server.history_checks.append(present)
        frames = []
        for index, text in enumerate(["山", "茶花" if present else "上下文缺失", ""]):
            delta = {"content": text}
            if index == 0:
                delta["role"] = "assistant"
            event = dict(id="stream-test", model=body["model"], object="chat.completion.chunk", created=200,
                         choices=[dict(delta=delta, index=0, finish_reason="stop" if not text else None)])
            frames.append("data: " + json.dumps(event, ensure_ascii=False) + "\n\n")
        frames.append("data: [DONE]\n\n")
        raw = "".join(frames).encode("utf8")
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream; charset=utf-8")
        self.send_header("Connection", "close")
        self.send_header("Content-Length", str(len(raw)))
        self.end_headers()
        self.wfile.write(raw)

    def do_POST(self):
        if self.path in ("/v1/chat/completions", "/mcp"):
            return super().do_POST()
        size = int(self.headers.get("Content-Length", 0))
        assert 0 < size < 2 * 1024 * 1024
        args = json.loads(self.rfile.read(size))
        if self.path == "/v1/embeddings":
            dimension = args.get("dimensions", 64)
            return self.send_json({"data": [dict(index=i, embedding=[1.0] + [0.0] * (dimension - 1))
                                             for i in range(len(args["input"]))]})
        if self.path == "/v1/rerank":
            n = min(args["top_n"], len(args["documents"]))
            return self.send_json({"results": [dict(index=i, relevance_score=1 - i / (n + 2)) for i in range(n)]})
        if not self.path.startswith("/v2/vectordb/"):
            return self.send_json({"code": 404}, 404)
        assert self.headers.get("Authorization") == "Bearer fixture-vector"
        name = args.get("collectionName")
        tables = self.server.collections
        rows = tables.get(name, {})
        data = {}
        if self.path.endswith("/list"):
            data = list(tables)
        elif self.path.endswith("/has"):
            data["has"] = name in tables
        elif self.path.endswith("/create"):
            tables[name] = {}
        elif self.path.endswith("/upsert"):
            if self.server.fail_index:
                return self.send_json({"code": 1500, "data": {}})
            for row in args["data"]:
                assert len(row["vector"]) == 64
                rows[row["id"]] = dict(id=row["id"], versionId=row["versionId"])
            data["upsertCount"] = len(args["data"])
        elif self.path.endswith("/get"):
            data = [rows[key] for key in args["id"] if key in rows]
        elif self.path.endswith("/search"):
            data = [dict(row, distance=0.91) for row in rows.values()][:args["limit"]]
        elif not self.path.endswith("/delete"):
            return self.send_json({"code": 404}, 404)
        self.send_json({"code": 0, "data": data})


def sources(ctx):
    """在测试租户创建两个检索模型和一个回环地址上的模拟向量实例。"""
    call = ctx.call
    store = "/retrieval-models/vector-store"
    call("PUT", store, dict(baseUrl=ctx.base, name="本机临时集合", token="fixture-vector"))
    current = call("GET", store)
    assert current["configured"] and "token" not in current
    assert call("POST", store + "/test", {})["connected"]
    items = {"vectorInstanceId": current["id"]}
    for kind, key in (("EMBEDDING", "embeddingModelConfigId"), ("RERANK", "rerankModelConfigId")):
        model = dict(modelType=kind, provider="NEW_API", name="检索" + kind, baseUrl=ctx.base + "/v1",
                     model="local-" + kind.lower(), apiKey="smoke-local-only", dimension=64)
        record = call("POST", "/retrieval-models", model)
        items[key] = record["id"]
        url = "/retrieval-models/" + str(record["id"])
        call("PUT", url, dict(model, name=kind + " 验收", apiKey=""))
        assert call("POST", url + "/test", {})["connected"]
    assert len(call("GET", "/retrieval-models")) >= 2
    return items


def models(ctx):
    """全量模型目录检查。对话和检索真实付费测试在另一个显式授权的入口执行。"""
    call = ctx.call
    providers = call("GET", "/models/providers")
    assert len(providers) == 26
    # 基于回环端点检查两套引擎的流式会话，表单、管理列表及流式正文都不能回显密钥。
    from graph_v2_smoke import verify_compatible_session
    ctx.fixture.history_checks = []
    for engine in ("DIRECT", "SPRING_AI"):
        model = "compatibility-" + engine.lower()
        saved = call("POST", "/model-configs", dict(provider="NEW_API", model=model, name=model, engine=engine,
            enabled=True, baseUrl=ctx.base + "/v1", apiKey="smoke-local-only", toolsEnabled=True))
        listed = call("GET", "/model-configs")
        assert "smoke-local-only" not in json.dumps(listed)
        assert any(c["id"] == saved["id"] and c["ready"] and c["engine"] == engine for c in listed)
        agent = ctx.agent("多轮流式检测" + engine, provider="NEW_API", model=model)
        verify_compatible_session(ctx.smoke, ctx.checkpoints, agent, model)
        print("PASS 本地兼容多轮 JSON 和 SSE", engine, flush=True)
    assert ctx.fixture.history_checks == [True, True]
    # 目录中每一种对话模型都要可存、可编辑、可删除，未补密钥不会被当作可用。
    for row in providers:
        if row["code"] == "DEMO":
            continue
        fields = dict(name=row["code"], provider=row["code"], model="smoke-chat", engine=row["engine"],
                      baseUrl=row["baseUrl"] or ctx.base + "/v1")
        if row["code"] == "OLLAMA":
            # 默认本地推理端口不在本次授权范围内，必须拒绝并改用回环测试服务。
            call("POST", "/model-configs", fields, expect=(400,))
            fields["baseUrl"] = ctx.base + "/v1"
        stored = call("POST", "/model-configs", fields)
        assert not stored["keyConfigured"] and stored["ready"] != row["keyRequired"]
        path = f"/model-configs/{stored['id']}"
        call("PUT", path, dict(fields, name="回归", enabled=False))
        call("DELETE", path)
    for capability in ("ASR", "TTS", "OCR"):
        body = dict(name="测试" + capability, capability=capability, provider="DEEPSEEK")
        item = call("POST", "/tool-models", body)
        assert not item["ready"]
        path = f"/tool-models/{item['id']}"
        assert not call("PUT", path, dict(body, name="待配置"))["keyConfigured"]
        assert any(i["id"] == item["id"] for i in call("GET", "/tool-models"))
        call("DELETE", path)
    temporary = call("POST", "/retrieval-models", dict(modelType="EMBEDDING", provider="NEW_API", name="待填",
                     baseUrl=ctx.base + "/v1", model="temp", dimension=1024))
    assert not temporary["ready"]
    call("DELETE", "/retrieval-models/" + str(temporary["id"]))


def input_pdf():
    """生成一页只有文本的合法 PDF，校验预览原件准确返回。"""
    content = b"BT /F1 14 Tf 60 700 Td (Knowledge regression fixture. Verify the original document.) Tj ET"
    objects = [
        b"<< /Type /Catalog /Pages 2 0 R >>",
        b"<< /Type /Pages /Count 1 /Kids [3 0 R] >>",
        b"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>",
        b"<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>",
        b"<< /Length %d >>\nstream\n" % len(content) + content + b"\nendstream"]
    output = bytearray(b"%PDF-1.4\n")
    offsets = []
    for index, obj in enumerate(objects, 1):
        offsets.append(len(output))
        output.extend(b"%d 0 obj\n" % index + obj + b"\nendobj\n")
    start = len(output)
    output.extend(b"xref\n0 6\n0000000000 65535 f \n")
    for offset in offsets:
        output.extend(b"%010d 00000 n \n" % offset)
    output.extend(b"trailer\n<< /Root 1 0 R /Size 6 >>\nstartxref\n%d\n%%%%EOF\n" % start)
    return bytes(output)


def poll(ctx, url):
    """预览轮询有截止时间，不因异步解析尚未结束而过早认为文档可用。"""
    deadline = time.monotonic() + 35
    while time.monotonic() < deadline:
        state = ctx.call("POST", url, {})
        if not state["pending"]:
            return state
        time.sleep(0.2)
    raise AssertionError("预览超时")


def preview(ctx):
    """导入之前不落文档，按页查看原文件和分片，重新切分、人工调整，重复提交不产生新版本。"""
    call = ctx.call
    kid = call("POST", "/knowledge", {"knowledgeName": "人工分片验收"})["knowledgeId"]
    upload = "/knowledge/documents/upload"
    content = "# 模型手册\n\n连接超时为 8 秒。先检查网络。".encode("utf8")
    options = dict(knowledgeId=kid, title="超时手册", chunkStrategy="AUTO", documentCode="manual-doc",
                   maxChunkLength=100, overlapLength=20)
    call("GET", "/knowledge/upload-policy")
    assert ctx.upload(upload + "/preview", "audit.md", content, options, "text/markdown")["chunkCount"] > 0
    job = ctx.upload(upload + "/parse", "audit.md", content, options, "text/markdown")["jobId"]
    result = poll(ctx, upload + "/parse/" + job)
    assert result["previewToken"] == job
    url = "/knowledge/preview/" + job
    ctx.smoke.foreign.call("GET", url + "/units", expect=(400,))
    assert call("GET", url + "/units")["unitSamples"]
    assert call("GET", url + "/chunks")["total"] > 0
    newer = call("POST", url + "/resegment", dict(chunkStrategy="ENTRY"))
    key = newer["unitSamples"][0]["unitKey"]
    assert call("GET", url + "/fragments?unitKey=" + quote(key, safe=""))["total"] > 0
    call("POST", url + "/adjust", dict(action="EDIT", unitKey=key, title="连接规则", content="连接规则\n连接超时为 9 秒。"))
    assert call("GET", f"/knowledge/documents?knowledgeId={kid}")["total"] == 0
    saved = call("POST", upload + "/commit", dict(previewToken=job))
    assert saved == call("POST", upload + "/commit", dict(previewToken=job))
    document = saved["document"]["documentId"]
    version = saved["version"]["versionId"]
    stored = call("GET", f"/knowledge/versions/{version}/chunks")["list"][0]
    unit = json.loads(stored["metadataJson"])["unitId"]
    assert "9 秒" in call("GET", "/knowledge/units/" + str(unit))["content"]
    resources = call("GET", "/knowledge/storage/resources")["list"]
    resource = next(item for item in resources if item.get("originalName", item.get("fileName")) == "audit.md")
    loaded = call("POST", upload + "/preview/resource", dict(options, resourceId=resource["resourceId"]))
    call("DELETE", "/knowledge/preview/" + loaded["previewToken"])
    path = f"/knowledge/documents/{document}/rechunk"
    edited = call("POST", path + "/session", options)
    call("DELETE", "/knowledge/preview/" + edited["previewToken"])
    checksum = call("POST", path + "/preview", options)["previewHash"]
    call("POST", path, dict(options, previewHash="expired"), expect=(400,))
    call("POST", path, dict(options, previewHash=checksum))
    assert call("GET", f"/knowledge/documents/{document}/versions")["total"] == 2
    original = input_pdf()
    receipt = ctx.upload(upload + "/parse", "source.pdf", original, dict(options, title="PDF"), "application/pdf")
    ref = poll(ctx, upload + "/parse/" + receipt["jobId"])
    path = "/knowledge/preview/" + ref["previewToken"]
    assert ctx.download(path + "/source") == original
    call("DELETE", path)


def knowledge(ctx):
    """知识库、文档上下线、文本召回、显式指定问答模型，以及索引故障重放。"""
    call = ctx.call
    create = {"knowledgeName": "知识库回归"}
    kid = call("POST", "/knowledge", create)["knowledgeId"]
    base = f"/knowledge/{kid}"
    call("PUT", base, dict(create, description="合成资料"))
    assert any(row["knowledgeId"] == kid for row in call("GET", "/knowledge")["list"])
    for status in ("INACTIVE", "ACTIVE"):
        call("POST", base + "/status", {"status": status})
    draft = dict(knowledgeId=kid, title="未发布的文档")
    doc = call("POST", "/knowledge/documents", draft)["documentId"]
    call("PUT", f"/knowledge/documents/{doc}", dict(draft, title="已更新"))
    call("DELETE", f"/knowledge/documents/{doc}")
    call("DELETE", base)

    kid = call("POST", "/knowledge", {"knowledgeName": "超时测试"})["knowledgeId"]
    content = "连接超时设置为 9 秒。请求超时后请先检查网络。".encode("utf8")
    saved = ctx.upload("/knowledge/documents/upload", "manual.txt", content, dict(knowledgeId=kid, title="连接超时"), "text/plain")
    version = saved["version"]["versionId"]
    path = f"/knowledge/versions/{version}"
    call("POST", path + "/publish", {"reason": "审核通过"})
    assert call("GET", f"/knowledge/chunks/search?knowledgeId={kid}&keyword=超时")["list"]
    query = dict(knowledgeId=kid, queryText="连接超时", allowSqlFallback=True, topK=5, candidateK=20)
    recalled = call("POST", "/knowledge/recall", query)
    assert recalled["resultStatus"] == "HIT" and "9 秒" in recalled["hits"][0]["quoteText"]
    assert call("GET", f"/knowledge/recalls?knowledgeId={kid}")["total"] >= 1
    prompt = dict(knowledgeId=kid, question="连接超时")
    call("POST", "/knowledge/qa", prompt, expect=(400,))
    options = dict(name="知识问答验收", model="qa-local", provider="NEW_API", baseUrl=ctx.base + "/v1",
                   apiKey="smoke-local-only", enabled=True, engine="SPRING_AI")
    model = call("POST", "/model-configs", options)
    prompt.update(modelConfigId=model["id"], target=model["target"])
    for invalid in (str(model["id"]), model["id"] + 0.25, True, -1):
        call("POST", "/knowledge/qa", dict(prompt, modelConfigId=invalid), expect=(400,))
    result = call("POST", "/knowledge/qa", prompt)
    assert result["hits"] and "419" in result["answer"]
    call("PUT", f"/model-configs/{model['id']}", dict(options, engine="DIRECT"))
    call("POST", "/knowledge/qa", prompt, expect=(409,))
    ctx.smoke.foreign.call("POST", "/knowledge/qa", prompt, expect=(409,))
    call("GET", "/knowledge/storage/instances")
    # 未指定嵌入模型时，索引进入隔离状态；仍可进行文本召回。
    tasks = f"/knowledge/{kid}/index-tasks"

    def state():
        return call("GET", tasks)[0]["status"]
    wait_state(state, {"QUARANTINED"})
    task = call("GET", tasks)[0]["taskId"]
    call("POST", tasks + f"/{task}/replay", {})
    call("POST", path + "/offline", {"reason": "结束验收"})


def workbook():
    """最小有效 XLSX，30 行可核算数据，行列权限测试只给出前三行和金额列。"""
    main = "http://schemas.openxmlformats.org/spreadsheetml/2006/main"
    relationship = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    pkg = "http://schemas.openxmlformats.org/package/2006"
    content = "application/vnd.openxmlformats-officedocument.spreadsheetml."
    records = []
    for i in range(31):
        n = i + 1
        values = ["Code", "Status", "Amount"] if i == 0 else ["K%03d" % i, "CANCEL" if i % 3 == 0 else "OK", i]
        parts = []
        for column, value in zip("ABC", values):
            coord = column + str(n)
            if isinstance(value, int):
                parts.append(f'<c r="{coord}"><v>{value}</v></c>')
            else:
                parts.append(f'<c r="{coord}" t="inlineStr"><is><t>{value}</t></is></c>')
        records.append(f'<row r="{n}">' + "".join(parts) + "</row>")
    output = io.BytesIO()
    with zipfile.ZipFile(output, "w") as book:
        book.writestr("[Content_Types].xml", f'<Types xmlns="{pkg}/content-types">'
                      '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>'
                      '<Default Extension="xml" ContentType="application/xml"/>'
                      f'<Override PartName="/xl/workbook.xml" ContentType="{content}sheet.main+xml"/>'
                      f'<Override PartName="/xl/worksheets/sheet1.xml" ContentType="{content}worksheet+xml"/></Types>')
        book.writestr("_rels/.rels", f'<Relationships xmlns="{pkg}/relationships">'
                      f'<Relationship Id="rId1" Type="{relationship}/officeDocument" Target="xl/workbook.xml"/></Relationships>')
        book.writestr("xl/workbook.xml", f'<workbook xmlns="{main}" xmlns:r="{relationship}">'
                      '<sheets><sheet name="Review" sheetId="1" r:id="rId1"/></sheets></workbook>')
        book.writestr("xl/_rels/workbook.xml.rels", f'<Relationships xmlns="{pkg}/relationships">'
                      f'<Relationship Id="rId1" Type="{relationship}/worksheet" Target="worksheets/sheet1.xml"/></Relationships>')
        book.writestr("xl/worksheets/sheet1.xml", f'<worksheet xmlns="{main}"><dimension ref="A1:C31"/>'
                      '<sheetData>' + ''.join(records) + '</sheetData></worksheet>')
    return output.getvalue()


def rag(ctx):
    """自动建索引，制造一次模拟向量写入故障，再重试、验证受限聚合、下线与恢复。"""
    from regression_memory import access
    call = ctx.call
    configs = sources(ctx)
    kid = call("POST", "/knowledge", dict(knowledgeName="结构化知识", **configs))["knowledgeId"]
    base = "/knowledge/rag/imports"
    options = dict(knowledgeId=kid, requestKey=secrets.token_hex(12))
    sample = workbook()
    mime = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    ctx.fixture.fail_index = True
    try:
        row = ctx.upload(base, "sample.xlsx", sample, options, mime)
        job = base + "/" + str(row["jobId"])
        assert ctx.upload(base, "sample.xlsx", sample, options, mime)["jobId"] == row["jobId"]
        assert call("GET", base + f"?knowledgeId={kid}")[0]["jobId"] == row["jobId"]

        def state():
            return call("GET", job)["status"]
        wait_state(state, {"FAILED"}, 60)
        assert call("GET", job)["errorCode"] == "INDEX_FAILED"
    finally:
        ctx.fixture.fail_index = False
    call("POST", job + "/retry", {})
    assert wait_state(state, {"READY", "READY_WITH_WARNING", "FAILED"}, 60) != "FAILED"
    vid = call("GET", job)["versionId"]
    tables = "/knowledge/rag/tables"
    table = call("GET", tables + "?versionId=" + str(vid))[0]
    table_id = table["tableId"]
    url = tables + "/" + str(table_id)
    status, amount = [col["columnId"] for col in table["columns"][1:]]
    count = dict(columnId=status, value="CANCEL")
    # 完成向量索引仅代表草稿就绪，审核发布前不允许查询内部明细。
    assert call("GET", job)["publishStatus"] == "DRAFT"
    call("POST", url + "/count", count, expect=(400,))
    call("POST", f"/knowledge/versions/{vid}/publish", dict(reason="表格核验通过"))
    assert call("POST", url + "/count", count)["count"] == 10
    assert len(call("POST", url + "/rows", dict(count, page=1, pageSize=4))["rows"]) == 4
    aggregate = dict(operation="SUM", columnId=amount)
    for path in ("/aggregate", "/query"):
        assert float(call("POST", url + path, aggregate)["value"]) == 465.0
    agent = ctx.agent("行列授权验收", knowledgeId=kid)
    key, token = access(ctx, agent, "table-user")
    grants = f"/access-keys/{key}/rag"
    assert any(v["versionId"] == vid for v in call("GET", grants))
    rule = dict(tableId=table_id, firstRow=2, lastRow=4, columnIds=[amount], allowStats=True, allowGroup=False, allowRows=False)
    open_url = f"/open/v1/agents/{agent}/rag/tables/{table_id}/query"
    public = ctx.smoke.guest.call
    public("POST", open_url, aggregate, token=token, expect=(403,))
    call("PUT", grants + "/" + str(vid), {"window": rule})
    result = public("POST", open_url, aggregate, token=token)
    assert float(result["value"]) == 6.0
    public("POST", open_url, dict(aggregate, operation="ROWS"), token=token, expect=(400, 403))
    public("POST", open_url, dict(operation="COUNT_VALUES", columnId=status), token=token, expect=(400, 403))
    call("POST", f"/knowledge/versions/{vid}/offline", dict(reason="测试历史恢复"))
    public("POST", open_url, aggregate, token=token, expect=(403,))
    ticket = call("POST", f"{base}/restore/{vid}?requestKey=" + secrets.token_hex(12), {})
    job = base + "/" + str(ticket["jobId"])
    assert wait_state(state, {"READY", "READY_WITH_WARNING", "FAILED"}, 60) != "FAILED"
    assert call("GET", job)["versionId"] != vid
    public("POST", open_url, aggregate, token=token, expect=(403,))
