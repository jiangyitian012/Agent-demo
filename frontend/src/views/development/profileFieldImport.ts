import type { ProfileField } from '@/services/memoryLibrary';
/** 接收第三方 JSON 或从表格复制的制表符分列，校验通过后一次性合并。 */
export function parseProfileFieldImport(raw: string, existing: ProfileField[]): ProfileField[] {
    if (!raw.trim())
        throw new Error('请粘贴画像字段');
    if (raw.length > 300000)
        throw new Error('导入内容过长');
    let rows: unknown[];
    if (raw.trimStart().startsWith('[')) {
        let parsed: unknown;
        try {
            parsed = JSON.parse(raw);
        }
        catch {
            throw new Error('JSON 格式不正确');
        }
        if (!Array.isArray(parsed))
            throw new Error('JSON 须为字段数组');
        rows = parsed;
    }
    else {
        const lines = raw.split(/\r?\n/).filter(function (line) {
            return line.trim();
        });
        if (lines.length && /^(code|字段编码)\t(name|字段名称)(\t|$)/i.test(lines[0]!.trim()))
            lines.shift();
        rows = lines.map(function (line, index) {
            const cols = line.split('\t');
            if (cols.length < 2 || cols.length > 5)
                throw new Error(`第 ${index + 1} 行须包含 2 至 5 列，列之间使用制表符`);
            return { code: cols[0], name: cols[1], description: cols[2] ?? '', initialValue: cols[3] ?? '', cardinality: cols[4] ?? '' };
        });
    }
    if (!rows.length)
        throw new Error('没有可导入的字段');
    if (rows.length + existing.length > 500)
        throw new Error('导入后不能超过 500 个字段');
    const codes = new Set(existing.map(function (field) {
        return field.code.trim().toLowerCase();
    }).filter(Boolean));
    return rows.map(function (row, index) {
        if (!row || typeof row !== 'object' || Array.isArray(row))
            throw new Error(`第 ${index + 1} 项须为字段对象`);
        const item = row as Record<string, unknown>;
        function value(key: string, label: string, limit: number, required = false): string {
            const input = item[key];
            if (input != null && typeof input !== 'string')
                throw new Error(`第 ${index + 1} 项的${label}须为文本`);
            const result = (input ?? '').trim();
            if ((required && !result) || result.length > limit)
                throw new Error(`第 ${index + 1} 项的${label}${required ? '不能为空且' : ''}不能超过 ${limit} 个字符`);
            return result;
        }
        const code = value('code', '字段编码', 64, true);
        const name = value('name', '字段名称', 64, true);
        const description = value('description', '字段描述', 256);
        const initialValue = value('initialValue', '初始值', 512);
        if (!/^[A-Za-z][A-Za-z0-9_]*$/.test(code))
            throw new Error(`字段编码 ${code} 须以字母开头，且只包含字母、数字或下划线`);
        if (codes.has(code.toLowerCase()))
            throw new Error(`字段编码 ${code} 重复，未导入任何字段`);
        codes.add(code.toLowerCase());
        const cardinality = value('cardinality', '取值方式', 6).toUpperCase() || 'SINGLE';
        if (cardinality !== 'SINGLE' && cardinality !== 'MULTI')
            throw new Error(`第 ${index + 1} 项的取值方式须为 SINGLE 或 MULTI`);
        return { code, name, description, initialValue, cardinality };
    });
}
