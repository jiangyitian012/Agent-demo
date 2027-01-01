import { guideGroups } from './terms'

/** 文档目录和搜索共用固定章节。搜索只索引静态说明，不读取账号、凭据或用户输入。 */
export const books = {
  guide: {
    title: '平台架构',
    chapters: [
      ['overview', '架构总览', 'LangGraph4j 系统全貌'],
      ['node-groups', '图节点分组', 'NLU DST DPL NLG'],
      ['path-comparison', '七种场景对比', '对话路径'],
      ['integration-comparison', '模型与工具优化对照', 'Spring AI'],
      ['implementation', '技术实现与原理', '入门'],
      ['guide-graph', '条件路由与节点实现', '分支 并行'],
      ['guide-checkpoint', '断点恢复', 'RedisSaver 检查点 会话'],
      ['guide-knowledge', '知识检索', '知识库 向量 召回 BM25 重排序 RAG'],
      ['entity', '长期记忆', '记忆库 实体 userId'],
      ['guide-model', '模型与安全', '适配器'],
      ['guide-tenant', '租户与权限', '登录 隔离 历史迁移'],
      ['guide-try', '动手验证', '测试']
    ]
  },
  debug: {
    title: '图流程调试',
    chapters: [
      ['debug-intro', '图流程调试', '可视化 单步 调试台'],
      ['debug-example', '跟着问题看节点', 'DPL Context Observe 用户 记忆 书名'],
      ['debug-step', '单步运行与断点', '下一步 继续运行 暂停'],
      ['debug-restore', '恢复与清理检查点', 'RedisSaver 刷新 断点恢复'],
      ['debug-session', '普通对话与检查点', '工具确认 userId'],
      ['debug-diagnose', '检索与回答排查', '证据 记忆 未命中'],
      ['debug-build', '图的构建与运行', 'StateGraph Node Edge compile']
    ]
  },
  features: { title: '功能详解', chapters: [] },
  skills: {
    title: '技能库',
    chapters: [
      ['skill-overview', '技能库架构', 'Skill'],
      ['skill-flow', '技能调用流程'],
      ['skill-publish', '创建和发布', '技能包 挂载'],
      ['skill-example', '智能体入门问答'],
      ['skill-scope', '权限与隔离'],
      ['skill-tools', '脚本与工具'],
      ['skill-open', '第三方示例']
    ]
  },
  integration: {
    title: '模型与工具',
    chapters: [
      ['model-flow', '模型、工具与图流程'],
      ['prod-rollout', '生产部署与恢复', 'prod migrate 数据库'],
      ['review-summary', '回归测试结果', '验收 验证范围 6cc4385 接口覆盖 知识发布 冒烟测试'],
      ['review-load', '真实模型与平台压测', '压力测试 并发 吞吐 QPS P50 P95 P99 DeepSeek 百炼 DEMO'],
      ['review-recovery', '断点恢复与幂等验证', '断点恢复测试 Redis AOF 重启 快照 重试 409 MCP'],
      ['model-paths', '三种执行路径'],
      ['model-engine', '选择模型与引擎', 'DeepSeek 百炼 GLM'],
      ['model-tools', '接入工具服务', 'MCP HTTP'],
      ['model-review', '审核与第三方使用'],
      ['model-example', '模型与工具联合示例'],
      ['model-debug', '排障与上线检查']
    ]
  },
  access: {
    title: '第三方接入',
    chapters: [
      ['access-start', '接入凭据', 'API Key 认证'],
      ['access-bailian', '百炼兼容调用', 'Agent SSE 流式'],
      ['access-files', '文件与图片'],
      ['access-tags', '知识标签与自定义工具'],
      ['access-token', '签发用户令牌', 'token'],
      ['access-chat', '调用接口', 'API chat'],
      ['access-confirm', '工具确认与取消', 'pending'],
      ['access-voice', '第三方语音与记忆', 'ASR TTS'],
      ['access-deploy', '部署与边界']
    ]
  }
}

export const entries = []
for (const [book, section] of Object.entries(books)) {
  for (const [id, title, keywords = ''] of section.chapters) {
    entries.push({ book, id, title, keywords: section.title + ' ' + keywords })
  }
}
for (const group of guideGroups) {
  for (const item of group.items) {
    const words = [group.title]
    for (const detail of item.details) words.push(detail.label, detail.text)
    entries.push({ book: 'features', id: item.id, title: item.title.replace(/^\d+\.\s*/, ''), keywords: words.join(' ') })
  }
}

/** 标题优先匹配，再补充正文命中的功能词条。 */
export function findEntries(text) {
  const keyword = text.trim().toLowerCase()
  if (!keyword) return []
  const titles = []
  const related = []
  for (const entry of entries) {
    if (entry.title.toLowerCase().includes(keyword)) titles.push(entry)
    else if (entry.keywords.toLowerCase().includes(keyword)) related.push(entry)
  }
  return titles.concat(related).slice(0, 8)
}
