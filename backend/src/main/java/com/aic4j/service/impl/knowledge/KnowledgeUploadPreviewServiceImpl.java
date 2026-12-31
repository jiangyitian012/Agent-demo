package com.aic4j.service.impl.knowledge;

import com.aic4j.entity.KnowledgeResource;
import com.aic4j.mapper.KnowledgeResourceMapper;
import com.aic4j.model.KnowledgePreparedUpload;
import com.aic4j.service.KnowledgeManagementService;
import com.aic4j.service.KnowledgeUploadPreviewService;
import com.aic4j.security.TenantContext;
import com.fasterxml.jackson.databind.JsonNode;
import jakarta.annotation.PreDestroy;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * 知识文件解析预览服务：在内存中暂存文件和分片草稿，并为每个预览维护状态与有效期。
 * 文件解析可在后台执行；查看、调整和提交必须使用当前租户对应的预览标识。
 */
@Service
public class KnowledgeUploadPreviewServiceImpl implements KnowledgeUploadPreviewService {
    private static final long MAX_FILE = 32L * 1024 * 1024;
    private static final long MAX_BUFFER = 64L * 1024 * 1024;
    private final KnowledgeManagementService knowledge;
    private final KnowledgeResourceMapper resources;
    private final Map<String, Job> jobs = new LinkedHashMap<String, Job>();
    private final ThreadPoolExecutor worker =
            new ThreadPoolExecutor(1, 1, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<Runnable>(4));
    private long reserved;

    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param knowledge 知识库文档、索引与召回管理服务。
     * @param resources 知识文件资源表，保存上传文件的名称、类型和原始内容对应的数据访问接口。
     */
    public KnowledgeUploadPreviewServiceImpl(
            KnowledgeManagementService knowledge, KnowledgeResourceMapper resources) {
        this.knowledge = knowledge;
        this.resources = resources;
    }

    /**
     * 接收上传文件并创建后台解析任务，单文件不能超过 32 MB。
     * 后台线程显式设置任务所属租户，处理结束后清除线程租户上下文。
     *
     * @param file 上传的非空知识文件
     * @param params 目标知识库、文档信息及解析分片参数
     * @return 包含 jobId 的任务信息，供调用方轮询
     * @throws IllegalArgumentException 文件为空、过大或读取失败时抛出
     * @throws IllegalStateException 预览容量已满或后台队列繁忙时抛出
     */
    public Map<String, Object> submit(MultipartFile file, Map<String, String> params) {
        if (file == null || file.isEmpty() || file.getSize() > MAX_FILE)
            throw new IllegalArgumentException("文件为空或超过 32MB");
        try {
            final Job job =
                    create(
                            file.getBytes(),
                            file.getOriginalFilename(),
                            file.getContentType(),
                            true,
                            params);
            try {
                worker.execute(
                        new Runnable()
                        {
                            /**
                             * 在任务所属租户上下文中解析文件，完成后清除该线程的租户信息。
                             */
                            public void run() {
                                TenantContext.set(job.tenantId);
                                try { prepare(job); } finally { TenantContext.clear(); }
                            }
                        });
            } catch (RuntimeException error) {
                remove(job);
                throw new IllegalStateException("解析任务繁忙，请稍后重试");
            }
            return Map.of("jobId", job.token);
        } catch (IOException error) {
            throw new IllegalArgumentException("读取上传文件失败");
        }
    }

    /**
     * 读取当前租户已有的文件资源，同步生成预览并返回第一页。
     *
     * @param input 包含 resourceId 和解析分片选项的 JSON 数据
     * @return 预览标识、解析状态和首页内容
     */
    public Map<String, Object> resource(JsonNode input) {
        KnowledgeResource resource = resources.selectById(input.path("resourceId").asLong());
        if (resource == null) throw new IllegalArgumentException("文件资源不存在");
        Map<String, String> params = new LinkedHashMap<String, String>();
        Iterator<Map.Entry<String, JsonNode>> fields = input.fields();
        while (fields.hasNext()) {
            Map.Entry<String, JsonNode> field = fields.next();
            if (field.getValue().isValueNode() && !field.getValue().isNull())
                params.put(field.getKey(), field.getValue().asText());
        }
        Job job = create(resource.content, resource.originalName, resource.mimeType, false, params);
        prepare(job);
        return poll(job.token);
    }

