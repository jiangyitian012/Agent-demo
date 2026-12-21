package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 智能体固定挂载技能的某个已发布版本。 */
@TableName("aic4j_agent_skill")
public class AgentSkill {
    @TableId(type = IdType.AUTO) public Long id;
    public Long agentId;
    public Long skillId;
    public Long versionId;
    public String triggerMode;
    public Integer priority;
    public Boolean enabled;
    public LocalDateTime createdAt;
    public LocalDateTime updatedAt;
}
