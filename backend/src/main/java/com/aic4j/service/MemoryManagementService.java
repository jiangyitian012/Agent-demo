package com.aic4j.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 长期记忆管理接口，提供记忆库、抽取规则、实体条目、事件关联、智能体挂载及抽取任务操作。
 * 对话流程通过该接口按实体读取记忆，并为允许写入的挂载创建异步抽取任务。
 */
public interface MemoryManagementService {
    /**
     * 分页查询当前租户可见的记忆库。
     *
     * @param page 页码
     * @param pageSize 每页数量
     * @return 包含记忆库记录和分页信息的结果
     */
    Map<String, Object> libraries(int page, int pageSize);

    /**
     * 创建或更新记忆库的名称、说明等配置。
     *
     * @param id 待更新的记忆库标识；创建时为空
     * @param body 记忆库配置的 JSON 数据
     * @return 保存后的记忆库视图
     */
    Map<String, Object> saveLibrary(Long id, JsonNode body);

    /**
     * 删除指定记忆库；引用与删除条件由实现校验。
     *
     * @param id 记忆库标识
     */
    void deleteLibrary(long id);

    /**
     * 查询指定记忆库中配置的抽取规则。
     *
     * @param libraryId 记忆库标识
     * @return 规则配置视图列表
     */
    List<Map<String, Object>> rules(long libraryId);

    /**
     * 创建或更新记忆抽取规则，例如事实、画像、技能及其字段配置。
     *
     * @param libraryId 规则所属记忆库标识
     * @param ruleId 待更新的规则标识；创建时为空
     * @param body 规则类型、抽取方式及字段等配置
     * @return 保存后的规则视图
     */
    Map<String, Object> saveRule(long libraryId, Long ruleId, JsonNode body);

    /**
     * 删除指定记忆库中的抽取规则。
     *
     * @param libraryId 规则所属记忆库标识
     * @param ruleId 规则标识
     */
    void deleteRule(long libraryId, long ruleId);

    /**
     * 按请求条件分页查询记忆库中的条目。
     *
     * @param libraryId 记忆库标识
     * @param body 包含实体标识、关键词、类型及页码的 JSON 请求
     * @return 符合筛选条件的条目和分页信息
     */
    Map<String, Object> entries(long libraryId, JsonNode body);

    /**
     * 按实体标识筛选并分页统计记忆主体及其条目数。
     *
     * @param libraryId 记忆库标识
     * @param userId 可选的实体标识筛选条件
     * @param page 页码
     * @param pageSize 每页数量
     * @return 实体列表、对应记忆数量和分页信息
     */
    Map<String, Object> subjects(long libraryId, String userId, int page, int pageSize);

    /**
     * 查询指定记忆条目的历史变更记录。
     *
     * @param libraryId 条目所属记忆库标识
     * @param entryId 记忆条目标识
     * @return 该条目的历史版本或变更记录列表
     */
    List<Map<String, Object>> history(long libraryId, long entryId);

    /**
     * 为一条待关联事件变更查询可由人工选择的目标事件。
     * 目标需符合记忆库、实体、规则和变更时序等条件。
     *
     * @param libraryId 待关联变更所属记忆库标识
     * @param entryId 待关联变更的条目标识
     * @return 可接受该变更的事件视图列表
     */
    List<Map<String, Object>> eventCandidates(long libraryId, long entryId);

    /**
     * 人工确认事件变更与目标事件的关联，并由实现重新检查实体、规则和时序。
     *
     * @param libraryId 变更所属记忆库标识
     * @param entryId 待关联变更条目标识
     * @param targetEntryId 人工选中的目标事件条目标识
     */
    void resolveEvent(long libraryId, long entryId, long targetEntryId);

    /**
     * 更新指定记忆条目的内容或可编辑字段，并按实现记录变更。
     *
     * @param libraryId 条目所属记忆库标识
     * @param entryId 待更新的条目标识
     * @param body 包含修改内容的 JSON 请求
     */
    void updateEntry(long libraryId, long entryId, JsonNode body);

    /**
     * 确认一条待确认记忆，使其进入后续可使用的状态。
     *
     * @param libraryId 条目所属记忆库标识
     * @param entryId 待确认的条目标识
     */
    void confirmEntry(long libraryId, long entryId);

    /**
     * 删除或遗忘指定记忆条目，由实现同步处理相关状态和索引。
     *
     * @param libraryId 条目所属记忆库标识
     * @param entryId 待处理的条目标识
     */
    void deleteEntry(long libraryId, long entryId);

    /**
     * 遗忘指定实体在某个记忆库中的记忆。
     *
     * @param libraryId 目标记忆库标识
     * @param userKey 需要遗忘的实体标识
     * @return 受影响的记忆条目数
     */
    int forgetSubject(long libraryId, String userKey);

    /**
     * 分页查询记忆库中的记忆操作审计记录。
     *
     * @param libraryId 记忆库标识
     * @param page 页码
     * @return 审计记录及分页信息
     */
    Map<String, Object> audits(long libraryId, int page);

    /**
     * 分页查询记忆库中的异步抽取任务。
     *
     * @param libraryId 记忆库标识
     * @param page 页码
     * @return 任务状态列表及分页信息
     */
    Map<String, Object> tasks(long libraryId, int page);

