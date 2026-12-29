package com.aic4j.mapper;

import com.aic4j.entity.Agent;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;

/**
 * 使用 MyBatis-Plus 的基础数据访问接口。
 * 智能体配置表，保存模型、提示词、知识库和记忆库绑定；对应实体 Agent、数据表 ai_agent。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
public interface AgentMapper extends BaseMapper<Agent> {
    /**
     * 统计绑定指定服务商和模型的智能体数量，用于模型配置的引用检查。
     *
     * @param provider 服务商编码
     * @param model 服务商的模型标识
     * @return 匹配的智能体数量
     */
    long countByProviderAndModel(@Param("provider") String provider, @Param("model") String model);
}
