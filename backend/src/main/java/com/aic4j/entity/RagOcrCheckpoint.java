package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 保存同一个导入任务已完成的 OCR 区域，避免中断后重复执行耗时识别。 */
@TableName("aic4j_rag_ocr_checkpoint")
public class RagOcrCheckpoint {
    /** 断点主键，由数据库生成。 */
    @TableId(type = IdType.AUTO)
    public Long id;
    /** 从可信后台调度上下文取得的租户标识。 */
    public Long tenantId;
    /** 所属任务，不允许同文件名或不同任务共用。 */
    public Long jobId;
    /** 本次渲染图片的内容摘要。 */
    public String imageHash;
    /** 预处理与本地识别模型的版本。 */
    public String engineVersion;
    /** 图片对应的识别文本，可为空字符串。 */
    public String recognizedText;
    /** 成功完成识别的时间。 */
    public LocalDateTime createdAt;
}
