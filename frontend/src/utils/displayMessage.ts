type RecallReasonRule = {
    keywords: string[];
    message: string;
};
const RECALL_REASON_RULES: RecallReasonRule[] = [
    {
        keywords: ['active', 'knowledge', 'recall'],
        message: '没有可用于召回的启用知识库',
    },
    {
        keywords: ['published', 'indexed', 'chunks', 'recall'],
        message: '没有可用于召回的已发布且已索引分片',
    },
    {
        keywords: ['milvus', 'vector', 'recall', 'failed'],
        message: 'Milvus 向量召回失败，已降级为 MySQL 文本召回',
    },
    {
        keywords: ['knowledge', 'recall', 'failed'],
        message: '知识召回失败，请稍后重试',
    },
    {
        keywords: ['api key'],
        message: '调用密钥无效或未配置，请检查密钥配置',
    },
    {
        keywords: ['http', 'status'],
        message: '接口调用失败，请检查服务地址、密钥和网络连通性',
    },
    {
        keywords: ['mode'],
        message: '应用模式不匹配，请检查平台类型和应用配置',
    },
    {
        keywords: ['answer'],
        message: '调用已返回，但未取得可展示的回答内容',
    },
    {
        keywords: ['timeout'],
        message: '请求超时，请检查服务状态和网络连通性',
    },
];
export function toChineseDisplayMessage(value?: string | null) {
    const text = String(value || '').trim();
    if (!text) {
        return '';
    }
    const lowerText = text.toLowerCase();
    const matchedRule = RECALL_REASON_RULES.find(function (rule) {
        return rule.keywords.every(function (keyword) {
            return lowerText.includes(keyword);
        });
    });
    if (matchedRule) {
        return matchedRule.message;
    }
    return isEnglishOnlyMessage(text) ? '系统已记录降级原因，请查看审计日志' : text;
}
function isEnglishOnlyMessage(text: string) {
    return /[A-Za-z]{3,}/.test(text) && !/[\u4e00-\u9fff]/.test(text);
}
