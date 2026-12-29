package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 智能体记忆库挂载表，保存访问权限和实体标识配置。
 * 对应数据库表 aic4j_memory_mount，由 MyBatis-Plus 负责对象与字段映射。
 */
@TableName("aic4j_memory_mount")
public class MemoryMount {
    /** 记忆库挂载主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;

    /** 关联的智能体 ID。 */
    public Long agentId;
    /** 关联的记忆库 ID。 */
    public Long libraryId;
    /** 挂载权限：READ_ONLY=只读，READ_WRITE=读写。 */
    public String accessMode;
    /** 记忆库挂载的用途说明；NULL=未设置。 */
    public String usageHint;
    /** 挂载允许使用的记忆规则 ID 列表，JSON 格式；NULL=未设置。 */
    public String ruleIdsJson;
    /** 记忆挂载的实体标识来源字段，例如 userId；NULL=未设置。 */
    public String entityIdField;
    /** 百炼兼容接口默认实体 ID；NULL=请求未指定时跳过该库。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public String defaultEntityId;
}
