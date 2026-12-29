package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 持久化文档导入任务，记录租户、来源、处理阶段和草稿版本。 */
@TableName("aic4j_rag_import_job")
public class RagImportJob {
    /** 导入任务主键，自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;
    /** 所属租户标识，由可信租户上下文写入。 */
    public Long tenantId;
    /** 所属知识库标识。 */
    public Long knowledgeId;
    /** 已保存的原始文件资源标识。 */
    public Long resourceId;
    /** 生成的草稿版本标识；NULL 表示尚未生成。 */
    public Long versionId;
    /** 导入文件显示标题。 */
    public String title;
    /** 幂等键，限定在同租户和同知识库范围内。 */
    public String requestKey;
    /** 任务状态：QUEUED=等待，PROCESSING=解析中，INDEXING=索引中，READY=可发布，READY_WITH_WARNING=可发布但存在提示，FAILED=失败。 */
    public String status;
    /** 当前处理阶段：PARSE=解析，OCR=图文识别，VERIFY=校验写入，INDEX=索引，DONE=完成。 */
    public String stage;
    /** 当前处理线程的租约标识；空字符串表示没有租约。 */
    public String leaseToken;
    /** 租约过期时间；NULL 表示没有租约。 */
    public LocalDateTime leaseUntil;
    /** 任务重试次数。 */
    public Integer retryCount;
    /** 文档质量提示；空字符串表示没有已发现的提示。 */
    public String warningText;
    /** 面向用户的简短错误信息；空字符串表示无错误。 */
    public String lastError;
    /** 任务创建时间。 */
    public LocalDateTime createdAt;
    /** 任务最后更新时间。 */
    public LocalDateTime updatedAt;
}
