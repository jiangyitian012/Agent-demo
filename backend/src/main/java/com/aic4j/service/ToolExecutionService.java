package com.aic4j.service;

import java.util.Map;

/**
 * 对话图的受控工具执行入口。具体动作必须先暂停，用户确认并复核身份后才能恢复。
 * 只读技能资料可直接加载，调试模式不会向外部系统发送请求或启动脚本。
 */
public interface ToolExecutionService {
    /**
     * 首次调用从已授权的工具目录中规划动作。恢复时仅消费当前待办，
     * 模型要求的下一项副作用仍需单独确认。
     *
     * @param state 服务端检查点中的图状态，包含本轮计划、主体及可选的加密工具游标
     * @param approved 仅当会话持有者已验证本次确认凭据和检查点时为真
     * @return 待办展示、预算、执行摘要和当前工具结果等图状态增量
     */
    Map<String, Object> advance(Map<String, Object> state, boolean approved);

    /**
     * 只撤销仍在等待确认的动作，不会回滚已完成的真实写入。
     *
     * @param state 已检查会话和身份的原始图状态
     */
    void cancel(Map<String, Object> state);
}
