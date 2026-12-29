package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/**
 * 知识文件资源表，保存上传文件的名称、类型和原始内容。
 * 对应数据库表 aic4j_kb_resource，由 MyBatis-Plus 负责对象与字段映射。
 */
@TableName("aic4j_kb_resource")
public class KnowledgeResource {
    /** 上传文件资源主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;

    /** 上传文件的原始名称；NULL=未设置。 */
    public String originalName;
    /** 文件媒体类型，例如 application/pdf=PDF 文档；NULL=未设置。 */
    public String mimeType;
    /** 上传文件大小，单位字节；NULL=未设置。 */
    public Long fileSize;
    /** 上传文件的原始二进制内容。 */
    public byte[] content;
    /** 创建时间；NULL=未设置。 */
    public LocalDateTime createdAt;
}
