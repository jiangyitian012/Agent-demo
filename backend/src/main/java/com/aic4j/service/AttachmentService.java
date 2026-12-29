package com.aic4j.service;

import java.util.List;

/** 对百炼兼容请求中的文件与图片进行受限解析。 */
public interface AttachmentService {
    /**
     * 一次授权会话使用的文档文本与图片附件集合。
     *
     * @param documents 已解析的文档文本列表
     * @param images 已校验的图片 Data URL 列表
     */
    record Bundle(List<String> documents, List<String> images) {}
    /**
     * 解析本轮文件地址与图片来源；远程文件按内容检测类型，图片也可使用 Data URL。
     *
     * @param fileUrls 待下载的文件地址列表
     * @param images 图片地址或 Data URL 列表
     * @return 通过会话数量与大小检查的文档文本和图片集合
     */
    Bundle resolve(List<String> fileUrls, List<String> images);
    /**
     * 合并同一授权会话的历史附件和当前附件；超过数量或大小上限时拒绝，不静默丢弃。
     *
     * @param previous 已保存的历史文档和图片集合
     * @param current 本轮解析出的文档和图片集合
     * @return 合并后的不可变附件集合
     */
    Bundle merge(Bundle previous, Bundle current);
    /**
     * 文档总长在上下文预算内时直接返回；超长时按 850 字符切分并保留 80 字符重叠。
     * 总结问题均匀选取最多五段，其他问题按文本相关性选取，并提示结果只是部分摘录。
     *
     * @param documents 已解析的附件文档文本
     * @param query 本轮用户问题
     * @return 在 4400 字符预算内的文档原文或摘录列表
     */
    List<String> context(List<String> documents, String query);
}
