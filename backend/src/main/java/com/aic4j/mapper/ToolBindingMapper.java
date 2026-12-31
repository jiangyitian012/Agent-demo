package com.aic4j.mapper;

import com.aic4j.entity.ToolBinding;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;

/** 智能体与工具中心的挂载关系，凭据只保存在服务端配置中。 */
@Mapper
public interface ToolBindingMapper extends BaseMapper<ToolBinding> {}
