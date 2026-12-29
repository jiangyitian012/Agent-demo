package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 记录租户权限已经初始化，防止后续撤权被重启覆盖。 */
@TableName("aic4j_rbac_init")
public class RbacInitialization {
    /** 已初始化权限的租户 ID。 */
    @TableId(type = IdType.INPUT) public Long id;
    /** 初始化完成时间。 */
    public LocalDateTime completedAt;
}
