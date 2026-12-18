package com.aic4j.service.impl;

/** 为模型抽取结果增加原文和敏感信息校验。 */
final class MemoryEvidence {
    private MemoryEvidence() {}

    static boolean accepts(String source, String content) {
        if (!hasVerbatimEvidence(source, content)) return false;
        if (source.matches("(?s).*(如果|假设|也许|可能|假如).*")) return false;
        return !source.contains("不" + content);
    }

    /** 待确认事件仍需有完整原文证据，且不能保存凭据。 */
    static boolean hasVerbatimEvidence(String source, String content) {
        if (source == null
                || content == null
                || content.isBlank()
                || content.length() > 1000
                || !source.contains(content)) return false;
        if (source.matches(
                "(?is).*(api[ _-]?key|密码|口令|身份证|信用卡|secret|token|sk-[a-z0-9._-]{10,}).*"))
            return false;
        return true;
    }
}
