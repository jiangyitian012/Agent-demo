package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 保存接入凭据与外部实体的映射，避免不同接入方使用相同实体标识时串用记忆。 */
@TableName("aic4j_external_subject")
public class ExternalSubject {
    /** 内部隔离实体 ID。 */
    @TableId(type = IdType.INPUT)
    public String id;
    /** 关联的第三方接入凭据 ID。 */
    public Long accessKeyId;
    /** 接入方传入的外部实体标识。 */
    public String externalId;
    /** 创建时间。 */
    public LocalDateTime createdAt;
}