    /**
     * 为已有文档建立重新分片预览，并将准备好的结果标记为 READY。
     *
     * @param documentId 已保存的知识文档标识
     * @param input 新的分片选项
     * @return 重新分片预览的第一页和预览标识
     */
    public Map<String, Object> rechunk(long documentId, JsonNode input) {
        KnowledgePreparedUpload prepared = knowledge.prepareRechunk(documentId, input);
        Job job = create(prepared.bytes(), prepared.filename(), prepared.mimeType(), false, prepared.params());
        synchronized (job) {
            job.prepared = prepared;
            job.rechunk = true;
            job.state = "READY";
        }
        return page(job.token, 1);
    }

    /**
     * 查询后台解析状态；准备完成时返回第一页预览。
     *
     * @param token 当前租户的预览任务标识
     * @return 未完成时返回 pending=true，完成时返回预览内容和标识
     */
    public Map<String, Object> poll(String token) {
        return page(token, 1);
    }

    /**
     * 查看预览状态及指定起始位置的条目页面，并在可用时延长预览有效期。
     *
     * @param token 当前租户的预览标识
     * @param unitStart 条目起始序号，从 1 开始
     * @return 解析中状态或包含条目、分片样例和预览标识的页面
     * @throws IllegalArgumentException 预览过期、失败或状态不可用时抛出
     */
    public Map<String, Object> page(String token, int unitStart) {
        Job job = find(token);
        synchronized (job) {
            if (job.expired()) throw new IllegalArgumentException("预览已过期，请重新解析");
            if ("PENDING".equals(job.state) || "RUNNING".equals(job.state))
                return Map.of("pending", true);
            if ("FAILED".equals(job.state)) throw new IllegalArgumentException(job.error);
            if (!"READY".equals(job.state)) throw new IllegalArgumentException("预览不可用，请重新解析");
            job.expires = LocalDateTime.now().plusHours(2);
            Map<String, Object> result =
                    new LinkedHashMap<String, Object>(knowledge.previewPrepared(job.prepared, unitStart));
            result.put("previewToken", job.token);
            result.put("contentBuffered", true);
            result.put("pending", false);
            return result;
        }
    }

    /**
     * 对 READY 状态的预览应用人工调整，延长有效期并返回指定条目页面。
     *
     * @param token 当前租户的预览标识
     * @param input 包含调整动作及可选 unitStart 的请求数据
     * @return 调整后的条目预览
     */
    public Map<String, Object> adjust(String token, JsonNode input) {
        Job job = find(token);
        synchronized (job) {
            if (job.expired() || !"READY".equals(job.state)) throw new IllegalArgumentException("预览已过期或不可调整");
            job.expires = LocalDateTime.now().plusHours(2);
            job.prepared = knowledge.adjustPrepared(job.prepared, input);
            return page(token, input.path("unitStart").asInt(1));
        }
    }

    /**
     * 分页查看某个预览条目下实际用于检索的子片段。
     *
     * @param token 当前租户的预览标识
     * @param unitKey 预览条目的内部标识
     * @param start 子片段起始序号，从 1 开始
     * @return 子片段总数、起始序号和本页内容
     */
    public Map<String, Object> fragments(String token, String unitKey, int start) {
        Job job = find(token);
        synchronized (job) {
            if (job.expired() || !"READY".equals(job.state)) throw new IllegalArgumentException("预览已过期或不可查看");
            job.expires = LocalDateTime.now().plusHours(2);
            return knowledge.previewFragments(job.prepared, unitKey, start);
        }
    }

    /** 按租户和预览令牌读取分片，翻页不会改变原文或预览结果。
     * @param token 访问令牌文本。
     * @param start 起始位置。
     * @return 返回本次操作生成的结果字段映射。
     */
    public Map<String, Object> chunks(String token, int start) {
        Job job = find(token);
        synchronized (job) {
            if (job.expired() || !"READY".equals(job.state)) throw new IllegalArgumentException("预览已过期或不可查看");
            job.expires = LocalDateTime.now().plusHours(2);
            return knowledge.previewChunks(job.prepared, start);
        }
    }

