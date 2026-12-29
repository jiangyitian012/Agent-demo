package com.aic4j.service;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import org.springframework.web.multipart.MultipartFile;

/**
 * 管理知识文件上传、解析和分片预览的生命周期。
 * 上传后的原始字节与草稿暂存在服务进程中，调用方可查看、调整或取消预览，确认后再创建正式记录。
 * 预览标识必须属于当前租户；进程重启后需要重新发起预览。
 */
public interface KnowledgeUploadPreviewService {
    /**
     * 提交文件到后台解析队列；此时尚未创建知识文档。
     *
     * @param file 非空且不超过 32 MB 的上传文件
     * @param params 目标知识库、解析方式和分片配置
     * @return 包含任务标识 jobId 的映射，可用于轮询解析状态
     */
    Map<String, Object> submit(MultipartFile file, Map<String, String> params);

    /**
     * 轮询解析进度；准备完成后返回第一页预览。
     *
     * @param token 提交时返回的任务标识，必须属于当前租户
     * @return 解析中返回 pending=true，完成后返回条目与分片预览
     */
    Map<String, Object> poll(String token);

    /**
     * 查看指定起始位置的预览条目，成功读取时延长预览有效期。
     *
     * @param token 当前租户的预览标识
     * @param unitStart 条目起始序号，从 1 开始
     * @return 条目页面、分片样例和预览状态
     */
    Map<String, Object> page(String token, int unitStart);

    /**
     * 分页查看本次预览生成的检索分片，不修改原文和草稿。
     *
     * @param token 当前租户的预览标识
     * @param start 分片起始序号，从 1 开始
     * @return 分片总数与当前页的分片内容
     */
    Map<String, Object> chunks(String token, int start);

    /**
     * 分页查看一个知识条目下实际用于检索的子片段。
     *
     * @param token 当前租户的预览标识
     * @param unitKey 预览条目的内部标识
     * @param start 子片段起始序号，从 1 开始
     * @return 子片段总数与当前页内容
     */
    Map<String, Object> fragments(String token, String unitKey, int start);

    /**
     * 对已完成的预览执行人工调整，再返回指定的条目页面。
     *
     * @param token 当前租户的预览标识
     * @param input 调整动作、目标条目及可选的页面起始位置
     * @return 调整后的条目页面
     */
    Map<String, Object> adjust(String token, JsonNode input);

    /**
     * 使用新的解析后分片选项重新切分预览正文，不重新上传文件。
     *
     * @param token 当前租户的预览标识
     * @param input 分片策略、长度、重叠量或预处理配置
     * @return 更新后的预览首页
     */
    Map<String, Object> resegment(String token, JsonNode input);

    /**
     * 为已有文档创建重新分片预览；确认前不会产生新版本。
     *
     * @param documentId 已保存的知识文档标识
     * @param input 新的分片配置
     * @return 预览标识和重新分片结果的首页
     */
    Map<String, Object> rechunk(long documentId, JsonNode input);

    /**
     * 读取预览中带 PDF 文件头的原文件，供查看证据来源。
     *
     * @param token 当前租户的预览标识
     * @return PDF 文件的原始字节
     */
    byte[] source(String token);

    /**
     * 读取当前租户已有文件资源，同步解析并创建预览。
     *
     * @param input 资源标识及解析、分片配置
     * @return 预览标识和解析结果的首页
     */
    Map<String, Object> resource(JsonNode input);

    /**
     * 确认预览并创建文档或重新分片草稿；相同预览重复提交返回首次结果。
     *
     * @param token 当前租户的预览标识
     * @return 文档、版本和分片数量等提交结果
     */
    Map<String, Object> commit(String token);

    /**
     * 取消未提交的预览并释放缓存；解析中的任务在工作线程结束时清理。
     *
     * @param token 当前租户的预览标识
     */
    void cancel(String token);
}
