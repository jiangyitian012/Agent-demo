package com.aic4j.mapper;

import com.aic4j.entity.KnowledgeResource;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 知识库数据访问。
 * 知识文件资源表，保存上传文件的名称、类型和原始内容；对应实体 KnowledgeResource、数据表 aic4j_kb_resource。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface KnowledgeResourceMapper extends BaseMapper<KnowledgeResource> {}
