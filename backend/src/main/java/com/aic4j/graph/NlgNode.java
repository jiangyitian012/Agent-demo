package com.aic4j.graph;

import com.aic4j.model.ModelCallContext;
import com.aic4j.service.SkillRuntimeService;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.aic4j.service.ModelService;
import com.aic4j.service.AgentPluginService;
import com.aic4j.service.AttachmentService;
import org.springframework.beans.factory.annotation.Autowired;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bsc.langgraph4j.action.NodeAction;
import org.bsc.langgraph4j.state.AgentState;
import org.springframework.stereotype.Component;

/**
 * 自然语言生成。生产图只读取 build 阶段准备的消息，生成一次草稿。
 * 需要校对或结构校验时暂存草稿，避免用户看到未经校验的中间输出。
 */
@Component
public class NlgNode implements NodeAction<AgentState> {
    private final ModelService models;
    private final ContextBuilderNode builder;
    private final VerifierNode verifier;
    private final CommitNode commit;

    /**
     * @param models 已配置的模型适配服务
     * @param builder 独立上下文构建节点
     * @param verifier 事实校对节点
     * @param commit 对话提交节点
     */
    @Autowired
    public NlgNode(ModelService models, ContextBuilderNode builder, VerifierNode verifier, CommitNode commit) {
        this.models = models;
        this.builder = builder;
        this.verifier = verifier;
        this.commit = commit;
    }

    /** 兼容独立调用旧版生成节点的代码，不授予任何工具执行权。 */
    public NlgNode(ModelService models, ObjectMapper json, AgentPluginService plugins, AttachmentService attachments) {
        this(models, json, plugins, attachments, null);
    }

    /** 旧调用复用同一套上下文、校对及输出校验，避免两套生成策略产生差异。 */
    public NlgNode(ModelService models, ObjectMapper json, AgentPluginService plugins, AttachmentService attachments,
            SkillRuntimeService skills) {
        this(models, new ContextBuilderNode(json, attachments, skills), new VerifierNode(models, json), new CommitNode(skills));
    }

    /**
     * @param state 当前图状态，包含已经裁剪完成的消息及是否校对的决定
     * @return v2 图仅输出草稿，独立调用时返回完成校验的整轮结果
     * @throws Exception 模型请求或独立调用中的校验失败
     */
    public Map<String, Object> apply(AgentState state) throws Exception {
        if ("v2".equals(state.data().get("graphVersion"))) return draft(state);
        Map<String, Object> fields = new LinkedHashMap<>(state.data());
        fields.putAll(builder.apply(state));
        fields.putAll(draft(new AgentState(fields)));
        if (Boolean.TRUE.equals(fields.get("reviewRequired"))) fields.putAll(verifier.apply(new AgentState(fields)));
        fields.putAll(commit.apply(new AgentState(fields)));
        return fields;
    }

    /**
     * @param state 当前问题和已经组装的模型消息
     * @return 草稿和供调试使用的实际请求信息
     * @throws Exception 生成失败且不满足空响应重试条件
     */
    @SuppressWarnings("unchecked")
    private Map<String, Object> draft(AgentState state) throws Exception {
        Map<?, ?> prepared = (Map<?, ?>) state.data().get("prepared");
        String system = String.valueOf(prepared.get("system"));
        List<Map<String, String>> messages = (List<Map<String, String>>) prepared.get("messages");
        String modelInput = messages.get(messages.size() - 1).get("content");
        boolean structuredOutput = !"{}".equals(String.valueOf(prepared.get("schema")).trim());
        boolean review = Boolean.TRUE.equals(state.data().get("reviewRequired"));
        List<?> evidence = (List<?>) state.data().get("evidence");
        String provider = state.<String>value("provider").orElse("DEMO");
        String model = state.<String>value("model").orElse("");
        String text;
        ModelCallContext.beginGeneration();
        ModelCallContext.resetFinish();
        if (!review) ModelCallContext.beginAnswer();
        // 无知识证据且不要求结构化输出时可直接流式生成；其他情况先生成或校验完整结果。
        if ("DEMO".equals(provider)) {
            if (ModelCallContext.streaming()) throw new IllegalStateException("演示模型不支持真实流式输出");
            text = models.chat(provider, model, system, modelInput);
        } else if (ModelCallContext.streaming() && !review && !structuredOutput && evidence.isEmpty()) {
            text = models.streamMessages(provider, model, system, messages);
        } else {
            try {
                text = models.chatMessages(provider, model, system, messages);
            } catch (IllegalStateException error) {
                // 对尚未输出的知识回答，仅重试一次临时模型故障；不重复插件、记忆写入和其他图节点。
                String detail = error.getMessage();
                if (evidence.isEmpty() || Thread.currentThread().isInterrupted() || ModelCallContext.emittedCount() > 0
                        || detail == null || !detail.endsWith("未返回文本")) throw error;
                Thread.sleep(600);
                ModelCallContext.resetFinish();
                text = models.chatMessages(provider, model, system, messages);
            }
        }

        if (text == null || text.isBlank()) throw new IllegalStateException("对话模型未返回正文");
        Map<String, Object> output = new LinkedHashMap<>();
        output.put("draft", text);
        Map<?, ?> costs = (Map<?, ?>) state.data().get("build");
        output.put("nlg", Map.of("provider", provider, "model", model, "reviewRequired", review,
                "estimatedInputTokens", costs.get("total"), "maxEstimatedInputTokens", costs.get("limit")));
        if (Boolean.TRUE.equals(state.data().get("debugMode")))
            output.put("nlgDetail", Map.of("systemPrompt", system, "modelInput", modelInput, "modelMessages", messages,
                    "rawResponse", text, "estimatedInputTokens", costs.get("total"), "maxEstimatedInputTokens", costs.get("limit"),
                    "validationStatus", review ? "PENDING" : "NOT_RUN"));
        return output;
    }
}
