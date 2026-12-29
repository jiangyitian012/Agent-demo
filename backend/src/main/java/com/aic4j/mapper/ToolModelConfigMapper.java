package com.aic4j.mapper;

import com.aic4j.entity.ToolModelConfig;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/**
 * 多模态模型配置的数据访问。
 * 工具模型配置表，保存文档解析和语音模型密文配置；对应实体 ToolModelConfig、数据表 aic4j_tool_model。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface ToolModelConfigMapper extends BaseMapper<ToolModelConfig> {}
