package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 智能体配置表，保存模型、提示词、知识库和记忆库绑定。
 * 对应数据库表 ai_agent，由 MyBatis-Plus 负责对象与字段映射。
 */
@TableName("ai_agent")
public class Agent {
    /** 智能体主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;

    /** 智能体名称。 */
    public String name;

    /** 说明和描述；NULL=未设置。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public String description;

    /** 模型服务商编码：DEMO=本地演示，DEEPSEEK=深度求索，GLM=智谱，BAILIAN=阿里云百炼。 */
    public String provider;
    /** 厂商提供的模型标识或名称。 */
    public String model;

    /** 绑定的提示词模板 ID；NULL=未设置。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public Long promptId;

    /** 关联的知识库 ID；NULL=未设置。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public Long knowledgeId;

    /** 智能体绑定的默认记忆库 ID；NULL=未设置。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public Long memoryLibraryId;
}
