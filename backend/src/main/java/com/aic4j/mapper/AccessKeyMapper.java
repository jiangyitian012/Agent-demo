package com.aic4j.mapper;

import com.aic4j.entity.AccessKey;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 第三方调用凭据数据访问。 */
@Mapper
public interface AccessKeyMapper extends BaseMapper<AccessKey> {
    /** 仅凭令牌哈希查找归属；其余查询仍受租户插件约束。 */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT * FROM aic4j_access_key WHERE token_hash=#{tokenHash} AND enabled=TRUE")
    AccessKey selectForAuthentication(@Param("tokenHash") String tokenHash);
}