    /**
     * 使用新选项重新切分现有预览的原始解析文本，并返回第一页。
     *
     * @param token 当前租户的预览标识
     * @param input 新的分片策略、长度、重叠量或预处理选项
     * @return 重新切分后的预览首页
     */
    public Map<String, Object> resegment(String token, JsonNode input) {
        Job job = find(token);
        synchronized (job) {
            if (job.expired() || !"READY".equals(job.state)) throw new IllegalArgumentException("预览已过期或不可调整");
            job.expires = LocalDateTime.now().plusHours(2);
            job.prepared = knowledge.resegmentPrepared(job.prepared, input);
            return page(token, 1);
        }
    }

    /**
     * 读取当前预览对应的 PDF 原文件，用于页面中查看来源。
     * 只接受带 PDF 文件头的原始字节；读取成功会延长预览有效期。
     *
     * @param token 当前租户的预览标识
     * @return PDF 文件原始字节
     * @throws IllegalArgumentException 预览不可用或没有 PDF 原文件时抛出
     */
    public byte[] source(String token) {
        Job job = find(token);
        synchronized (job) {
            if (job.expired() || !"READY".equals(job.state)) throw new IllegalArgumentException("预览已过期或不可用");
            byte[] bytes = job.prepared.bytes();
            if (bytes == null || bytes.length < 5 || bytes[0] != '%' || bytes[1] != 'P' || bytes[2] != 'D'
                    || bytes[3] != 'F' || bytes[4] != '-') throw new IllegalArgumentException("当前预览没有可查看的 PDF 原文件");
            job.expires = LocalDateTime.now().plusHours(2);
            return bytes;
        }
    }

    /**
     * 提交已准备的上传或重新分片结果；同一预览重复提交返回第一次结果。
     * 提交失败时恢复 READY 状态，使调用方可以修正问题后重试。
     *
     * @param token 当前租户的预览标识
     * @return 已提交的文档、草稿版本及分片数量
     */
    public Map<String, Object> commit(String token) {
        Job job = find(token);
        synchronized (job) {
            if (job.expired()) throw new IllegalArgumentException("预览已过期，请重新解析");
            // 使用任务内锁和 COMMITTED 状态保证同一预览不会重复创建版本。
            if ("COMMITTED".equals(job.state)) return job.result;
            if (!"READY".equals(job.state)) throw new IllegalArgumentException("预览尚未完成或已取消");
            job.state = "COMMITTING";
            try {
                job.result = job.rechunk ? knowledge.commitRechunkPrepared(job.prepared)
                        : knowledge.commitPrepared(job.prepared);
                job.state = "COMMITTED";
                release(job);
                return job.result;
            } catch (RuntimeException error) {
                job.state = "READY";
                throw error;
            }
        }
    }

    /**
     * 取消未提交的预览；正在解析的任务先标记取消，由工作线程结束时清理。
     *
     * @param token 当前租户的预览标识
     */
    public void cancel(String token) {
        Job job = find(token);
        synchronized (job) {
            if ("COMMITTED".equals(job.state)) return;
            job.cancelled = true;
            if (!"RUNNING".equals(job.state) && !"PENDING".equals(job.state)) remove(job);
        }
    }

    /**
     * 定期标记过期预览，清理未在运行或提交中的任务及其内存占用。
     */
    @Scheduled(fixedDelay = 60000)
    public void cleanExpired() {
        List<Job> snapshot;
        synchronized (jobs) {
            snapshot = new ArrayList<Job>(jobs.values());
        }
        for (Job job : snapshot)
            synchronized (job) {
                if (job.expired()) {
                    job.cancelled = true;
                    if (!"RUNNING".equals(job.state)
                            && !"PENDING".equals(job.state)
                            && !"COMMITTING".equals(job.state)) remove(job);
                }
            }
    }

    /**
     * 应用关闭时请求停止后台解析线程池。
     */
    @PreDestroy
    public void stop() {
        worker.shutdownNow();
    }

