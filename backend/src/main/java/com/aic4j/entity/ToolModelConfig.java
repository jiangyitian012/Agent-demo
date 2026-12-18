package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;

/** OCR、语音识别和语音合成的独立配置，密钥只保存密文。 */
@TableName("aic4j_tool_model")
public class ToolModelConfig {
    @TableId(type = IdType.AUTO)
    public Long id;

    public String name;
    public String provider;
    public String capability;
    @JsonIgnore public String keyCiphertext;
}
