package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.util.LinkedHashSet;
import java.util.Set;

/** 一个接入凭据在一个已发布版本上的行列白名单，只有租户管理接口可以写入。 */
@TableName("aic4j_rag_window")
public class RagWindow {
    /** 授权记录编号。 */
    @TableId(type = IdType.AUTO)
    public Long id;
    /** 由登录上下文确定的租户。 */
    public Long tenantId;
    /** 绑定的实际凭据，不能用共享身份空间代替。 */
    public Long keyId;
    /** 已经发布并校验的版本。 */
    public Long versionId;
    /** 唯一可见工作表。 */
    public Long tableId;
    /** 原始行号闭区间起点。 */
    public Integer firstRow;
    /** 原始行号闭区间终点。 */
    public Integer lastRow;
    /** 配置时有效数据行数，用于避免漏算。 */
    public Integer rowCount;
    /** 服务端验证过的十进制字段主键，永远不用于拼接 SQL。 */
    public String columnList;
    /** 允许返回授权字段的原文。 */
    public Boolean allowRows;
    /** 允许在授权范围内聚合。 */
    public Boolean allowStats;
    /** 允许分组，必须同时拥有统计权限。 */
    public Boolean allowGroup;

    /** 仅从数据库中还原字段集合。损坏或空白范围直接失败，不降级为全表。 */
    public Set<Long> columns() {
        Set<Long> result = new LinkedHashSet<>();
        for (String value : columnList.split(",", -1)) result.add(Long.valueOf(value));
        if (result.isEmpty()) throw new SecurityException("授权列为空");
        return result;
    }
}
