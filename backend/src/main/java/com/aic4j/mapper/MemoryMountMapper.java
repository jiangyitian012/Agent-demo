package com.aic4j.mapper;

import com.aic4j.entity.MemoryMount;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 记忆库数据访问。
 * 智能体记忆库挂载表，保存访问权限和实体标识配置；对应实体 MemoryMount、数据表 aic4j_memory_mount。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface MemoryMountMapper extends BaseMapper<MemoryMount> {}
