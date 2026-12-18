/** 将后端分片结构信息转换为可读的章节和类型。 */
export function describeChunkMetadata(value?: string) {
    if (!value) return '';
    try {
        const data = JSON.parse(value);
        const path = Array.isArray(data.headingPath) ? data.headingPath.join(' / ') : '';
        const names: Record<string, string> = { QA: '问答', TABLE: '表格', LIST: '列表', CODE: '代码', PARAGRAPH: '段落' };
        const type = names[String(data.chunkType)] || '';
        return [path, type].filter(function (part) { return !!part; }).join(' · ');
    } catch (error) { return ''; }
}
