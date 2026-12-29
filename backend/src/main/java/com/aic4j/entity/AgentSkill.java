package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 智能体固定挂载技能的某个已发布版本。 */
@TableName("aic4j_agent_skill")
public class AgentSkill {
    /** 智能体技能挂载主键 ID，自动递增。 */
    @TableId(type = IdType.AUTO) public Long id;
    /** 所属智能体 ID。 */
    public Long agentId;
    /** 挂载的技能 ID。 */
    public Long skillId;
    /** 固定使用的已发布技能版本 ID。 */
    public Long versionId;
    /** 触发方式：AUTO=自动发现，EXPLICIT=仅显式指定；默认 AUTO。 */
    public String triggerMode;
    /** 匹配优先级，数字越小越优先；默认 100。 */
    public Integer priority;
    /** 挂载是否启用：1=启用，0=停用；默认 1。 */
    public Boolean enabled;
    /** 挂载创建时间。 */
    public LocalDateTime createdAt;
    /** 最近修改时间。 */
    public LocalDateTime updatedAt;
}
