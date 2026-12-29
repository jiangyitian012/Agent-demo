package com.aic4j.mapper;

import com.aic4j.entity.RagOcrCheckpoint;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;

/** 通过 MyBatis-Plus 租户拦截器访问当前任务的 OCR 断点。 */
public interface RagOcrCheckpointMapper extends BaseMapper<RagOcrCheckpoint> {}
