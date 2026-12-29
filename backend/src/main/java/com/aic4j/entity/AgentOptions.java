package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 智能体的短期记忆和语音管线配置。 */
@TableName("aic4j_agent_options")
public class AgentOptions {
    /** 关联的智能体 ID。 */
    @TableId(type = IdType.INPUT)
    public Long id;

    /** 短期记忆携带的历史对话轮数；0=仅本轮；默认 6。 */
    public Integer historyTurns;
    /** 交互模式：TEXT=纯文本，CASCADE=语音识别、对话、语音合成三段式；默认 TEXT。 */
    public String voiceMode;

    /** 语音识别（ASR）工具模型配置 ID；NULL=未设置。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public Long asrConfigId;

    /** 语音合成（TTS）工具模型配置 ID；NULL=未设置。 */
    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public Long ttsConfigId;

    /** 语音合成音色：stella=海星女声，tide=暗潮男声；默认 stella。 */
    public String voiceId;
}
