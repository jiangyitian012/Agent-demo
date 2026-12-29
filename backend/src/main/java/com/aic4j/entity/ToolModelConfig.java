package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import com.fasterxml.jackson.annotation.JsonIgnore;

/** OCR、语音识别和语音合成的独立配置，密钥只保存密文。 */
@TableName("aic4j_tool_model")
public class ToolModelConfig {
    /** 工具模型配置主键 ID；自动递增。 */
    @TableId(type = IdType.AUTO)
    public Long id;

    /** 工具模型配置名称。 */
    public String name;
    /** 模型服务商编码：DEMO=本地演示，DEEPSEEK=深度求索，GLM=智谱，BAILIAN=阿里云百炼。 */
    public String provider;
    /** 工具能力：OCR=文档识别，ASR=语音识别，TTS=语音合成。 */
    public String capability;
    /** 加密保存的模型 API 密钥。 */
    @JsonIgnore public String keyCiphertext;
}
