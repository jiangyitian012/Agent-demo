package com.aic4j.mapper;

import com.aic4j.entity.ModelConfig;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;

/**
 * 模型配置的 MyBatis-Plus 数据访问接口。
 * 对话模型配置表，保存服务商、模型标识和加密后的密钥；对应实体 ModelConfig、数据表 ai_model_config。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
public interface ModelConfigMapper extends BaseMapper<ModelConfig> {
    /**
     * 查询相同服务商和模型的第一条配置，用于创建或修改时检查重复。
     *
     * @param provider 服务商编码
     * @param model 服务商模型标识
     * @param excludeId 修改时排除的当前配置标识；null 表示不排除
     * @return 匹配的模型配置；没有匹配时返回 null
     */
    ModelConfig findDuplicate(
            @Param("provider") String provider,
            @Param("model") String model,
            @Param("excludeId") Long excludeId);

    /**
     * 给工具模型复制官方凭据时，一次读取密文及其实际使用的路由。
     * <p>
     * 两次独立读取期间若有人修改服务地址，旧密钥可能被误判为可迁往新目标。
     *
     * @param id 当前租户可见的对话模型编号
     * @return 同一次数据库读取中的模型与路由，未找到时为 null
     */
    ModelConfig findWithRoute(@Param("id") long id);

    /** 以统一快照展示当前租户的模型及路由，避免逐条查找与跨版本读取。 */
    java.util.List<ModelConfig> listWithRoutes();

    /**
     * 按服务商和模型标识一次读取调用配置与路由，不分开读取密钥和服务地址。
     *
     * @param provider 服务商编码
     * @param model 服务商模型标识
     * @return 匹配的连接配置；没有匹配时返回 null
     */
    ModelConfig findByProviderAndModel(
            @Param("provider") String provider, @Param("model") String model);
}
