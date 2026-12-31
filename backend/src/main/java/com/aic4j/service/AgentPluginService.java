package com.aic4j.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;

/**
 * 管理智能体工具挂载并校验兼容接口的固定参数。
 * <p>
 * 新对话必须通过 {@link ToolExecutionService} 生成并确认具体动作。
 * 旧 run 重载仅保留内部兼容性，不应将布尔授权作为线上用户的确认凭据。
 */
public interface AgentPluginService {
    /**
     * 校验智能体存在后，查询其全部工具配置；接口视图不返回凭据。
     *
     * @param agentId 当前租户内的智能体标识
     * @return 智能体工具配置列表
     */
    List<Map<String, Object>> list(long agentId);

    /** 图规划前按已认证的接入凭据或控制台身份裁剪工具，排除不可用的挂载。 */
    List<Map<String, Object>> forAccess(long agentId, long keyId);
    /**
     * 创建或更新智能体工具，校验标识、协议、服务地址及输入 Schema；凭据加密保存。
     *
     * @param agentId 当前租户内的智能体标识
     * @param id 工具挂载配置标识；创建时为 null
     * @param body 工具配置 JSON
     * @return 不包含凭据的工具配置视图
     */
    Map<String, Object> save(long agentId, Long id, JsonNode body);
    /**
     * 校验工具属于指定智能体后删除挂载配置。
     *
     * @param agentId 当前租户内的智能体标识
     * @param id 待检查的工具配置标识
     */
    void delete(long agentId, long id);
    /**
     * 校验调用方提供的工具参数属于已启用的智能体工具，跳过内置知识和记忆工具参数。
     *
     * @param keyId 由接入凭据或用户令牌认证得到的凭据编号
     * @param agentId 当前租户内的智能体标识
     * @param parameters 调用方提供的工具参数 JSON 对象
     * @return 工具标识到参数对象副本的映射
     */
    Map<String, JsonNode> validateParameters(long agentId, long keyId, JsonNode parameters);
    /**
     * 委托统一工具执行流程；未提供的技能、确认或规划参数采用该重载的默认值。
     *
     * @param agentId 当前租户内的智能体标识
     * @param provider 对话模型服务商
     * @param model 对话模型名称
     * @param system 模型系统提示词
     * @param input 本轮用户输入
     * @param parameters 工具标识到调用方提供的参数对象映射
     * @return 各已执行工具、技能资源或脚本的结果文本；没有输出时为空字符串
     */
    @Deprecated
    String run(long agentId, String provider, String model, String system, String input,
            Map<String, JsonNode> parameters);
    /**
     * 委托统一工具执行流程；未提供的技能、确认或规划参数采用该重载的默认值。
     *
     * @param agentId 当前租户内的智能体标识
     * @param provider 对话模型服务商
     * @param model 对话模型名称
     * @param system 模型系统提示词
     * @param input 本轮用户输入
     * @param parameters 工具标识到调用方提供的参数对象映射
     * @param skillRunId 关联的技能运行标识；0 表示无技能运行
     * @param toolsConfirmed 调用方是否确认外部工具执行
     * @return 各已执行工具、技能资源或脚本的结果文本；没有输出时为空字符串
     */
    @Deprecated
    String run(long agentId, String provider, String model, String system, String input,
            Map<String, JsonNode> parameters, long skillRunId, boolean toolsConfirmed);
    /**
     * 委托统一工具执行流程；未提供的技能、确认或规划参数采用该重载的默认值。
     *
     * @param agentId 当前租户内的智能体标识
     * @param provider 对话模型服务商
     * @param model 对话模型名称
     * @param system 模型系统提示词
     * @param input 本轮用户输入
     * @param parameters 工具标识到调用方提供的参数对象映射
     * @param skillRunId 关联的技能运行标识；0 表示无技能运行
     * @param toolsConfirmed 调用方是否确认外部工具执行
     * @param plannedToolIds 本轮规划允许的工具标识；null 在此重载中按空列表处理
     * @return 各已执行工具、技能资源或脚本的结果文本；没有输出时为空字符串
     */
    @Deprecated
    String run(long agentId, String provider, String model, String system, String input,
            Map<String, JsonNode> parameters, long skillRunId, boolean toolsConfirmed, List<String> plannedToolIds);
}
