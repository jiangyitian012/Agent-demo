package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;

/** 智能体的回答校对策略。未建立配置行时沿用命中知识证据才校对的行为。 */
@TableName("aic4j_graph_policy")
public class GraphPolicy {
    /** 当前租户的智能体编号，由服务端从路径和已授权智能体取得。 */
    @TableId(type = IdType.INPUT)
    public Long id;
    /** EVIDENCE 命中资料时校对，ALWAYS 每次校对，OFF 关闭额外模型校对。 */
    public String reviewMode;
}
