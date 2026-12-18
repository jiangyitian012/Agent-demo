package com.aic4j.mapper;

import com.aic4j.entity.ModelConfig;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Param;

/** 模型配置的 MyBatis-Plus 数据访问接口。 */
public interface ModelConfigMapper extends BaseMapper<ModelConfig> {
    /** 按服务商和模型查询配置，避免重复模型配置。 */
    ModelConfig findDuplicate(
            @Param("provider") String provider,
            @Param("model") String model,
            @Param("excludeId") Long excludeId);

    /** 根据服务商和模型查询可用于调用的连接配置。 */
    ModelConfig findByProviderAndModel(
            @Param("provider") String provider, @Param("model") String model);
}
