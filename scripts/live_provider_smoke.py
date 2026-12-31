"""需明确打开 AIC4J_LIVE_TESTS=1 才会调用实际厂商并消耗少量额度。

仅从本机 ai-lg4j 的 aiLanggraph 租户只读查询固定模型的加密配置。测试使用随机临时数据库、
空 Redis DB10、隔离租户、合成内容、固定的官方服务地址，不复制原有业务数据或主密钥。
推荐用 verify_release.py --live 执行。单独运行时先打包并设置 AIC4J_TEST_JAR=1。
"""
import hashlib
import os
from pathlib import Path
import re
import secrets
import time

import pymysql

import graph_v2_smoke as graph


class Live:
    """重用带隔离与定向清理的测试启动器。测试环境之外不会创建模型、智能体或会话。"""

    def __init__(self):
        if os.environ.get("AIC4J_LIVE_TESTS") != "1" or not __debug__:
            raise RuntimeError("需要授权真实模型测试，且不能关闭断言")
        # 独立工作树直接读取明确指定的既有密钥文件，不将其复制到测试目录。
        self.master = Path(os.environ.get("AIC4J_LIVE_MASTER_KEY_FILE", graph.ROOT / "backend/data/master.key")).resolve()
        if not self.master.is_file() or self.master.stat().st_size == 0:
            raise RuntimeError("原始主密钥文件不存在，已取消测试")
        self.stamp = self.master.stat().st_mtime_ns
        self.failures = []
        self.models = {}
        self.retrieval = {}
        self.media = {}

    def configure(self, env):
        """校验测试库归属标识，不接受外部传入的模型地址和接入凭据。"""
        match = re.fullmatch(r"jdbc:mysql://127\.0\.0\.1:3307/(aic4j_it_[a-f0-9]{16})\?.+", env["SPRING_DATASOURCE_URL"])
        assert match and env["REDIS_DATABASE"] == "10"
        self.target = match[1]
        self.db = dict(host="127.0.0.1", port=3307, user=env["DB_USER"], password=env["DB_PASSWORD"])
        env.update(AIC4J_MASTER_KEY_FILE=str(self.master), SERVER_ADDRESS="127.0.0.1",
                   DEEPSEEK_URL="https://api.deepseek.com/chat/completions",
                   BAILIAN_URL="https://dashscope.aliyuncs.com/compatible-mode/v1/chat/completions")

    def provision(self, smoke):
        """数据库客户端只搬运密文。用户提供的密钥不会经过脚本的标准输入输出。"""
        tenant = smoke.owner["subjectTenantId"]
        assert tenant > 1 and re.fullmatch("smoke[a-f0-9]{10}", smoke.tenant.code)
        with pymysql.connect(**self.db, database="ai-lg4j") as source, pymysql.connect(**self.db, database=self.target) as test:
            with source.cursor() as src, test.cursor() as dst:
                src.execute("START TRANSACTION READ ONLY")
                dst.execute("SELECT code FROM aic4j_tenant WHERE id=%s", (tenant,))
                assert dst.fetchone() == (smoke.tenant.code,)
                for provider, name in (("DEEPSEEK", "deepseek-flash"), ("BAILIAN", "qwen-plus")):
                    src.execute("SELECT m.key_ciphertext FROM ai_model_config m JOIN aic4j_tenant t ON m.tenant_id=t.id "
                                "WHERE LOWER(t.code)='ailanggraph' AND t.enabled=1 AND m.provider=%s AND m.model=%s "
                                "AND LENGTH(m.key_ciphertext)>0 ORDER BY m.id DESC LIMIT 1", (provider, name))
                    row = src.fetchone()
                    if not row:
                        raise RuntimeError("缺少用于验收的 " + name + " 密钥")
                    dst.execute("INSERT INTO ai_model_config(tenant_id,name,provider,model,key_ciphertext) VALUES(%s,%s,%s,%s,%s)",
                                (tenant, "回归-" + name, provider, name, row[0]))
                    self.models[provider] = dst.lastrowid
                for kind, name in (("EMBEDDING", "text-embedding-v4"), ("RERANK", "qwen3-rerank")):
                    src.execute("SELECT m.key_ciphertext FROM aic4j_retrieval_model m JOIN aic4j_tenant t ON m.tenant_id=t.id "
                                "WHERE LOWER(t.code)='ailanggraph' AND t.enabled=1 AND m.provider='BAILIAN' "
                                "AND m.model_type=%s AND m.model=%s AND LENGTH(m.key_ciphertext)>0 ORDER BY m.id DESC LIMIT 1",
                                (kind, name))
                    row = src.fetchone()
                    if not row:
                        raise RuntimeError("缺少用于验收的 " + name + " 密钥")
                    dst.execute("INSERT INTO aic4j_retrieval_model(tenant_id,name,provider,model,model_type,dimension,base_url,"
                                "key_ciphertext,created_at,updated_at) VALUES(%s,%s,'BAILIAN',%s,%s,1024,"
                                "'https://dashscope.aliyuncs.com/api/v1',%s,NOW(),NOW())", (tenant, "回归-" + name, name, kind, row[0]))
                    self.retrieval[kind] = dst.lastrowid
                source.rollback()
                test.commit()
        print("PASS 四项配置只读核对，测试租户只使用固定上游和合成文本", flush=True)

    def verify(self, label, path):
        """仅记录测试项、成功标志和耗时，不记录响应正文、URL 参数和认证信息。"""
        start = time.monotonic()
        try:
            response = self.call("POST", path + "/test", {})
            assert response["connected"] is True
            if label == "EMBEDDING":
                assert "1024" in response["message"]
            print("PASS LIVE", label, round(time.monotonic() - start, 2), "s", flush=True)
            return True
        except Exception as error:
            self.failures.append(label)
            print("FAILED LIVE", label, type(error).__name__, flush=True)
            return False

    def switch(self, provider, engine):
        model = "deepseek-flash" if provider == "DEEPSEEK" else "qwen-plus"
        path = "/model-configs/" + str(self.models[provider])
        item = self.call("PUT", path, dict(name="回归-" + model, provider=provider, model=model,
                                          engine=engine, enabled=True, timeoutSeconds=25, toolsEnabled=True))
        assert item["ready"] and item["engine"] == engine
        success = self.verify(provider + " " + engine, path)
        if success:
            listed = next(row for row in self.call("GET", "/model-configs") if row["id"] == item["id"])
            state = listed["health"]
            assert state["total"] >= 1 and state["state"] == "CLOSED" and state["failures"] == 0
        return success

    def before_restart(self, smoke, checkpoints):
        self.provision(smoke)
        self.call = smoke.tenant.call
        self.ds = self.switch("DEEPSEEK", "DIRECT")
        self.ali = self.switch("BAILIAN", "DIRECT")
        for kind, model_id in self.retrieval.items():
            self.verify(kind, "/retrieval-models/" + str(model_id))
        if self.ds:
            for kind in ("TTS", "ASR", "OCR"):
                config = self.call("POST", "/tool-models", dict(name="回归-" + kind, provider="DEEPSEEK",
                                   capability=kind, chatConfigId=self.models["DEEPSEEK"]))
                self.media[kind] = config["id"]
                self.verify(kind, "/tool-models/" + str(config["id"]))
            if not self.failures:
                self.voice(smoke)
        self.ali_spring = self.switch("BAILIAN", "SPRING_AI")
        self.ds_spring = self.switch("DEEPSEEK", "SPRING_AI")
        if self.ali_spring:
            self.compatibility(smoke, checkpoints)
        self.decision = None
        if self.ds_spring:
            self.propose(smoke, checkpoints)

    def voice(self, smoke):
        """用测试合成的短句作为录音，依次验证管理端、第三方、语音识别、对话和语音合成。"""
        agent = self.call("POST", "/catalog/agents", {"name": "语音验收", "provider": "DEEPSEEK", "model": "deepseek-flash"})["id"]
        opts = dict(historyTurns=2, voiceMode="CASCADE", asrConfigId=self.media["ASR"],
                    ttsConfigId=self.media["TTS"], voiceId="stella", reviewMode="EVIDENCE", historyArchiveEnabled=True)
        saved = self.call("PUT", f"/agents/{agent}/options", opts)
        assert all(saved[k] == v for k, v in opts.items())
        key = self.call("POST", "/access-keys", {"name": "语音验收", "agentId": agent})
        user = "speech-" + secrets.token_hex(6)
        token = smoke.guest.call("POST", "/open/v1/user-tokens", {"agentId": agent, "userId": user},
                                 token=key["token"])["accessToken"]
        root = "http://127.0.0.1:18115/api"
        auth = {"Authorization": "Bearer " + token}
        url = f"/open/v1/agents/{agent}/voice"
        plain = "你好，请用一句话介绍人工智能。"
        send = dict(allow_redirects=False, timeout=40)
        # 管理端产生测试输入，第三方只能使用绑定在智能体上的能力。
        wave = smoke.tenant.web.post(root + "/voice/tts", json=dict(configId=self.media["TTS"], text=plain), **send)
        assert wave.status_code == 200 and wave.content[:4] == b"RIFF" and len(wave.content) > 44
        file = {"file": ("input.wav", wave.content, "audio/wav")}
        invalid = smoke.guest.web.post(root + url + "/asr", files=file, **send)
        assert invalid.status_code == 401
        voice = smoke.guest.web.post(root + url + "/asr", files=file, headers=auth, **send)
        assert voice.status_code == 200 and "人工智能" in voice.json()["text"]
        smoke.key_ids = {token: key["id"]}
        question = dict(agentId=agent, userId=user, sessionId=secrets.token_hex(12),
                        requestId=secrets.token_hex(12), message=voice.json()["text"])
        answer = smoke.chat(smoke.guest, question, token)["response"]
        assert answer.strip()
        out = smoke.guest.web.post(root + url + "/tts", json=dict(text=answer[:160]), headers=auth, **send)
        assert out.status_code == 200 and out.content[:4] == b"RIFF"
        back = smoke.tenant.web.post(root + "/voice/asr", data=dict(configId=self.media["ASR"]),
                                    files={"file": ("response.wav", out.content, "audio/wav")}, **send)
        assert back.status_code == 200 and len(back.json()["text"].strip()) > 2
        smoke.guest.call("DELETE", f"/open/v1/agents/{agent}/user-token", token=token)
        smoke.guest.call("POST", url + "/tts", dict(text=plain), token=token, expect=(401,))
        print("PASS LIVE 语音闭环 管理端 TTS → 开放 ASR → DeepSeek 对话 → 开放 TTS → 管理端 ASR，注销后拒绝", flush=True)

    def compatibility(self, smoke, checkpoints):
        """同一百炼兼容会话，先验证 JSON，再逐条解析真实 Spring AI SSE 响应。"""
        agent = self.call("POST", "/catalog/agents", {"name": "兼容验收", "provider": "BAILIAN", "model": "qwen-plus"})["id"]
        graph.verify_compatible_session(smoke, checkpoints, agent, "qwen-plus")
        print("PASS LIVE 百炼 + Spring AI 普通 JSON 与增量 SSE 多轮，跨凭据会话和模型覆盖均拒绝", flush=True)

    def propose(self, smoke, checkpoints):
        """真实模型只获得内置时间函数，远端写操作不在测试允许的范围内。"""
        call = self.call
        agent = call("POST", "/catalog/agents", {"name": "时间查询验收", "provider": "DEEPSEEK", "model": "deepseek-flash"})
        self.agent = agent["id"]
        server = call("POST", "/tool-servers", {"name": "回归时钟", "protocol": "LOCAL"})
        path = f"/tool-servers/{server['id']}/selection"
        reviewed = call("PUT", path, {"revision": server["revision"], "names": ["current_time"]})
        call("POST", f"/agents/{self.agent}/tool-bindings", {"serverId": server["id"], "revision": reviewed["revision"],
             "name": "current_time", "toolId": "current_time"})
        question = {"agentId": self.agent, "userId": "audit-synthetic", "requestId": secrets.token_hex(12),
                    "sessionId": secrets.token_hex(12), "message": "请调用已挂载的 current_time 工具，查询 Asia/Tokyo 当前时间。请按工具结果回答，不能凭记忆估算。"}
        owner = smoke.owner
        tag = "\n".join(str(p) for p in (owner['subjectTenantId'], "admin-" + str(owner["userId"]), self.agent,
                                        question["userId"], question["sessionId"]))
        checkpoints.register(f"agent-{self.agent}-" + hashlib.sha256(tag.encode()).hexdigest())
        result = call("POST", "/graph/chat", question)
        if result.get("turnId"):
            checkpoints.register(result["threadId"], result["turnId"])
        if result.get("status") != "NEEDS_CONFIRMATION":
            self.failures.append("未产生时间工具待办")
            print("FAILED LIVE 未产生时间工具待办", result.get("status"), flush=True)
            return
        action = result["confirmation"]
        assert action["toolId"] == "current_time"
        self.decision = {key: question[key] for key in ("agentId", "userId", "sessionId")}
        self.decision.update(checkpointId=action["checkpointId"], token=action["token"], approved=True)
        self.question = question
        print("PASS LIVE DeepSeek + Spring AI + LangGraph4j 提出工具调用并暂停", flush=True)

    def after_restart(self, smoke, checkpoints):
        if self.decision:
            result = self.call("POST", "/graph/confirm", self.decision)
            if result.get("turnId"):
                checkpoints.register(result["threadId"], result["turnId"])
            assert result["status"] == "COMPLETED" and result["response"] and result["modelEngine"] == "SPRING_AI"
            self.call("POST", "/graph/confirm", self.decision, expect=(409,))
            assert self.call("POST", "/graph/chat", self.question)["response"] == result["response"]
            print("PASS LIVE 重启后确认、读取时间、真实模型生成与请求回放", flush=True)
        assert self.master.stat().st_mtime_ns == self.stamp
        if self.failures:
            raise AssertionError("未通过的真实调用 " + ", ".join(self.failures))


if __name__ == "__main__":
    graph.main(Live())
