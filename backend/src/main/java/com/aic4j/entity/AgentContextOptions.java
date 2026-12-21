package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 智能体可选的较早对话摘录配置。 */
@TableName("aic4j_agent_context_options")
public class AgentContextOptions {
    @TableId(type = IdType.INPUT)
    public Long id;
    public Boolean archiveEnabled;
}
