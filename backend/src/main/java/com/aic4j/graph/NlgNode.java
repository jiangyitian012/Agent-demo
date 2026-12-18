package com.aic4j.graph;

import com.aic4j.service.ModelService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.bsc.langgraph4j.action.NodeAction;
import org.bsc.langgraph4j.state.AgentState;
import org.springframework.stereotype.Component;

/** NLG 节点根据提示词、历史、知识和记忆生成回复。 */
@Component
public class NlgNode implements NodeAction<AgentState> {
    private final ModelService models;
    private final ObjectMapper json;

    public NlgNode(ModelService models, ObjectMapper json) {
        this.models = models;
        this.json = json;
    }

    /** 将系统提示词、历史、槽位、知识证据与用户记忆组装为模型输入并生成回复。 */
    public Map<String, Object> apply(AgentState state) throws Exception {
        String system = state.<String>value("systemPrompt").orElse("你是一个严谨的 AI 助手。");
        String context =
                "对话历史："
                        + json.writeValueAsString(state.data().get("history"))
                        + "\n对话槽位："
                        + json.writeValueAsString(state.data().get("slots"))
                        + "\n检索证据："
                        + json.writeValueAsString(state.data().get("evidence"))
                        + "\n用户记忆："
                        + json.writeValueAsString(state.data().get("memories"))
                        + "\n事件以标注的结构化日期和状态为准；尚未关联的变更只是待核实证据，不代表已经生效。"
                        + "\n请回答最后一条用户消息。知识不足时请说明，不要编造。";
        String provider = state.<String>value("provider").orElse("DEMO");
        String modelInput = context;
        if ("DEMO".equals(provider)) {
            modelInput =
                    "用户消息："
                            + state.<String>value("message").orElse("")
                            + "\n可用知识与记忆："
                            + json.writeValueAsString(state.data().get("evidence"))
                            + " / "
                            + json.writeValueAsString(state.data().get("memories"));
        }
        String model = state.<String>value("model").orElse("");
        String text = models.chat(provider, model, system, modelInput);
        List<Object> history = new ArrayList<Object>();
        Object saved = state.data().get("history");
        if (saved instanceof List<?>) history.addAll((List<?>) saved);
        history.add(Map.of("role", "assistant", "content", text));
        Map<String, Object> updates = new LinkedHashMap<String, Object>();
        updates.put("response", text);
        updates.put("history", history);
        updates.put("nlg", Map.of("provider", provider, "model", model, "response", text));
        if (Boolean.TRUE.equals(state.data().get("debugMode"))) {
            updates.put(
                    "nlgDetail",
                    Map.of("systemPrompt", system, "modelInput", modelInput, "rawResponse", text));
        }
        return updates;
    }
}
