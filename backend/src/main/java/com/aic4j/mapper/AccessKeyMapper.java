package com.aic4j.mapper;

import com.aic4j.entity.AccessKey;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 第三方调用凭据数据访问。
 * 第三方接入凭据表，仅保存令牌哈希和展示前缀；对应实体 AccessKey、数据表 aic4j_access_key。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface AccessKeyMapper extends BaseMapper<AccessKey> {
    /**
     * 首次认证时按接入令牌摘要查询已启用的接入凭据，用结果确定租户归属。
     * 该查询显式跳过租户行拦截，因为执行时尚未确定租户；其他常规查询仍由租户插件处理。
     *
     * @param tokenHash 待认证令牌的摘要
     * @return 已启用且摘要匹配的凭据；没有匹配时返回 null
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT * FROM aic4j_access_key WHERE token_hash=#{tokenHash} AND enabled=TRUE")
    AccessKey selectForAuthentication(@Param("tokenHash") String tokenHash);
}
