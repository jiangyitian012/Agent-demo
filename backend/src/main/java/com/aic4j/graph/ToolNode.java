package com.aic4j.graph;

import com.aic4j.service.ToolExecutionService;
import java.util.Map;
import org.bsc.langgraph4j.action.NodeAction;
import org.bsc.langgraph4j.state.AgentState;
import org.springframework.stereotype.Component;

/**
 * 工具阶段位于检索和回答组装之间，负责把模型想调用的能力转换成可确认的具体动作。
 * <p>
 * tool 只准备，execute 只从已确认的检查点恢复。生成回答的节点只读最终结果，
 * 因而重试回答时不会顺带再调用一次外部工具。
 */
@Component
public class ToolNode implements NodeAction<AgentState> {
    private final ToolExecutionService tools;

    /**
     * @param tools 负责技能授权、参数校验及幂等执行的服务
     */
    public ToolNode(ToolExecutionService tools) { this.tools = tools; }

    /**
     * 根据本轮计划准备参数，即使请求携带旧版 confirmTools 也不能授权具体动作。
     *
     * @param state 经过 DPL 与技能权限过滤的状态
     * @return toolPending 为真时由主图暂停，等待用户确认具体工具和参数
     */
    @Override
    public Map<String, Object> apply(AgentState state) {
        return tools.advance(state.data(), false);
    }

    /**
     * 仅供主图从暂停点恢复时调用。新出现的动作仍要经过自己的暂停点。
     *
     * @param state 通过会话归属、检查点版本和确认凭据检查的原状态
     * @return 工具结果或下一项待确认动作
     */
    public Map<String, Object> execute(AgentState state) {
        return tools.advance(state.data(), true);
    }

    /**
     * 取得会话锁后撤销本次授权，避免旧检查点再次执行。
     *
     * @param state 当前待确认的原始图状态
     */
    public void cancel(AgentState state) { tools.cancel(state.data()); }
}
