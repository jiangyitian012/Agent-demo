package com.aic4j.model;

/** 统一不同模型服务的聊天接口。 */
public interface ModelAdapter {
    String code();

    boolean configured();

    String chat(String model, String system, String message);

    default String chatWithKey(
            String model, String system, String message, String apiKey, int maxTokens) {
        return chat(model, system, message);
    }
}
