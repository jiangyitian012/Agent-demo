package com.aic4j.service.impl;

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

/** 预览仅在内存短暂缓存，限制任务数和文件字节，不占用 Docker 数据卷。 */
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

    public KnowledgeUploadPreviewServiceImpl(
            KnowledgeManagementService knowledge, KnowledgeResourceMapper resources) {
        this.knowledge = knowledge;
        this.resources = resources;
    }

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
                        new Runnable() {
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

    public Map<String, Object> poll(String token) {
        Job job = find(token);
        synchronized (job) {
            if (job.expired()) throw new IllegalArgumentException("预览已过期，请重新解析");
            if ("PENDING".equals(job.state) || "RUNNING".equals(job.state))
                return Map.of("pending", true);
            if ("FAILED".equals(job.state)) throw new IllegalArgumentException(job.error);
            if (!"READY".equals(job.state)) throw new IllegalArgumentException("预览不可用，请重新解析");
            Map<String, Object> result =
                    new LinkedHashMap<String, Object>(knowledge.previewPrepared(job.prepared));
            result.put("previewToken", job.token);
            result.put("contentBuffered", true);
            result.put("pending", false);
            return result;
        }
    }

    public Map<String, Object> commit(String token) {
        Job job = find(token);
        synchronized (job) {
            if (job.expired()) throw new IllegalArgumentException("预览已过期，请重新解析");
            if ("COMMITTED".equals(job.state)) return job.result;
            if (!"READY".equals(job.state)) throw new IllegalArgumentException("预览尚未完成或已取消");
            job.state = "COMMITTING";
            try {
                job.result = knowledge.commitPrepared(job.prepared);
                job.state = "COMMITTED";
                release(job);
                return job.result;
            } catch (RuntimeException error) {
                job.state = "READY";
                throw error;
            }
        }
    }

    public void cancel(String token) {
        Job job = find(token);
        synchronized (job) {
            if ("COMMITTED".equals(job.state)) return;
            job.cancelled = true;
            if (!"RUNNING".equals(job.state) && !"PENDING".equals(job.state)) remove(job);
        }
    }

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

    @PreDestroy
    public void stop() {
        worker.shutdownNow();
    }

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
            job.expires = LocalDateTime.now().plusMinutes(10);
            reserved += job.reserved;
            jobs.put(job.token, job);
            return job;
        }
    }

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

    private void release(Job job) {
        synchronized (jobs) {
            reserved -= job.reserved;
            job.reserved = 0;
            job.bytes = null;
            job.prepared = null;
        }
    }

    private void remove(Job job) {
        synchronized (jobs) {
            jobs.remove(job.token);
            release(job);
        }
    }

    private static final class Job {
        long tenantId;
        String token;
        String filename;
        String mime;
        String state = "PENDING";
        String error;
        boolean newResource;
        boolean cancelled;
        byte[] bytes;
        long reserved;
        LocalDateTime expires;
        Map<String, String> params;
        KnowledgePreparedUpload prepared;
        Map<String, Object> result;

        boolean expired() {
            return !expires.isAfter(LocalDateTime.now());
        }
    }
}
