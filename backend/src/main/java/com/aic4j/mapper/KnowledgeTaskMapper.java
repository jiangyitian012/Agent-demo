package com.aic4j.mapper;

import com.aic4j.entity.KnowledgeTask;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 知识库数据访问。
 * 知识索引任务表，保存索引进度、状态和重试信息；对应实体 KnowledgeTask、数据表 aic4j_kb_task。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface KnowledgeTaskMapper extends BaseMapper<KnowledgeTask> {}
