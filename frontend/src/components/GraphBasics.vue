<template>
  <div class="graph-basics">
    <h3>图是怎样构建和运行的</h3>
    <p>先定义共享状态，再添加节点、连接边并编译。运行时，图引擎按边调度节点，并把每个节点返回的更新合并到状态中。</p>
    <div class="building">① State 共享数据 → ② Node 处理数据 → ③ Edge 选择下一步 → ④ compile 编译 → ⑤ invoke / resume 执行</div>
    <div class="parts">
      <article><strong>State · 带着什么数据走</strong><p><code>AgentState</code> 管理键值数据。本项目存放 message、nlu、history、slots、dpl、evidence、memories 和 response。节点读取当前状态并返回更新字段；本项目对这些字段采用覆盖方式，历史列表由节点复制后重新返回。</p></article>
      <article><strong>Node · 这一站做什么</strong><p><code>NodeAction&lt;AgentState&gt;</code> 是节点接口。NLU 理解问题，DST 合并上下文，DPL 决定路径，Skill 选择授权技能，Context 读取知识与记忆，NLG 生成答案。</p></article>
      <article><strong>Edge · 下一站去哪里</strong><p>普通边固定去向，例如 NLU 后进入 DST。DPL 后的 Skill 节点可调整资源计划，条件边根据 DIRECT 或 CONTEXT 进入 NLG 或 Context。</p></article>
      <article><strong>START / END · 入口与出口</strong><p>START 和 END 是图的特殊标记，不是调用模型的业务节点。START 指向第一个节点，NLG 完成后流向 END。</p></article>
    </div>
    <h4>项目中的构图代码</h4>
    <pre>StateGraph&lt;AgentState&gt; builder = new StateGraph&lt;AgentState&gt;(new StateFactory());
builder.addNode("nlu", node_async(debugNode("nlu", nlu, debug)));
builder.addNode("dst", node_async(debugNode("dst", dst, debug)));
builder.addNode("dpl", node_async(debugNode("dpl", dpl, debug)));
builder.addNode("skill", node_async(debugNode("skill", skill, debug)));
builder.addNode("context", node_async(debugNode("context", context, debug)));
builder.addNode("nlg", node_async(debugNode("nlg", nlg, debug)));
builder.addEdge(START, "nlu");
builder.addEdge("nlu", "dst");
builder.addEdge("dst", "dpl");
builder.addEdge("dpl", "skill");
builder.addConditionalEdges("skill", edge_async(new ContextRoute()),
        Map.of("CONTEXT", "context", "DIRECT", "nlg"));
builder.addEdge("context", "nlg");
builder.addEdge("nlg", END);
CompiledGraph&lt;AgentState&gt; graph = builder.compile(config);</pre>
    <p><code>debugNode</code> 只在调试图给真实节点加上输入输出记录；普通图直接使用原节点。<code>node_async</code> 将节点适配到图执行接口；<code>ContextRoute</code> 读取技能节点确认后的 <code>route</code>。编译生成可运行的图，并检查节点和边等配置；它不会替你保证模型或知识结果正确。</p>
    <h4>一次状态流转示例</h4>
    <div class="building">初始：message = “语言=中文”<br>NLU 返回：nlu.entities = {语言: 中文}<br>DST 返回：slots = {语言: 中文}，turn = 1<br>DPL 返回：route = DIRECT 或 CONTEXT<br>NLG 返回：response = 最终回答</div>
    <p>这些是不同节点返回的更新，框架把更新合并进同一份状态。调试时点击节点可查看真实输入、输出及前后变化；上例只是示意，实际模型返回以本次运行结果为准。</p>
    <h4>编译、运行与检查点的区别</h4>
    <p><b>构建</b>描述拓扑；<b>编译</b>生成可执行图并配置 RedisSaver；<b>运行</b>传入本次问题和线程标识；<b>检查点</b>保存执行状态。调试图在节点边界中断，单步时从该检查点恢复并执行一个节点。普通对话图不受调试断点影响。</p>
    <pre>CompileConfig config = CompileConfig.builder()
    .checkpointSaver(redisSaver)
    .releaseThread(false)
    .interruptBefore("nlu")
    .interruptAfter("nlu", "dst", "dpl", "context")
    .build();
CompiledGraph&lt;AgentState&gt; debugGraph = builder.compile(config);
debugGraph.invoke(input, runnableConfig); // 在 NLU 前暂停
debugGraph.invoke(GraphInput.resume(), runnableConfig); // 从检查点执行下一节点</pre>
    <p>源码入口：<code>service/impl/GraphServiceImpl.java</code>；具体节点：<code>graph/NluNode.java</code>、<code>DstNode.java</code>、<code>DplNode.java</code>、<code>ContextNode.java</code>、<code>NlgNode.java</code>。</p>
  </div>
</template>
<style scoped>
.graph-basics{color:#52677f;line-height:1.8;font-size:13px}.graph-basics h3,.graph-basics h4{color:#263e5f;margin:16px 0 8px}.graph-basics p{margin:7px 0}.building{background:#eef5ff;border:1px solid #dce8fd;border-radius:7px;padding:13px 16px;line-height:1.9;color:#365984}.parts{display:grid;grid-template-columns:1fr 1fr;gap:10px;margin:14px 0}.parts article{padding:12px;background:#f7f9fd;border-radius:6px}.parts strong{color:#234c89}.graph-basics pre{max-height:280px;overflow:auto;background:#f4f7fb;border:1px solid #e5edf8;border-radius:7px;padding:14px;white-space:pre-wrap;word-break:break-word;font-size:12px}.graph-basics code{color:#285aa7}@media(max-width:900px){.parts{grid-template-columns:1fr}}
</style>
