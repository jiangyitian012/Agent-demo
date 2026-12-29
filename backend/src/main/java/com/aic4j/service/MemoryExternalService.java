package com.aic4j.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;

/** 对外记忆接口按智能体挂载、规则和实体限制访问。 */
public interface MemoryExternalService {
    /**
     * 为第三方实体直接写入一条记忆，或按指定规则创建异步抽取任务。
     * 写入前校验智能体对目标库及规则的权限，并用幂等键与请求内容定位或创建请求记录；
     * 已有相同请求时返回已有事件状态，不重复创建任务或记忆。
     *
     * @param agentId 已认证的智能体标识
     * @param libraryId 智能体已挂载的目标记忆库标识
     * @param key 调用方提供的 Idempotency-Key，要求 1～128 个非空 ASCII 字符
     * @param input 包含实体标识和记忆内容，异步模式还包含待抽取文本及规则列表
     * @param async true 创建异步抽取任务；false 直接提交结构化记忆候选
     * @return 与当前实体及规则范围相符的请求事件视图
     * @throws IllegalArgumentException 幂等键、规则列表或输入字段不符合要求时抛出
     */
    Map<String, Object> add(
            long agentId, long libraryId, String key, JsonNode input, boolean async);

    /**
     * 查询第三方记忆写入事件，或重试其中失败的抽取任务。
     * 事件必须属于当前智能体、记忆库和请求实体；重试时还需具备写入授权。
     *
     * @param agentId 已认证的智能体标识
     * @param libraryId 事件所属记忆库标识
     * @param eventId 写入请求生成的事件标识
     * @param input 包含当前实体标识的请求数据
     * @param retry true 时重试该事件中状态为 FAILED 的任务
     * @return 当前授权范围内的事件及任务状态
     * @throws MemoryConflictException 请求重试但没有可重试的失败任务时抛出
     */
    Map<String, Object> event(
            long agentId, long libraryId, String eventId, JsonNode input, boolean retry);

    /**
     * 按当前实体和智能体授权的规则查询有效长期记忆。
     * 先按记忆库和实体精确过滤，再排除无权访问、非 ACTIVE、过期或关键词不匹配的条目。
     *
     * @param agentId 已认证的智能体标识
     * @param libraryId 要查询的记忆库标识
     * @param input 包含实体标识、可选 keyword 和 limit 的请求数据
     * @return 符合条件的条目及事件日期，最多返回请求指定的数量
     */
    List<Map<String, Object>> search(long agentId, long libraryId, JsonNode input);

    /**
     * 在验证记忆库、实体和规则写权限后，更新指定记忆条目。
     *
     * @param agentId 已认证的智能体标识
     * @param libraryId 目标记忆库标识
     * @param entryId 待更新条目标识
     * @param input 当前实体标识和要修改的字段
     */
    void update(long agentId, long libraryId, long entryId, JsonNode input);

    /**
     * 在验证记忆库、实体和规则写权限后，删除指定记忆条目及关联内容。
     *
     * @param agentId 已认证的智能体标识
     * @param libraryId 目标记忆库标识
     * @param entryId 待删除条目标识
     * @param input 包含当前实体标识的请求数据
     */
    void delete(long agentId, long libraryId, long entryId, JsonNode input);

    /**
     * 请求整体遗忘当前实体在指定记忆库中的记忆。
     * 实际清理由记忆服务再次核对规则覆盖范围后执行。
     *
     * @param agentId 已认证的智能体标识
     * @param libraryId 目标记忆库标识
     * @param input 包含当前实体标识的请求数据
     * @return 受影响的记忆条目数
     */
    int forget(long agentId, long libraryId, JsonNode input);

    /**
     * 查询对话创建的记忆抽取任务状态，并核对智能体、记忆库、实体和规则归属。
     *
     * @param agentId 已认证的智能体标识
     * @param libraryId 任务所属记忆库标识
     * @param taskId 抽取任务标识
     * @param input 包含当前实体标识的请求数据
     * @return 任务状态、结果数、错误编码和更新时间
     */
    Map<String, Object> task(long agentId, long libraryId, long taskId, JsonNode input);
}
