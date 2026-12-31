package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/** 工具中心权限迁移标记，确保租户主动撤销的授权不会在重启后恢复。 */
@TableName("aic4j_tool_permission_init")
public class ToolPermissionInit {
    /** 已完成工具中心权限初始化的租户 ID。 */
    @TableId(type = IdType.INPUT)
    public Long id;

    /** 首次初始化工具中心权限上限的时间，后续重启不再自动追加权限。 */
    public LocalDateTime completedAt;
}
