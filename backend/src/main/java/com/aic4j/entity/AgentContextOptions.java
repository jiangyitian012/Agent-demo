package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 智能体可选的较早对话摘录配置。 */
@TableName("aic4j_agent_context_options")
public class AgentContextOptions {
    /** 关联的智能体 ID。 */
    @TableId(type = IdType.INPUT)
    public Long id;
    /** 较早对话摘录开关：1=开启，0=关闭；默认 0。 */
    public Boolean archiveEnabled;
}
