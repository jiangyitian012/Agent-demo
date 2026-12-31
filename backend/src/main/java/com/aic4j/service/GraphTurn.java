package com.aic4j.service;

import java.util.Map;

/**
 * 服务层可信调用参数。控制器先解析凭证，再填入主体、接入凭据和实体范围。
 * 严禁直接用请求 JSON 反序列化本对象，否则调用方可以自行切换主体或开启评测。
 *
 * @param agentId 授权智能体
 * @param userKey 会话主体，开放调用使用内部映射后的标识
 * @param sessionId 外部会话编号
 * @param message 新一轮的原话，确认请求使用检查点保存的原话
 * @param memoryEntities 逐字段绑定的实体
 * @param displayUserId 提示词中可展示的用户标识
 * @param libraries 百炼兼容入口的逐库实体
 * @param variables 受限提示词变量
 * @param modelId 兼容入口选择的模型
 * @param compatible 是否使用兼容入口的独立检查点
 * @param keyId 已认证的接入凭据，控制台为零
 * @param skillCode 用户明确选择的技能
 * @param version 固定技能版本
 * @param input 技能参数
 * @param requestId 可选请求幂等标识，作用域限制于当前会话
 * @param decision 为 null 表示新问题，非空表示查看或处理待确认动作
 * @param evaluation 技能评测使用模拟动作且跳过长期记忆入队
 */
public record GraphTurn(long agentId, String userKey, String sessionId, String message, Map<String, String> memoryEntities,
        String displayUserId, Map<String, String> libraries, Map<String, String> variables, String modelId,
        boolean compatible, long keyId, String skillCode, String version, Map<String, Object> input,
        String requestId, Decision decision, boolean evaluation) {

    /**
     * 新建管理端一轮对话。调试和正常请求使用相同的主体、变量及模型缺省值。
     *
     * @param agentId 当前工作区智能体
     * @param userKey 已校验的会话主体，同时用于模板展示
     * @param sessionId 会话编号，单步调试由调试图单独分配线程
     * @param message 本轮原话
     * @param entities 自定义记忆字段
     * @param skillCode 显式指定的技能，可为空
     * @param skillInput 技能输入，可为空
     * @param requestId 幂等编号，可为空
     * @return 无接入凭据、无工具审批、非评测的管理端请求
     */
    public static GraphTurn console(long agentId, String userKey, String sessionId, String message,
            Map<String, String> entities, String skillCode, Map<String, Object> skillInput, String requestId) {
        return new GraphTurn(agentId, userKey, sessionId, message, entities, userKey, Map.of(), Map.of(),
                null, false, 0L, skillCode, null, skillInput, requestId, null, false);
    }

    /**
     * @param checkpointId 原待办版本，拒绝旧页面覆盖新状态
     * @param token 当前操作的一次性凭据
     * @param approved true=批准，false=取消，null=只查看待办
     */
    public record Decision(String checkpointId, String token, Boolean approved) {}
}
