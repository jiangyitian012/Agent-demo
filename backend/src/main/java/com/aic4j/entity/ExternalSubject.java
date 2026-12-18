package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 保存接入凭据与外部实体的映射，避免不同接入方使用相同实体标识时串用记忆。 */
@TableName("aic4j_external_subject")
public class ExternalSubject {
    @TableId(type = IdType.INPUT)
    public String id;
    public Long accessKeyId;
    public String externalId;
    public LocalDateTime createdAt;
}
