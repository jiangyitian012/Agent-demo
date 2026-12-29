package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/**
 * 记忆抽取任务表，保存异步任务状态、重试次数和加密载荷。
 * 对应数据库表 aic4j_memory_task，由 MyBatis-Plus 负责对象与字段映射。
 */
@TableName("aic4j_memory_task")
public class MemoryTask {
    /** 记忆抽取任务主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;

    /** 关联的记忆库 ID。 */
    public Long libraryId;
    /** 关联的智能体 ID。 */
    public Long agentId;
    /** 关联的记忆规则 ID。 */
    public Long ruleId;
    /** 记忆所属实体标识，第三方调用时为隔离后的内部用户标识。 */
    public String userKey;
    /** 来源请求或任务标识。 */
    public String sourceId;
    /** 记忆任务状态：PENDING=待处理，RUNNING=运行中，RETRY=待重试，COMPLETED=已完成，COMPLETED_EMPTY=完成但无新增，FAILED=失败，CANCELLED=已取消，EXPIRED=已过期。 */
    public String status;
    /** 任务已尝试次数；默认 0。 */
    public Integer attemptCount;
    /** 任务或请求处理得到的记忆条目数量；默认 0。 */
    public Integer resultCount;
    /** 任务失败错误码：EXTRACTION_FAILED=抽取失败，LEASE_EXPIRED=执行租约过期，BINDING_CHANGED=记忆挂载配置已变更；NULL=未设置。 */
    public String errorCode;
    /** 加密保存的待抽取对话内容；NULL=未设置。 */
    public String payloadCipher;
    /** 创建时间。 */
    public LocalDateTime createdAt;
    /** 最后更新时间。 */
    public LocalDateTime updatedAt;
    /** 过期时间。 */
    public LocalDateTime expiresAt;
}
