package com.aic4j.entity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
/** 记录租户技能权限只初始化一次。 */
@TableName("aic4j_skill_permission_init")
public class SkillPermissionInitialization {
    /** 完成技能权限初始化的租户 ID。 */
    @TableId(type = IdType.INPUT) public Long id;
    /** 技能权限初始化完成时间。 */
    public LocalDateTime completedAt;
}
