package com.aic4j.mapper;

import com.aic4j.entity.RagImportTarget;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;

/** 已有文档的新版本导入目标访问接口，由租户拦截器追加租户条件。 */
public interface RagImportTargetMapper extends BaseMapper<RagImportTarget> {}
