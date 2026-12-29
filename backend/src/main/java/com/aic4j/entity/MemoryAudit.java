package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/**
 * 记忆审计表，记录记忆写入、更新、确认和删除操作。
 * 对应数据库表 aic4j_memory_audit，由 MyBatis-Plus 负责对象与字段映射。
 */
@TableName("aic4j_memory_audit")
public class MemoryAudit {
    /** 记忆审计记录主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;

    /** 关联的记忆库 ID。 */
    public Long libraryId;
    /** 关联的记忆条目 ID。 */
    public Long entryId;
    /** 关联的记忆规则 ID；NULL=未设置。 */
    public Long ruleId;
    /** 记忆所属实体的引用标识；NULL=未设置。 */
    public String subjectRef;
    /** 关联的智能体 ID；NULL=未设置。 */
    public Long agentId;
    /** 来源请求或任务标识；NULL=未设置。 */
    public String sourceId;
    /** 记忆类型：FACT=事实，EVENT=事件，PROFILE=画像，SKILL=技能；NULL=未设置。 */
    public String type;
    /** 记忆操作：ADD=新增，UPDATE=修改，AUTO_UPDATE=自动改期，AUTO_CANCEL=自动取消，AUTO_COMPLETE=自动完成，DEFER=待关联，RESOLVE=自动关联，MANUAL_RESOLVE=人工关联，SUPERSEDE=替代，CONFIRM=确认，DELETE=删除，MIGRATE=迁移；NULL=未设置。 */
    public String action;
    /** 操作前的记忆状态：ACTIVE=有效，PENDING=待确认，DEFERRED=待关联，EXPIRED=已过期，SUPERSEDED=已替代，DELETED=已删除；NULL=未设置。 */
    public String beforeStatus;
    /** 操作后的记忆状态：ACTIVE=有效，PENDING=待确认，DEFERRED=待关联，EXPIRED=已过期，SUPERSEDED=已替代，DELETED=已删除；NULL=未设置。 */
    public String afterStatus;
    /** 操作者类型：AUTOMATIC=自动抽取，MEMBER=后台成员，OPEN_API=第三方接口，PLATFORM=平台操作；NULL=未设置。 */
    public String actorKind;
    /** 创建时间。 */
    public LocalDateTime createdAt;
}
