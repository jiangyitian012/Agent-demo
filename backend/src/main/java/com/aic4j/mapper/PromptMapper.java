package com.aic4j.mapper;

import com.aic4j.entity.Prompt;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;

/**
 * 使用 MyBatis-Plus 的基础数据访问接口。
 * 提示词模板表，保存提示词正文、名称和使用说明；对应实体 Prompt、数据表 ai_prompt。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
public interface PromptMapper extends BaseMapper<Prompt> {}
