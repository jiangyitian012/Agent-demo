package com.aic4j.model;

import java.util.List;
import java.util.Map;

/** 统一不同模型服务的聊天接口。 */
public interface ModelAdapter {
    String code();

    boolean configured();

    String chat(String model, String system, String message);

    default String chatWithKey(
            String model, String system, String message, String apiKey, int maxTokens) {
        return chat(model, system, message);
    }

    /** 未实现原生多轮的适配器可使用文本回退。 */
    default String chatMessagesWithKey(
            String model, String system, List<Map<String, String>> messages, String apiKey, int maxTokens) {
        StringBuilder text = new StringBuilder();
        for (Map<String, String> message : messages)
            text.append(message.get("role")).append("：").append(message.get("content")).append('\n');
        return chatWithKey(model, system, text.toString(), apiKey, maxTokens);
    }

    /** 未实现真实模型流的适配器不得声称支持流式输出。 */
    default String streamMessagesWithKey(
            String model, String system, List<Map<String, String>> messages, String apiKey, int maxTokens) {
        throw new IllegalStateException("该模型适配器尚不支持流式输出");
    }

    /** 使用模型原生工具调用协议，不以文本猜测工具参数。 */
    default Map<String, Object> toolStepWithKey(String model, List<Map<String, Object>> messages,
            List<Map<String, Object>> tools, String apiKey, int maxTokens) {
        throw new IllegalStateException("该模型适配器尚不支持工具调用");
    }
}
