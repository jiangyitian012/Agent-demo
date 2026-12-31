<template>
  <div class="graph-basics">
    <h3>图是怎样构建和运行的</h3>
    <p>先定义共享状态，再添加节点、连接边并编译。运行时，图引擎按边调度节点，并把每个节点返回的更新合并到状态中。</p>
    <div class="building">① State 共享数据 → ② Node 处理数据 → ③ Edge 选择下一步 → ④ compile 编译 → ⑤ invoke / resume 执行</div>
    <div class="parts">
      <article><strong>State · 共享数据</strong><p><code>AgentState</code> 承载消息、历史、槽位、提议、执行计划、证据和草稿。节点返回局部更新。对已存在的键用新值覆盖，列表需由节点显式合并。</p></article>
      <article><strong>Node · 实际执行</strong><p><code>NodeAction&lt;AgentState&gt;</code> 读取状态并返回更新字段。一次模型推理可以被多个节点使用，一个节点也可能只执行本地校验或调度多个独立查询。</p></article>
      <article><strong>Edge · 路由约束</strong><p>普通边固定下一节点。条件边的目标须提前注册，模型只提出资源建议。Observe 可以返回 Context 补查，也可转入澄清、工具或回答。</p></article>
      <article><strong>START 和 END · 边界</strong><p>图从 NLU 开始，经过不同分支后由 Commit 提交一次最终回复。等待确认时停在 Await 后，图还没有到达 END。</p></article>
    </div>
    <h4>从构图到执行</h4>
    <p><code>graph/ConversationGraph.java</code> 注册节点与边，<code>service/impl/conversation/GraphServiceImpl.java</code> 按入口选择编译图和保存器。以下节选展示主要连接关系，省略构造注入和节点注册。</p>
    <pre>graph.addEdge(START, "nlu");
graph.addEdge("nlu", "dst");
graph.addEdge("dst", "dpl");
graph.addEdge("dpl", "skill");
branch(graph, "skill", "context", "tool", "build");
graph.addEdge("context", "observe");
branch(graph, "observe", "context", "clarify", "tool", "build");
branch(graph, "tool", "await", "clarify", "build");
graph.addEdge("await", "execute");
branch(graph, "execute", "await", "clarify", "build");
graph.addEdge("clarify", "commit");
branch(graph, "build", "clarify", "nlg");
branch(graph, "nlg", "verify", "commit");
graph.addEdge("verify", "commit");
graph.addEdge("commit", END);</pre>
    <p><code>branch</code> 封装 <code>addConditionalEdges</code>。普通图的 DebugNode 记录节点摘要、耗时、模型请求及用量。单步图还保留节点输入、输出和差异。实际调用次数请以 modelCalls 和 modelRequestIds 为准，NLU 与 DPL 引用同一次模型请求时只统计一次。</p>
    <h4>一次检查点恢复</h4>
    <pre>// 调试图在首节点前、除提交节点外的各节点后暂停
var config = CompileConfig.builder().checkpointSaver(saver).releaseThread(false);
config.interruptBefore("nlu").interruptAfter(nonTerminalNodes);
var debugGraph = graph.compile(config.build());
debugGraph.invoke(input, configForThread);
debugGraph.invoke(GraphInput.resume(), configForThread);</pre>
    <p>调试器先读取检查点的 next，并核验 checkpointId，随后从该位置执行下一步。恢复不会从头执行。普通图只在具体工具动作等待用户确认时暂停，不能直接用调试接口绕过审批。</p>
  </div>
</template>
<style scoped>
.graph-basics{color:#52677f;line-height:1.8;font-size:13px}.graph-basics h3,.graph-basics h4{color:#263e5f;margin:16px 0 8px}.graph-basics p{margin:7px 0}.building{background:#eef5ff;border:1px solid #dce8fd;border-radius:7px;padding:13px 16px;line-height:1.9;color:#365984}.parts{display:grid;grid-template-columns:1fr 1fr;gap:10px;margin:14px 0}.parts article{padding:12px;background:#f7f9fd;border-radius:6px}.parts strong{color:#234c89}.graph-basics pre{max-height:280px;overflow:auto;background:#f4f7fb;border:1px solid #e5edf8;border-radius:7px;padding:14px;white-space:pre-wrap;word-break:break-word;font-size:12px}.graph-basics code{color:#285aa7}@media(max-width:900px){.parts{grid-template-columns:1fr}}
</style>
