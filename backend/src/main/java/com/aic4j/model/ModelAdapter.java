package com.aic4j.model;

import java.util.List;
import java.util.Map;

/**
 * 对话模型适配器接口：统一服务商编码、配置状态、普通聊天、多轮消息、流式输出和工具调用。
 * 默认方法为不支持特定能力的适配器提供回退或明确报错；具体服务商可覆盖这些方法。
 */
public interface ModelAdapter {
    /**
     * 返回适配器负责的模型服务商编码。
     *
     * @return 服务商编码，例如 DEEPSEEK 或 BAILIAN
     */
    String code();

    /**
     * 检查适配器的默认连接配置是否可用。
     *
     * @return 默认连接配置满足该实现的要求时为 true
     */
    boolean configured();

    /**
     * 使用默认连接配置发送一次文本对话请求。
     *
     * @param model 服务商模型标识
     * @param system 系统提示词
     * @param message 当前用户消息
     * @return 模型生成的文本回答
     */
    String chat(String model, String system, String message);

    /**
     * 使用指定密钥和最大输出长度发送文本对话请求。
     * 默认实现回退到 chat；服务商适配器可覆盖该方法以使用传入配置。
     *
     * @param model 服务商模型标识
     * @param system 系统提示词
     * @param message 当前用户消息
     * @param apiKey 本次模型调用使用的接口密钥
     * @param maxTokens 期望的最大输出 token 数
     * @return 模型生成的文本回答
     */
    default String chatWithKey(
            String model, String system, String message, String apiKey, int maxTokens) {
        return chat(model, system, message);
    }

    /**
     * 发送包含角色和内容的多轮消息。
     * 默认实现把每条消息拼成“角色：内容”文本，再调用 chatWithKey。
     *
     * @param model 服务商模型标识
     * @param system 系统提示词
     * @param messages 按时间排列、包含 role 与 content 的消息列表
     * @param apiKey 本次模型调用使用的接口密钥
     * @param maxTokens 期望的最大输出 token 数
     * @return 模型生成的文本回答
     */
    default String chatMessagesWithKey(
            String model, String system, List<Map<String, String>> messages, String apiKey, int maxTokens) {
        StringBuilder text = new StringBuilder();
        for (Map<String, String> message : messages)
            text.append(message.get("role")).append("：").append(message.get("content")).append('\n');
        return chatWithKey(model, system, text.toString(), apiKey, maxTokens);
    }

    /**
     * 以流式方式发送多轮消息；默认实现明确报错，由支持真实流的适配器覆盖。
     *
     * @param model 服务商模型标识
     * @param system 系统提示词
     * @param messages 按时间排列的角色消息列表
     * @param apiKey 本次模型调用使用的接口密钥
     * @param maxTokens 期望的最大输出 token 数
     * @return 流结束后的完整文本回答
     * @throws IllegalStateException 当前适配器未实现流式输出时抛出
     */
    default String streamMessagesWithKey(
            String model, String system, List<Map<String, String>> messages, String apiKey, int maxTokens) {
        throw new IllegalStateException("该模型适配器尚不支持流式输出");
    }

    /**
     * 使用模型原生工具调用协议执行一步请求；默认实现不支持该能力。
     *
     * @param model 服务商模型标识
     * @param messages 包含对话和工具结果的消息列表
     * @param tools 提供给模型的函数工具定义列表
     * @param apiKey 本次模型调用使用的接口密钥
     * @param maxTokens 期望的最大输出 token 数
     * @return 模型返回的消息与工具调用字段
     * @throws IllegalStateException 当前适配器未实现工具调用时抛出
     */
    default Map<String, Object> toolStepWithKey(String model, List<Map<String, Object>> messages,
            List<Map<String, Object>> tools, String apiKey, int maxTokens) {
        throw new IllegalStateException("该模型适配器尚不支持工具调用");
    }

    /**
     * 为资源路由规划执行原生工具调用；默认复用普通工具调用实现。
     * 厂商适配器可以覆盖该方法，为规划请求设置不同的生成参数。
     *
     * @param model 服务商模型标识
     * @param messages 规划请求的角色消息列表
     * @param tools 规划器允许模型选择的工具定义
     * @param apiKey 本次模型调用使用的接口密钥
     * @param maxTokens 期望的最大输出 token 数
     * @return 模型提交的规划消息与工具调用字段
     */
    default Map<String, Object> toolPlanWithKey(String model, List<Map<String, Object>> messages,
            List<Map<String, Object>> tools, String apiKey, int maxTokens) {
        return toolStepWithKey(model, messages, tools, apiKey, maxTokens);
    }
}
