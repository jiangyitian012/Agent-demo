package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/**
 * 记忆详情表，保存条目类型、规则字段和有效期状态。
 * 对应数据库表 aic4j_memory_detail，由 MyBatis-Plus 负责对象与字段映射。
 */
@TableName("aic4j_memory_detail")
public class MemoryDetail {
    /** 关联的记忆条目 ID。 */
    @TableId(type = IdType.INPUT)
    public Long id;

    /** 关联的记忆规则 ID；NULL=未设置。 */
    public Long ruleId;
    /** 关联的智能体 ID；NULL=未设置。 */
    public Long agentId;
    /** 来源请求或任务标识；NULL=未设置。 */
    public String sourceId;
    /** 记忆类型：FACT=事实，EVENT=事件，PROFILE=画像，SKILL=技能；NULL=未设置。 */
    public String type;
    /** 画像字段名称或技能名称；NULL=未设置。 */
    public String fieldName;
    /** 画像字段编码；NULL=未设置。 */
    public String fieldCode;
    /** 记忆条目状态：ACTIVE=有效，PENDING=待确认，DEFERRED=待关联，EXPIRED=已过期，SUPERSEDED=已替代；NULL=未设置。 */
    public String status;
    /** 事件时间的原文描述；NULL=未设置。 */
    public String eventTime;
    /** 事件状态：PLANNED=计划中，DONE=已完成，CANCELLED=已取消，UNKNOWN=未知；NULL=未设置。 */
    public String eventState;
    /** 记忆采集时间；NULL=未设置。 */
    public LocalDateTime capturedAt;
    /** 过期时间；NULL=未设置。 */
    public LocalDateTime expiresAt;
}
