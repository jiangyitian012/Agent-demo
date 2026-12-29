package com.aic4j.mapper;

import com.aic4j.entity.UserToken;
import com.baomidou.mybatisplus.annotation.InterceptorIgnore;
import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

/**
 * 用户令牌数据访问；首次认证仅按随机令牌摘要确定租户。
 * 第三方用户短期访问令牌；对应实体 UserToken、数据表 aic4j_user_token。
 * 继承 MyBatis-Plus BaseMapper 的基础读写操作；接口中声明的其他查询按其方法说明执行。
 */
@Mapper
public interface UserTokenMapper extends BaseMapper<UserToken> {
    /**
     * 首次认证时按令牌记录标识查询用户令牌，以确定后续请求的租户和用户归属。
     * 查询显式跳过租户行拦截；令牌有效期和状态等条件由上层认证逻辑处理。
     *
     * @param id 用户令牌记录标识
     * @return 匹配的用户令牌记录；没有匹配时返回 null
     */
    @InterceptorIgnore(tenantLine = "true")
    @Select("SELECT * FROM aic4j_user_token WHERE id=#{id}")
    UserToken selectForAuthentication(@Param("id") String id);
}
