package com.aic4j.mapper;

import com.aic4j.entity.MemoryTask;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import java.util.List;
import org.apache.ibatis.annotations.Mapper;

/** 记忆库数据访问。 */
@Mapper
public interface MemoryTaskMapper extends BaseMapper<MemoryTask> {
    /** 每个实体与规则只领取最早的待处理任务，避免一个繁忙实体阻塞其他实体。 */
    List<MemoryTask> selectReady();
}
