package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;

/** 模型连接配置，密钥字段始终以密文保存。 */
@TableName("ai_model_config")
public class ModelConfig {
    /** 对话模型配置主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;

    /** 对话模型配置名称。 */
    public String name;
    /** 对话服务商编码，完整列表来自 ProviderCatalog。 */
    public String provider;
    /** 厂商提供的模型标识或名称。 */
    public String model;
    /** 加密保存的模型 API 密钥。 */
    @JsonIgnore public String keyCiphertext;

    /** 同一次查询读取的调用策略。只供内部装配使用，历史配置没有扩展行时为空。 */
    @JsonIgnore
    @TableField(exist = false)
    public ModelRoute route;
}
