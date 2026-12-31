package com.aic4j.mapper;

import com.aic4j.entity.ToolPermissionInit;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 工具中心权限迁移标记，确保租户主动撤销的授权不会在重启后恢复。 */
@Mapper
public interface ToolPermissionInitMapper extends BaseMapper<ToolPermissionInit> {}
