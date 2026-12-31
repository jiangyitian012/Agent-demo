<template>
  <section class="retrieval-guide" aria-labelledby="retrieval-title">
    <h4 id="retrieval-title">从一个问题到一组可核对的原文</h4>
    <p>召回就是从已发布的资料中初选可能有用的片段。先用「检索调试」看原文，再用「RAG 问答调试」核对回答。遇到空结果或响应慢，打开「检索记录」查看当时使用的检索方式和耗时。</p>
    <figure>
      <figcaption>示例问题　换手机后恢复聊天记录，提示 E17，怎么办？</figcaption>
      <div class="branches">
        <div>
          <b>Embedding 向量化 → Milvus 向量召回</b>
          <p>向量模型把问题转成一组数字。Milvus 用余弦相似度查找意思接近的分片，即使原文只写了“新设备导入历史消息”，也有机会找到。</p>
        </div>
        <div>
          <b>BM25 文本召回</b>
          <p>服务端给包含查询词的分片打分。像 E17 这样少见的编号通常比“手机”更能区分文档。计算还考虑词出现的次数和分片长度。</p>
        </div>
      </div>
      <ol>
        <li><b>RRF 排名融合</b>系统给每路的第 n 名计 1 / (60 + n) 分，再把同一分片的分数相加。两路都靠前的分片更有机会留下。候选数设为 20 时，每路最多取 20 条，合并后仍最多留 20 条。</li>
        <li><b>Rerank 重排序</b>配置重排模型后，模型逐一比较问题与候选正文。既解释 E17 又提到换机恢复的段落，可能排在只介绍换机的段落前面。</li>
        <li><b>相关性阈值</b>过滤相关性不足的片段。以默认重排设置为例，最高分为 0.90 时，最低保留分为 0.65，计算方式为 max(0.40, 0.90 − 0.25)。</li>
        <li><b>条目去重与 Top K</b>同一知识条目被多个分片命中时只保留一次。Top K 设为 5，最终有 3 条符合条件就只返回 3 条。</li>
      </ol>
    </figure>
    <p><b>为什么勾选降级？</b>正常情况下两路都参与。向量服务失败时，勾选允许降级可用数据库里的文本继续查找。检索调试默认不勾选，便于发现向量服务故障。RAG 问答调试默认允许文本降级。</p>
    <p><b>如何判断该改哪里？</b>找不到 E17，先看发布版本和切片里有没有这个编号。相关原文排名靠后，再检查候选数和重排序。原文正确但回答漏掉条件，核对模型实际收到的资料和长度限制。</p>
  </section>
</template>

<style scoped>
.retrieval-guide h4 { color: #183759; font-size: 16px; margin: 14px 0 4px; }
.retrieval-guide figure { margin: 14px 0; border: 1px solid #dce7f7; border-radius: 10px; overflow: hidden; }
.retrieval-guide figcaption { background: #edf4ff; padding: 12px 16px; color: #1b4794; font-weight: 600; }
.branches { display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 285px), 1fr)); gap: 12px; padding: 14px 16px; }
.branches > div { padding: 12px 14px; background: #f2f7ff; border-left: 3px solid #588efa; }
.branches > div + div { background: #effaf7; border-color: #25a48c; }
.branches p { margin: 4px 0 0; }
.retrieval-guide b { color: #213f61; }
.retrieval-guide ol { margin: 0 16px 14px; padding: 10px 0 0 22px; border-top: 1px solid #e5edf8; }
.retrieval-guide li { padding-left: 4px; margin: 5px 0; }
.retrieval-guide li::marker { color: #205ad1; font-weight: 600; }
.retrieval-guide li b { margin-right: 8px; }
</style>
