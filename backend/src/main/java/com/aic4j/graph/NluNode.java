package com.aic4j.graph;

import com.aic4j.service.ModelService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bsc.langgraph4j.action.NodeAction;
import org.bsc.langgraph4j.state.AgentState;
import org.springframework.stereotype.Component;

/** NLU 节点负责提取当前输入的意图和摘要。 */
@Component
public class NluNode implements NodeAction<AgentState> {
    private static final Pattern ENTITY =
            Pattern.compile(
                    "([\\p{IsHan}A-Za-z][\\p{IsHan}A-Za-z0-9_]{0,31})[=：:]([^\\s,，;；]{1,100})");
    private final ModelService models;
    private final ObjectMapper json;

    public NluNode(ModelService models, ObjectMapper json) {
        this.models = models;
        this.json = json;
    }

    /** 从共享 State 读取当前输入，通过本地规则或模型分析意图，并返回本节点新增的 NLU 字段。 */
    public Map<String, Object> apply(AgentState state) throws Exception {
        String message = state.<String>value("message").orElse("");
        String provider = state.<String>value("provider").orElse("DEMO");
        boolean debug = Boolean.TRUE.equals(state.data().get("debugMode"));
        Map<String, Object> detail = new LinkedHashMap<String, Object>();
        Map<String, Object> understanding = new LinkedHashMap<String, Object>();
        if ("DEMO".equals(provider)) {
            understanding.put(
                    "intent",
                    message.contains("?") || message.contains("？") ? "QUESTION" : "GENERAL");
            understanding.put("summary", message);
            understanding.put("entities", localEntities(message));
            understanding.put("sentiment", "NEUTRAL");
            understanding.put("method", "本地规则");
            if (debug) {
                detail.put("mode", "LOCAL_RULES");
                detail.put("entityPattern", ENTITY.pattern());
            }
        } else {
            String instruction =
                    "分析用户意图，只输出 JSON 对象。字段包括 intent、summary、sentiment 和 entities。"
                            + "entities 是字符串键值对对象，只保留用户明确提供的信息。不要回答用户。";
            String result =
                    models.chat(
                            provider,
                            state.<String>value("model").orElse(""),
                            instruction,
                            message);
            if (debug) {
                detail.put("mode", "MODEL");
                detail.put("systemPrompt", instruction);
                detail.put("modelInput", message);
                detail.put("rawResponse", result);
            }
            String normalized = result.trim();
            int begin = normalized.indexOf('{');
            int end = normalized.lastIndexOf('}');
            if (begin >= 0 && end >= begin) normalized = normalized.substring(begin, end + 1);
            try {
                JsonNode parsed = json.readTree(normalized);
                understanding.put("intent", parsed.path("intent").asText("GENERAL"));
                understanding.put("summary", parsed.path("summary").asText(message));
                understanding.put("entities", readEntities(parsed.path("entities")));
                understanding.put("sentiment", parsed.path("sentiment").asText("NEUTRAL"));
                understanding.put("method", "模型");
            } catch (Exception error) {
                understanding.put("intent", "GENERAL");
                understanding.put("summary", message);
                understanding.put("entities", localEntities(message));
                understanding.put("sentiment", "UNKNOWN");
                understanding.put("method", "模型输出解析失败，使用原文");
            }
        }
        Map<String, Object> updates = new LinkedHashMap<String, Object>();
        updates.put("nlu", understanding);
        if (debug) updates.put("nluDetail", detail);
        return updates;
    }

    /** 演示模式识别明确的键值对，例如“语言=中文”。 */
    private Map<String, String> localEntities(String message) {
        Map<String, String> entities = new LinkedHashMap<String, String>();
        Matcher matcher = ENTITY.matcher(message);
        while (matcher.find() && entities.size() < 20)
            entities.put(matcher.group(1), matcher.group(2));
        return entities;
    }

    private Map<String, String> readEntities(JsonNode node) {
        Map<String, String> entities = new LinkedHashMap<String, String>();
        if (!node.isObject()) return entities;
        Iterator<Map.Entry<String, JsonNode>> fields = node.fields();
        while (fields.hasNext() && entities.size() < 20) {
            Map.Entry<String, JsonNode> field = fields.next();
            if (field.getKey().length() <= 32
                    && field.getValue().isTextual()
                    && field.getValue().asText().length() <= 100) {
                entities.put(field.getKey(), field.getValue().asText());
            }
        }
        return entities;
    }
}
