package com.aic4j.mapper;

import com.aic4j.entity.UserToken;
import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/** 用户令牌数据访问；首次认证仅按随机令牌摘要确定租户。 */
@Mapper
public interface UserTokenMapper extends BaseMapper<UserToken> {
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT * FROM aic4j_user_token WHERE id=#{id}")
    UserToken selectForAuthentication(@Param("id") String id);
}
