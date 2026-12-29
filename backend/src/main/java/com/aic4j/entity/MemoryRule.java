package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/**
 * 记忆规则表，保存事实、事件、画像和技能的抽取规则。
 * 对应数据库表 aic4j_memory_rule，由 MyBatis-Plus 负责对象与字段映射。
 */
@TableName("aic4j_memory_rule")
public class MemoryRule {
    /** 记忆规则主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;

    /** 关联的记忆库 ID。 */
    public Long libraryId;
    /** 规则类型：FACT=事实及事件，PROFILE=用户画像，SKILL=技能。 */
    public String type;
    /** 记忆规则名称。 */
    public String name;
    /** 说明和描述；NULL=未设置。 */
    public String description;
    /** 记忆提取指令；NULL=未设置。 */
    public String instruction;
    /** 是否自动更新记忆：1=自动写入，0=需人工确认；默认 1。 */
    public Boolean autoUpdate;
    /** 记忆有效期，单位天；NULL=不设置有效期。 */
    public Integer ttlDays;
    /** 抽取模式：INSTRUCTION=按指令抽取，INTELLIGENT=智能抽取；默认 INSTRUCTION。 */
    public String extractionMode;
    /** 画像字段定义的 JSON 数据；code=字段编码，name=字段名称，cardinality=SINGLE 表示单值、MULTI 表示多值；NULL=未设置。 */
    public String fieldsJson;
    /** 创建时间。 */
    public LocalDateTime createdAt;
    /** 最后更新时间。 */
    public LocalDateTime updatedAt;
}
