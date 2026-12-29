package com.aic4j.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;

/**
 * 每个有副作用的工具动作在当前轮次内只允许领取一次执行权。
 * <p>
 * 图恢复依靠 Redis 检查点，远程写入能否重试则以本表为准。租户条件由
 * MyBatis-Plus 统一注入，成功后只保存加密结果，表内没有可直接重发的参数或令牌。
 */
@TableName("aic4j_tool_operation")
public class ToolOperation {
    /** 同一作用域内对具体工具、版本和规范化参数计算的稳定摘要。 */
    @TableId(type = IdType.INPUT)
    public String operationId;
    /** 工具挂载所属的智能体。 */
    public Long agentId;
    /** 租户、调用者、主体、会话和本轮标识的摘要。 */
    public String scopeHash;
    /** 已挂载工具的业务编码，技能脚本使用 skill_run_script。 */
    public String toolId;
    /** 随机确认令牌的摘要，避免在审计库保存明文凭据。 */
    public String tokenHash;
    /** WAITING 等待、RUNNING 执行、SUCCESS 成功、UNKNOWN 待核对、CANCELLED 取消、EXPIRED 过期。 */
    public String status;
    /** 加密后的结果。即使回答阶段失败，也可以复用已完成的远程动作。 */
    public String resultCipher;
    /** UTC 确认截止时间，超时不能再从等待状态转为执行中。 */
    public LocalDateTime expiresAt;
    /** UTC 待办创建时间。 */
    public LocalDateTime createdAt;
    /** UTC 最后一次状态变化时间。 */
    public LocalDateTime updatedAt;
}
