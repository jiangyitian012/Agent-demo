package com.aic4j.mapper;

import com.aic4j.entity.MemoryExternalRequest;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 第三方记忆请求幂等记录的数据访问。
 * 开放接口请求幂等表，防止外部记忆写入任务重复提交；对应实体 MemoryExternalRequest、数据表 aic4j_memory_external_request。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface MemoryExternalRequestMapper extends BaseMapper<MemoryExternalRequest> {}
