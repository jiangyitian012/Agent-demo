package com.aic4j.mapper;

import com.aic4j.entity.ToolServer;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 租户工具中心，集中管理 MCP 服务、HTTP 接口、内置工具和已审核的工具目录。 */
@Mapper
public interface ToolServerMapper extends BaseMapper<ToolServer> {}
