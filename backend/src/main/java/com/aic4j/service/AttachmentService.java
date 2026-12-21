package com.aic4j.service;

import java.util.List;

/** 对百炼兼容请求中的文件与图片进行受限解析。 */
public interface AttachmentService {
    record Bundle(List<String> documents, List<String> images) {}
    Bundle resolve(List<String> fileUrls, List<String> images);
    Bundle merge(Bundle previous, Bundle current);
    List<String> context(List<String> documents, String query);
}
