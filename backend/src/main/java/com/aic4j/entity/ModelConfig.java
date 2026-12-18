package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;

/** 模型连接配置，密钥字段始终以密文保存。 */
@TableName("ai_model_config")
public class ModelConfig {
    @TableId(type = IdType.AUTO)
    public Long id;

    public String name;
    public String provider;
    public String model;
    @JsonIgnore public String keyCiphertext;
}