    /**
     * 查询记忆库中指定抽取任务的状态和处理结果数量。
     *
     * @param libraryId 任务所属记忆库标识
     * @param taskId 抽取任务标识
     * @return 任务状态视图
     */
    Map<String, Object> task(long libraryId, long taskId);

    /**
     * 将符合重试条件的抽取任务重新提交处理。
     *
     * @param libraryId 任务所属记忆库标识
     * @param taskId 需要重试的任务标识
     */
    void retryTask(long libraryId, long taskId);

    /**
     * 查询智能体配置的记忆库挂载及其权限、规则和实体字段。
     *
     * @param agentId 智能体标识
     * @return 挂载配置视图列表
     */
    List<Map<String, Object>> mounts(long agentId);

    /**
     * 为智能体创建或更新记忆库挂载配置。
     *
     * @param agentId 智能体标识
     * @param libraryId 要挂载的记忆库标识
     * @param body 读写权限、规则范围及实体标识字段配置
     */
    void saveMount(long agentId, long libraryId, JsonNode body);

    /**
     * 移除智能体与记忆库的挂载关系，由实现处理未完成的相关任务。
     *
     * @param agentId 智能体标识
     * @param libraryId 要卸载的记忆库标识
     */
    void deleteMount(long agentId, long libraryId);

    /**
     * 为当前对话中允许写入的挂载和规则创建异步记忆抽取任务。
     * 任务保存加密的用户原话；涉及唯一实体时可使用近期原话辅助解析事件指代。
     *
     * @param agentId 当前智能体标识
     * @param userKey 默认用户或实体标识
     * @param sessionId 当前对话会话标识
     * @param message 本轮用户原话
     * @param memoryEntities 各记忆挂载使用的实体字段映射
     * @param previousUserMessages 近期用户原话
     * @return 已创建的任务标识、来源和状态列表
     */
    List<Map<String, Object>> enqueue(
            long agentId,
            String userKey,
            String sessionId,
            String message,
            Map<String, String> memoryEntities,
            List<String> previousUserMessages);

    /**
     * 将第三方明确提供的结构化记忆按指定规则直接写入。
     *
     * @param agentId 已获授权的智能体标识
     * @param libraryId 目标记忆库标识
     * @param entityId 记忆所属实体标识
     * @param ruleId 应用的记忆规则标识
     * @param sourceId 请求或来源标识
     * @param input 记忆内容、类型及对应扩展字段
     * @return 本次实际处理的条目数量
     */
    int addExternal(
            long agentId,
            long libraryId,
            String entityId,
            long ruleId,
            String sourceId,
            JsonNode input);

    /**
     * 为第三方指定的实体和规则创建异步记忆抽取任务。
     *
     * @param agentId 已获授权的智能体标识
     * @param libraryId 目标记忆库标识
     * @param entityId 记忆所属实体标识
     * @param ruleIds 允许执行的规则标识列表
     * @param sourceId 本次写入的来源标识
     * @param message 待抽取的用户原话
     */
    void enqueueExternal(
            long agentId,
            long libraryId,
            String entityId,
            List<Long> ruleIds,
            String sourceId,
            String message);

    /**
     * 在授权规则覆盖目标实体全部记忆时，执行第三方实体级遗忘。
     *
     * @param libraryId 目标记忆库标识
     * @param entityId 要遗忘的实体标识
     * @param allowedRules 调用方允许操作的规则标识集合
     * @return 删除的记忆条目数
     */
    int forgetExternal(long libraryId, String entityId, Set<Long> allowedRules);

    /**
     * 根据智能体的挂载与实体标识召回适合本轮问题的长期记忆。
     *
     * @param agentId 当前智能体标识
     * @param userKey 默认用户或实体标识
     * @param memoryEntities 各挂载使用的实体字段映射
     * @param query 记忆检索问题
     * @return 筛选、排序和去重后的记忆文本列表
     */
    List<String> recall(
            long agentId, String userKey, Map<String, String> memoryEntities, String query);

    /**
     * 召回长期记忆，同时返回各库筛选、排序和耗时明细。
     *
     * @param agentId 当前智能体标识
     * @param userKey 默认用户或实体标识
     * @param memoryEntities 各挂载使用的实体字段映射
     * @param query 记忆检索问题
     * @return 记忆文本和召回调试信息
     */
    Map<String, Object> recallForDebug(
            long agentId, String userKey, Map<String, String> memoryEntities, String query);

    /**
     * 按调用方明确指定的历史画像范围召回长期记忆并返回调试过程。
     *
     * @param agentId 当前智能体标识
     * @param userKey 默认用户或实体标识
     * @param memoryEntities 各挂载使用的实体字段映射
     * @param query 记忆检索问题
     * @param includeHistory 是否纳入已替代的历史画像
     * @return 记忆文本和召回调试信息
     */
    Map<String, Object> recallForDebug(
            long agentId, String userKey, Map<String, String> memoryEntities, String query, boolean includeHistory);

    /** 按不可重复的会话轮次提交可写规则的记忆抽取任务，同轮重放时返回已有任务。 */
    List<Map<String, Object>> enqueueTurn(long agentId, String userKey, String sessionId,
            String message, Map<String, String> memoryEntities, List<String> previousUserMessages, String sourceId);

    /** 领取当前租户的记忆抽取任务，按任务所属实体处理写入。 */
    void processTasks();
}
