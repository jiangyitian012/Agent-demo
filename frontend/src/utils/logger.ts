/**
 * 浏览器端统一日志入口。
 *
 * 日志只记录定位问题所需的事件与有限上下文；密码、Token、密钥、Cookie、请求头和完整载荷
 * 会在输出前脱敏或截断。生产环境保留警告和错误日志。
 */
const isDev = import.meta.env.DEV;
const REDACTED_VALUE = '[已脱敏]';
const OMITTED_VALUE = '[已省略]';
const MAX_STRING_LENGTH = 500;
const MAX_CONTEXT_KEYS = 20;
const MAX_ARRAY_ITEMS = 10;
const MAX_CONTEXT_DEPTH = 3;
const sensitiveKeyPattern = /authorization|cookie|credential|password|passwd|secret|token|api[-_]?key|access[-_]?key|private[-_]?key|client[-_]?secret/i;
const omittedKeyPattern = /^(body|data|headers|params|payload|propsData|query|request|response)$/i;
const sensitiveTextKey = 'authorization|cookie|credential|(?:(?:current|new|old|confirm)[-_]?)?(?:password|passwd)|(?:(?:access|refresh|id)[-_]?)?token|secret|api[-_]?key|access[-_]?key|private[-_]?key|client[-_]?secret';
const sensitiveTextPatterns: ReadonlyArray<[
    RegExp,
    string
]> = [
    [/\b(Bearer|Basic)\s+[^\s,;]+/gi, `$1 ${REDACTED_VALUE}`],
    [new RegExp(`\\b(${sensitiveTextKey})\\s*[:=]\\s*[^\\s,;&]+`, 'gi'), `$1=${REDACTED_VALUE}`],
    [new RegExp(`("(?:${sensitiveTextKey})"\\s*:\\s*")[^"]*"`, 'gi'), `$1${REDACTED_VALUE}"`],
    [new RegExp(`('(?:${sensitiveTextKey})'\\s*:\\s*')[^']*'`, 'gi'), `$1${REDACTED_VALUE}'`],
];
/** 日志级别。 */
export enum LogLevel {
    DEBUG = 'debug',
    INFO = 'info',
    WARN = 'warn',
    ERROR = 'error'
}
/** 日志开关与最小输出级别。 */
interface LoggerConfig {
    enabled: boolean;
    minLevel: LogLevel;
}
export type LogContext = Record<string, unknown>;
interface StructuredLogRecord {
    timestamp: string;
    level: LogLevel;
    event: string;
    module?: string;
    context?: LogContext;
}
const defaultConfig: LoggerConfig = {
    enabled: true,
    minLevel: isDev ? LogLevel.DEBUG : LogLevel.WARN,
};
const levelWeight: Record<LogLevel, number> = {
    [LogLevel.DEBUG]: 0,
    [LogLevel.INFO]: 1,
    [LogLevel.WARN]: 2,
    [LogLevel.ERROR]: 3,
};
function truncate(value: string): string {
    return value.length > MAX_STRING_LENGTH ? `${value.slice(0, MAX_STRING_LENGTH)}…[已截断]` : value;
}
function redactText(value: string): string {
    const withoutUrlQuery = value.replace(/https?:\/\/[^\s)\]}]+/gi, function (url) {
        return url.split(/[?#]/, 1)[0] ?? url;
    });
    const redacted = sensitiveTextPatterns.reduce(function (current, [pattern, replacement]) {
        return current.replace(pattern, replacement);
    }, withoutUrlQuery);
    return truncate(redacted);
}
/** 日志中的 URL 仅保留协议、主机与路径，查询参数和片段不进入控制台。 */
export function sanitizeLogUrl(value?: string): string | undefined {
    if (!value) {
        return undefined;
    }
    const redacted = redactText(value);
    try {
        const absolute = /^[a-z][a-z\d+.-]*:\/\//i.test(redacted);
        const parsed = new URL(redacted, 'http://local.invalid');
        return absolute ? `${parsed.protocol}//${parsed.host}${parsed.pathname}` : parsed.pathname;
    }
    catch {
        return redacted.split(/[?#]/, 1)[0];
    }
}
function sanitizeError(error: Error): LogContext {
    const requestError = error as Error & {
        code?: unknown;
        status?: unknown;
        url?: unknown;
        config?: {
            url?: unknown;
            method?: unknown;
        };
    };
    const urlCandidate = typeof requestError.url === 'string'
        ? requestError.url
        : typeof requestError.config?.url === 'string'
            ? requestError.config.url
            : undefined;
    const details: LogContext = {
        name: redactText(error.name || 'Error'),
        message: redactText(error.message || '未知错误'),
    };
    if (typeof requestError.code === 'string' || typeof requestError.code === 'number') {
        details.code = requestError.code;
    }
    if (typeof requestError.status === 'string' || typeof requestError.status === 'number') {
        details.status = requestError.status;
    }
    if (urlCandidate) {
        details.url = sanitizeLogUrl(urlCandidate);
    }
    if (typeof requestError.config?.method === 'string') {
        details.method = requestError.config.method.toUpperCase();
    }
    return details;
}
function sanitizeValue(value: unknown, key: string, depth: number, visited: WeakSet<object>): unknown {
    if (sensitiveKeyPattern.test(key)) {
        return REDACTED_VALUE;
    }
    if (omittedKeyPattern.test(key)) {
        return OMITTED_VALUE;
    }
    if (value === null ||
        value === undefined ||
        typeof value === 'boolean' ||
        typeof value === 'number') {
        return value;
    }
    if (typeof value === 'string') {
        return /url|uri|path/i.test(key) ? sanitizeLogUrl(value) : redactText(value);
    }
    if (typeof value === 'bigint') {
        return value.toString();
    }
    if (value instanceof Error) {
        return sanitizeError(value);
    }
    if (value instanceof Date) {
        return value.toISOString();
    }
    if (typeof value !== 'object') {
        return redactText(String(value));
    }
    if (depth >= MAX_CONTEXT_DEPTH) {
        return OMITTED_VALUE;
    }
    if (visited.has(value)) {
        return '[循环引用]';
    }
    visited.add(value);
    if (Array.isArray(value)) {
        const sanitized = value
            .slice(0, MAX_ARRAY_ITEMS)
            .map(function (item) {
            return sanitizeValue(item, key, depth + 1, visited);
        });
        if (value.length > MAX_ARRAY_ITEMS) {
            sanitized.push(`[另有 ${value.length - MAX_ARRAY_ITEMS} 项已省略]`);
        }
        return sanitized;
    }
    const result: LogContext = {};
    const entries = Object.entries(value).slice(0, MAX_CONTEXT_KEYS);
    for (const [childKey, childValue] of entries) {
        result[childKey] = sanitizeValue(childValue, childKey, depth + 1, visited);
    }
    if (Object.keys(value).length > MAX_CONTEXT_KEYS) {
        result.omittedFieldCount = Object.keys(value).length - MAX_CONTEXT_KEYS;
    }
    return result;
}
/** 对日志上下文执行字段脱敏、深度限制和数量限制。 */
export function sanitizeLogContext(context: LogContext): LogContext {
    try {
        return sanitizeValue(context, 'context', 0, new WeakSet<object>()) as LogContext;
    }
    catch {
        return { sanitization: '日志上下文无法安全序列化' };
    }
}
function shouldLog(level: LogLevel, config: LoggerConfig): boolean {
    return config.enabled && levelWeight[level] >= levelWeight[config.minLevel];
}
/** 以统一结构输出指定模块的浏览器日志。 */
class Logger {
    private config: LoggerConfig;
    constructor(private readonly moduleName?: string, config: Partial<LoggerConfig> = {}) {
        this.config = { ...defaultConfig, ...config };
    }
    configure(config: Partial<LoggerConfig>) {
        this.config = { ...this.config, ...config };
    }
    debug(event: string, context?: LogContext) {
        this.write(LogLevel.DEBUG, event, context);
    }
    info(event: string, context?: LogContext) {
        this.write(LogLevel.INFO, event, context);
    }
    warn(event: string, context?: LogContext) {
        this.write(LogLevel.WARN, event, context);
    }
    error(event: string, context?: LogContext) {
        this.write(LogLevel.ERROR, event, context);
    }
    private write(level: LogLevel, event: string, context?: LogContext) {
        if (!shouldLog(level, this.config)) {
            return;
        }
        const record: StructuredLogRecord = {
            timestamp: new Date().toISOString(),
            level,
            event: redactText(event),
            ...(this.moduleName ? { module: this.moduleName } : {}),
            ...(context ? { context: sanitizeLogContext(context) } : {}),
        };
        if (level === LogLevel.ERROR) {
            console.error(record);
        }
        else if (level === LogLevel.WARN) {
            console.warn(record);
        }
        else if (level === LogLevel.INFO) {
            console.info(record);
        }
        else {
            console.debug(record);
        }
    }
}
/** 默认日志记录器，适用于无法明确归属模块的基础设施代码。 */
export const logger = new Logger();
/** 为具体页面、组合式函数或基础设施模块创建带模块名的日志记录器。 */
export function createLogger(moduleName: string, config?: Partial<LoggerConfig>): Logger {
    return new Logger(moduleName, config);
}
export default logger;
