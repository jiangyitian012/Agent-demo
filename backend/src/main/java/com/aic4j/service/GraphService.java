package com.aic4j.service;

import java.util.List;
import java.util.Map;

/**
 * 图对话服务接口：执行普通会话、第三方会话和断点调试，并提供检查点历史访问。
 * 同一会话的短期状态由图检查点恢复；长期记忆通过智能体挂载和实体标识独立读取。
 */
public interface GraphService {
    /**
     * 统一处理新问题、待确认动作查询和断点恢复。
     * @param turn 控制器鉴权后构造的可信参数
     * @return 本轮最终结果或需要确认的单个具体动作
     */
    Map<String, Object> run(GraphTurn turn);

    /**
     * 执行一轮普通图对话，使用默认实体字段并按会话恢复短期状态。
     * @param agentId 智能体标识。
     * @param userKey 当前用户或记忆实体的标识。
     * @param sessionId 对话会话标识。
     * @param message 当前用户输入。
     * @return 回答、各节点执行结果、检索状态和记忆写入任务状态
     */
    Map<String, Object> chat(long agentId, String userKey, String sessionId, String message);

    /**
     * 执行一轮普通图对话，并提供记忆库挂载所需的实体字段。
     * @param agentId 智能体标识。
     * @param userKey 当前用户或记忆实体的标识。
     * @param sessionId 对话会话标识。
     * @param message 当前用户输入。
     * @param memoryEntities 记忆实体字段映射。
     * @return 回答、各节点执行结果、检索状态和记忆写入任务状态
     */
    Map<String, Object> chat(
            long agentId,
            String userKey,
            String sessionId,
            String message,
            Map<String, String> memoryEntities);

    /**
     * 使用第三方映射后的内部实体执行图对话，同时保留展示标识供提示词使用。
     * 旧确认字段仅为兼容保留，实际审批通过携带检查点和一次性凭据的 Decision 完成。
     * @param agentId 智能体标识。
     * @param internalUserId 已按第三方接入范围隔离的内部实体标识。
     * @param sessionId 对话会话标识。
     * @param message 当前用户输入。
     * @param memoryEntities 记忆实体字段映射。
     * @param displayUserId 可用于提示词展示的用户标识。
     * @param accessKeyId 第三方接入密钥标识。
     * @param skillCode 可选的显式技能编码。
     * @param skillVersion 可选的技能版本号，指定时需同时提供技能编码。
     * @param skillInput 技能输入参数。
     * @param confirmTools 兼容旧客户端的意图标记，不能代替断点审批。
     * @return 回答、节点结果和实际使用的知识、记忆及任务状态。
     */
    Map<String, Object> chatExternal(long agentId, String internalUserId, String sessionId,
            String message, Map<String, String> memoryEntities, String displayUserId,
            long accessKeyId, String skillCode, String skillVersion, Map<String, Object> skillInput, boolean confirmTools);
    /**
     * 第三方图对话入口，旧工具列表不授予执行权限。
     * @param agentId 智能体标识。
     * @param internalUserId 已按第三方接入范围隔离的内部实体标识。
     * @param sessionId 对话会话标识。
     * @param message 当前用户输入。
     * @param memoryEntities 记忆实体字段映射。
     * @param displayUserId 可用于提示词展示的用户标识。
     * @param accessKeyId 第三方接入密钥标识。
     * @param skillCode 可选的显式技能编码。
     * @param skillVersion 可选的技能版本号，指定时需同时提供技能编码。
     * @param skillInput 技能输入参数。
     * @param confirmTools 兼容旧客户端的意图标记，不能代替断点审批。
     * @param confirmedToolIds 旧客户端传入的工具列表，不作为授权依据。
     * @return 回答、节点结果和实际使用的知识、记忆及任务状态。
     */
    Map<String, Object> chatExternal(long agentId, String internalUserId, String sessionId,
            String message, Map<String, String> memoryEntities, String displayUserId,
            long accessKeyId, String skillCode, String skillVersion, Map<String, Object> skillInput, boolean confirmTools,
            List<String> confirmedToolIds);

