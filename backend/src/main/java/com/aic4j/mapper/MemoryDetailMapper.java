package com.aic4j.mapper;

import com.aic4j.entity.MemoryDetail;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 记忆库数据访问。
 * 记忆详情表，保存条目类型、规则字段和有效期状态；对应实体 MemoryDetail、数据表 aic4j_memory_detail。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface MemoryDetailMapper extends BaseMapper<MemoryDetail> {}
