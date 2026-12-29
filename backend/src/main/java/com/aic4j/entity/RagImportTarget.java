package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/**
 * 已有文档的新版本导入目标。
 *
 * <p>该记录保存提交时的已发布版本，用于在索引完成后检测并发发布；
 * 生成草稿以前不修改原文档，也不切换当前版本。
 */
@TableName("aic4j_rag_import_target")
public class RagImportTarget {
    /** 导入任务 ID，同时作为主键，由服务端创建任务后写入。 */
    @TableId(value = "job_id", type = IdType.INPUT)
    public Long jobId;
    /** 所属租户 ID，由可信认证上下文写入。 */
    public Long tenantId;
    /** 目标知识库 ID。 */
    public Long knowledgeId;
    /** 需要创建新版本的已有文档 ID。 */
    public Long documentId;
    /** 提交任务时当前发布版本 ID；NULL 表示当时没有发布版本。 */
    public Long expectedVersionId;
    /** 本次任务生成的草稿版本 ID；NULL 表示尚未创建。 */
    public Long draftVersionId;
}
