package com.aic4j.mapper;

import com.aic4j.entity.MemoryAudit;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 记忆库数据访问。
 * 记忆审计表，记录记忆写入、更新、确认和删除操作；对应实体 MemoryAudit、数据表 aic4j_memory_audit。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface MemoryAuditMapper extends BaseMapper<MemoryAudit> {}
