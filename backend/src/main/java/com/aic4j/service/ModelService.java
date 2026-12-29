package com.aic4j.service;

import java.util.List;
import java.util.Map;

/** 模型调用服务。 */
public interface ModelService {
    /**
     * 处理一次对话请求并返回对话结果。
     * @param provider 模型服务商。
     * @param model 服务商模型名称或标识。
     * @param system system文本值。
     * @param message 当前用户输入。
     * @return 返回处理后的模型调用服务接口操作文本或标识。
     */
    String chat(String provider, String model, String system, String message);

    /** 以原生 user / assistant 角色发送多轮上下文。
     * @param provider 模型服务商。
     * @param model 服务商模型名称或标识。
     * @param system system文本值。
     * @param messages 对话消息列表。
     * @return 返回处理后的消息文本或标识。
     */
    String chatMessages(String provider, String model, String system, List<Map<String, String>> messages);

    /** 将真实模型返回的增量交给当前调用上下文。
     * @param provider 模型服务商。
     * @param model 服务商模型名称或标识。
     * @param system system文本值。
     * @param messages 对话消息列表。
     * @return 返回处理后的流消息文本或标识。
     */
    String streamMessages(String provider, String model, String system, List<Map<String, String>> messages);

    /**
     * 处理工具步骤相关数据，并返回处理结果。
     * @param provider 模型服务商。
     * @param model 服务商模型名称或标识。
     * @param messages 对话消息列表。
     * @param tools 提供给模型或执行器的工具定义列表。
     * @return 返回本次操作生成的结果字段映射。
     */
    Map<String, Object> toolStep(String provider, String model, List<Map<String, Object>> messages,
            List<Map<String, Object>> tools);

    /** 为资源路由生成计划，与普通外部工具执行分开配置。
     * @param provider 模型服务商。
     * @param model 服务商模型名称或标识。
     * @param messages 对话消息列表。
     * @param tools 提供给模型或执行器的工具定义列表。
     * @return 返回本次操作生成的结果字段映射。
     */
    default Map<String, Object> toolPlan(String provider, String model, List<Map<String, Object>> messages,
            List<Map<String, Object>> tools) {
        return toolStep(provider, model, messages, tools);
    }

    /**
     * 运行当前对象的验证逻辑并返回结果。
     * @param provider 模型服务商。
     * @param model 服务商模型名称或标识。
     * @param apiKey 接口键文本值。
     * @return 返回处理后的测试文本或标识。
     */
    String test(String provider, String model, String apiKey);

    /**
     * 查询厂商列表。
     * @return 返回符合当前查询条件的记录列表。
     */
    List<Map<String, Object>> providers();
}