    /**
     * 为当前租户创建内存预览任务并预留文件缓冲空间。
     * 单文件上限 32 MB，最多四个占用缓冲的任务，总预留上限 64 MB；标识初始有效期为两小时。
     *
     * @param bytes 文件原始字节
     * @param filename 原始文件名
     * @param mime 文件媒体类型
     * @param newResource 提交时是否创建新的文件资源
     * @param params 目标库及解析分片配置
     * @return 保存租户、状态和缓冲信息的预览任务
     * @throws IllegalStateException 当前任务数或内存预留超过上限时抛出
     */
    private Job create(
            byte[] bytes,
            String filename,
            String mime,
            boolean newResource,
            Map<String, String> params) {
        if (bytes == null || bytes.length == 0 || bytes.length > MAX_FILE)
            throw new IllegalArgumentException("文件为空或超过 32MB");
        cleanExpired();
        synchronized (jobs) {
            int active = 0;
            for (Job item : jobs.values()) if (item.reserved > 0) active++;
            if (active >= 4 || reserved + bytes.length > MAX_BUFFER)
                throw new IllegalStateException("预览任务已满，请稍后重试");
            if (jobs.size() >= 200) {
                Iterator<Job> iterator = jobs.values().iterator();
                while (iterator.hasNext() && jobs.size() >= 200) {
                    Job old = iterator.next();
                    if (old.reserved == 0) iterator.remove();
                }
                if (jobs.size() >= 200) throw new IllegalStateException("预览任务已满，请稍后重试");
            }
            Job job = new Job();
            job.token = UUID.randomUUID().toString();
            job.tenantId = TenantContext.require();
            job.bytes = bytes;
            job.filename = filename;
            job.mime = mime;
            job.newResource = newResource;
            job.params = new LinkedHashMap<String, String>(params);
            job.reserved = bytes.length;
            job.expires = LocalDateTime.now().plusHours(2);
            reserved += job.reserved;
            jobs.put(job.token, job);
            return job;
        }
    }

    /**
     * 解析文件并生成分片草稿，按结果将任务置为 READY 或 FAILED。
     * 已取消或已过期的任务会被移除，失败时释放已预留的缓冲空间。
     *
     * @param job 当前预览任务
     */
    private void prepare(Job job) {
        synchronized (job) {
            if (job.cancelled || job.expired()) {
                remove(job);
                return;
            }
            job.state = "RUNNING";
        }
        try {
            KnowledgePreparedUpload prepared =
                    knowledge.prepareUpload(
                            job.bytes, job.filename, job.mime, job.newResource, job.params);
            synchronized (job) {
                if (job.cancelled || job.expired()) {
                    remove(job);
                    return;
                }
                job.prepared = prepared;
                job.state = "READY";
            }
        } catch (RuntimeException error) {
            synchronized (job) {
                job.error = error.getMessage() == null ? "文件解析失败" : error.getMessage();
                job.state = "FAILED";
                release(job);
            }
        }
    }

    /**
     * 按预览标识查找任务，并校验任务属于当前租户。
     *
     * @param token UUID 格式的预览标识
     * @return 当前租户可访问的预览任务
     * @throws IllegalArgumentException 标识无效、任务不存在或不属于当前租户时抛出
     */
    private Job find(String token) {
        if (token == null || !token.matches("[0-9a-f-]{36}"))
            throw new IllegalArgumentException("预览标识无效");
        synchronized (jobs) {
            Job job = jobs.get(token);
            if (job == null || job.tenantId != TenantContext.require())
                throw new IllegalArgumentException("预览不存在或已过期");
            return job;
        }
    }

    /**
     * 释放任务预留的文件缓冲字节，并清除文件和已解析草稿引用。
     *
     * @param job 要释放内存的预览任务
     */
    private void release(Job job) {
        synchronized (jobs) {
            reserved -= job.reserved;
            job.reserved = 0;
            job.bytes = null;
            job.prepared = null;
        }
    }

    /**
     * 从预览表中移除任务，并释放其预留内存。
     *
     * @param job 要移除的预览任务
     */
    private void remove(Job job) {
        synchronized (jobs) {
            jobs.remove(job.token);
            release(job);
        }
    }

    /**
     * 内存预览任务：记录所属租户、解析状态、文件缓冲、草稿、过期时间及最终提交结果。
     */
    private static final class Job {
        long tenantId;
        String token;
        String filename;
        String mime;
        String state = "PENDING";
        String error;
        boolean newResource;
        boolean rechunk;
        boolean cancelled;
        byte[] bytes;
        long reserved;
        LocalDateTime expires;
        Map<String, String> params;
        KnowledgePreparedUpload prepared;
        Map<String, Object> result;

        /**
         * 判断预览是否已经到达有效期。
         *
         * @return 到达或超过过期时间时为 true
         */
        boolean expired() {
            return !expires.isAfter(LocalDateTime.now());
        }
    }
}
