/** 知识库配置使用本项目的静态字典。 */
const dictionaries: Record<string, Array<{ label: string, value: string }>> = {
  aic_knowledge_status: [{ label: '启用', value: 'ACTIVE' }, { label: '停用', value: 'INACTIVE' }],
  aic_knowledge_document_status: [{ label: '草稿', value: 'DRAFT' }, { label: '已发布', value: 'PUBLISHED' }, { label: '已下线', value: 'OFFLINE' }],
  aic_knowledge_source_type: [{ label: '文件', value: 'FILE' }, { label: '文本', value: 'TEXT' }, { label: '网页', value: 'URL' }, { label: '接口', value: 'API' }],
  aic_agent_source_language: [{ label: '中文', value: 'zh-CN' }, { label: '英文', value: 'en-US' }],
  aic_knowledge_chunk_strategy: [
    { label: '智能推荐', value: 'SMART' }, { label: '按条目', value: 'ENTRY' },
    { label: '按章节或条款', value: 'SECTION' }, { label: '按问答', value: 'QUESTION' },
    { label: '按段落', value: 'TEXT' }, { label: '自定义长度', value: 'CUSTOM' },
    { label: '原有自动分段', value: 'AUTO' },
  ],
  aic_knowledge_business_scope: [{ label: '智能体', value: 'AGENT' }, { label: '全局', value: 'GLOBAL' }, { label: '私有', value: 'PRIVATE' }],
  aic_knowledge_vector_status: [{ label: '待索引', value: 'PENDING' }, { label: '已索引', value: 'INDEXED' }, { label: '失败', value: 'FAILED' }, { label: '已下线', value: 'OFFLINE' }],
}
export function useDict() {
  return {
    async loadDicts(_types: string[]) {},
    getDictOptions(type: string, includeAll = false) {
      const options = dictionaries[type] || []
      return includeAll ? [{ label: '全部', value: '' }, ...options] : options
    },
    getDictLabel(type: string, value: unknown, fallback = '-') {
      const match = (dictionaries[type] || []).find(function (item) { return item.value === value })
      return match ? match.label : fallback
    },
    getDictColor(_type: string, _value: unknown) { return 'default' },
  }
}