    /**
     * 在管理端执行一轮可显式指定技能的图对话。
     * @param agentId 智能体标识。
     * @param userKey 当前用户或记忆实体的标识。
     * @param sessionId 对话会话标识。
     * @param message 当前用户输入。
     * @param memoryEntities 记忆实体字段映射。
     * @param skillCode 技能编码文本值。
     * @param skillInput 技能输入字段映射。
     * @param confirmTools 兼容旧客户端的意图标记，不能代替断点审批。
     * @return 返回本次操作生成的结果字段映射。
     */
    Map<String, Object> chatWithSkill(long agentId, String userKey, String sessionId, String message,
            Map<String, String> memoryEntities, String skillCode, Map<String, Object> skillInput, boolean confirmTools);
    /** 管理端技能对话入口，旧确认字段不能跳过断点审批。
     * @param agentId 智能体标识。
     * @param userKey 当前用户或记忆实体的标识。
     * @param sessionId 对话会话标识。
     * @param message 当前用户输入。
     * @param memoryEntities 记忆实体字段映射。
     * @param skillCode 技能编码文本值。
     * @param skillInput 技能输入字段映射。
     * @param confirmTools 兼容旧客户端的意图标记，不能代替断点审批。
     * @param confirmedToolIds 旧客户端传入的工具列表，不作为授权依据。
     * @return 返回本次操作生成的结果字段映射。
     */
    Map<String, Object> chatWithSkill(long agentId, String userKey, String sessionId, String message,
            Map<String, String> memoryEntities, String skillCode, Map<String, Object> skillInput, boolean confirmTools,
            List<String> confirmedToolIds);

    /** 可信兼容接口使用按记忆库隔离的实体绑定和本次调用变量。
     * @param agentId 智能体标识。
     * @param sessionUserId 会话用户标识文本值。
     * @param sessionId 对话会话标识。
     * @param message 当前用户输入。
     * @param libraryEntities 库实体字段映射。
     * @param promptVariables 提示词Variables字段映射。
     * @param modelId 模型配置标识。
     * @param displayUserId display用户标识文本值。
     * @param accessKeyId 第三方接入密钥标识。
     * @return 返回本次操作生成的结果字段映射。
     */
    Map<String, Object> chatCompatible(long agentId, String sessionUserId, String sessionId,
            String message, Map<String, String> libraryEntities, Map<String, String> promptVariables,
            String modelId, String displayUserId, long accessKeyId);
    /**
     * 使用独立检查点执行兼容接口图对话。
     * @param agentId 智能体标识。
     * @param sessionUserId 会话用户标识文本值。
     * @param sessionId 对话会话标识。
     * @param message 当前用户输入。
     * @param libraryEntities 库实体字段映射。
     * @param promptVariables 提示词Variables字段映射。
     * @param modelId 模型配置标识。
     * @param displayUserId display用户标识文本值。
     * @param accessKeyId 第三方接入密钥标识。
     * @param confirmTools 兼容旧客户端的意图标记，不能代替断点审批。
     * @param confirmedToolIds 旧客户端传入的工具列表，不作为授权依据。
     * @return 返回本次操作生成的结果字段映射。
     */
    Map<String, Object> chatCompatible(long agentId, String sessionUserId, String sessionId,
            String message, Map<String, String> libraryEntities, Map<String, String> promptVariables,
            String modelId, String displayUserId, long accessKeyId, boolean confirmTools, List<String> confirmedToolIds);

    /**
     * 创建断点调试运行，在执行第一个图节点前暂停。
     *
     * @param agentId 当前智能体标识
     * @param userId 当前用户或记忆实体标识
     * @param message 本轮用户输入
     * @param memoryEntities 各挂载使用的实体字段映射
     * @return 调试运行标识、当前状态和检查点信息
     */
    Map<String, Object> startDebug(
            long agentId, String userId, String message, Map<String, String> memoryEntities);

    /**
     * 查看已有图调试运行的当前节点、检查点与执行轨迹。
     *
     * @param runId 调试运行标识
     * @return 当前调试状态及已产生的轨迹
     */
    Map<String, Object> debugState(String runId);

    /**
     * 从指定检查点继续执行调试图，直到下一个节点边界或结束。
     *
     * @param runId 调试运行标识
     * @param checkpointId 要继续执行的检查点标识
     * @return 更新后的调试状态、节点结果和检查点信息
     */
    Map<String, Object> debugStep(String runId, String checkpointId);

    /**
     * 停止指定调试运行，并清理其检查点。
     *
     * @param runId 调试运行标识
     */
    void stopDebug(String runId);

    /**
     * 读取当前用户在指定智能体和会话中的检查点历史。
     *
     * @param agentId 智能体标识
     * @param userKey 当前用户或记忆实体标识
     * @param sessionId 对话会话标识
     * @return 按会话保存的历史消息列表
     */
    List<Map<String, Object>> history(long agentId, String userKey, String sessionId);

    /**
     * 清理当前用户指定会话的图检查点历史。
     *
     * @param agentId 智能体标识
     * @param userKey 当前用户或记忆实体标识
     * @param sessionId 对话会话标识
     */
    void clearHistory(long agentId, String userKey, String sessionId);
}
