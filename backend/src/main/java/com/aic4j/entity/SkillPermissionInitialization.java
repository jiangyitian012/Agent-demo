package com.aic4j.entity;
import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
/** 记录租户技能权限只初始化一次。 */
@TableName("aic4j_skill_permission_init")
public class SkillPermissionInitialization {
    @TableId(type = IdType.INPUT) public Long id;
    public LocalDateTime completedAt;
}
