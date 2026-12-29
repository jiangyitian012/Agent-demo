package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/**
 * 知识文档元数据表，保存来源、状态和当前发布版本。
 * 对应数据库表 aic4j_kb_document，由 MyBatis-Plus 负责对象与字段映射。
 */
@TableName("aic4j_kb_document")
public class KnowledgeDocumentMeta {
    /** 关联的知识文档 ID。 */
    @TableId(type = IdType.INPUT)
    public Long id;

    /** 文档业务编码；NULL=未设置。 */
    public String documentCode;
    /** 文档来源：FILE=文件，TEXT=文本，URL=网页地址，API=接口；NULL=未设置。 */
    public String sourceType;
    /** 文档来源地址或资源引用；NULL=未设置。 */
    public String sourceUri;
    /** 文档语言编码，例如 zh-CN=简体中文；NULL=未设置。 */
    public String language;
    /** 文档状态：DRAFT=草稿，PARSING=解析中，PARSED=已解析，PENDING=待处理，PUBLISHED=已发布，OFFLINE=已下线，FAILED=失败，DELETED=已删除；NULL=未设置。 */
    public String status;
    /** 当前文档的检索标签，JSON 数组；历史文档为空时不影响旧行为。 */
    public String tagsJson;

    /** 文档当前引用的已发布版本 ID；NULL=未设置。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public Long currentVersionId;

    /** 备注说明；NULL=未设置。 */
    public String remark;
    /** 创建时间；NULL=未设置。 */
    public LocalDateTime createdAt;
    /** 最后更新时间；NULL=未设置。 */
    public LocalDateTime updatedAt;
}
