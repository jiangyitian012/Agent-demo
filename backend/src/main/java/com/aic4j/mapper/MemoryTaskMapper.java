package com.aic4j.mapper;

import com.aic4j.entity.MemoryTask;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;

/**
 * 记忆库数据访问。
 * 记忆抽取任务表，保存异步任务状态、重试次数和加密载荷；对应实体 MemoryTask、数据表 aic4j_memory_task。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface MemoryTaskMapper extends BaseMapper<MemoryTask> {
    /**
     * 按任务标识顺序查询最多四条可执行的抽取任务。
     * 同一记忆库、实体和规则如果存在更早的待处理、重试或运行中任务，则暂不返回后续任务。
     *
     * @return 状态为 PENDING 或 RETRY 且同组没有更早未完成任务的记录
     */
    List<MemoryTask> selectReady();
}
