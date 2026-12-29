package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 提示词模板表，保存提示词正文、名称和使用说明。
 * 对应数据库表 ai_prompt，由 MyBatis-Plus 负责对象与字段映射。
 */
@TableName("ai_prompt")
public class Prompt {
    /** 提示词模板主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;

    /** 提示词模板名称。 */
    public String name;
    /** 提示词模板正文，可包含约定的变量。 */
    public String content;

    /** 说明和描述；NULL=未设置。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public String description;
}
