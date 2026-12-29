package com.aic4j.mapper;

import com.aic4j.entity.ToolOperation;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 在当前租户内保存工具操作记录。服务按动作 ID、作用域、状态和令牌摘要
 * 进行条件更新，只有更新一行的请求获得执行权。
 */
@Mapper
public interface ToolOperationMapper extends BaseMapper<ToolOperation> {}
