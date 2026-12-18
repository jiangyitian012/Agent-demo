package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.FieldStrategy;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 智能体的短期记忆和语音管线配置。 */
@TableName("aic4j_agent_options")
public class AgentOptions {
    @TableId(type = IdType.INPUT)
    public Long id;

    public Integer historyTurns;
    public String voiceMode;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public Long asrConfigId;

    @TableField(updateStrategy = FieldStrategy.ALWAYS)
    public Long ttsConfigId;

    public String voiceId;
}
