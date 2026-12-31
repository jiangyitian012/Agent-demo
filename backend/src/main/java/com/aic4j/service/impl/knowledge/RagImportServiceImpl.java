package com.aic4j.service.impl.knowledge;

import com.aic4j.entity.Knowledge;
import com.aic4j.entity.Document;
import com.aic4j.entity.KnowledgeDocumentMeta;
import com.aic4j.entity.KnowledgeResource;
import com.aic4j.entity.KnowledgeSettings;
import com.aic4j.entity.KnowledgeTask;
import com.aic4j.entity.KnowledgeVersion;
import com.aic4j.entity.RagImportJob;
import com.aic4j.entity.RagImportTarget;
import com.aic4j.mapper.DocumentMapper;
import com.aic4j.mapper.KnowledgeDocumentMetaMapper;
import com.aic4j.mapper.KnowledgeMapper;
import com.aic4j.mapper.KnowledgeResourceMapper;
import com.aic4j.mapper.KnowledgeSettingsMapper;
import com.aic4j.mapper.KnowledgeTaskMapper;
import com.aic4j.mapper.KnowledgeVersionMapper;
import com.aic4j.mapper.RagImportJobMapper;
import com.aic4j.mapper.RagImportTargetMapper;
import com.aic4j.model.KnowledgeChunkDraft;
import com.aic4j.model.KnowledgePreparedUpload;
import com.aic4j.model.RagStructuredTable;
import com.aic4j.security.TenantContext;
import com.aic4j.service.RagImportService;
import com.aic4j.service.RagTableService;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.multipart.MultipartFile;

/**
 * 自动导入任务服务：先持久化原文件，再在后台解析工作簿、保存草稿并准备向量索引。
 *
 * <p>支持 Excel、PDF、Word 和纯文本自动解析；OCR 及复杂表格附带明确质量提示。
 * 后台任务在租约保护下运行，草稿、表格和索引任务在同一数据库事务内创建。
 */
@Service
public class RagImportServiceImpl implements RagImportService {
    private static final Logger LOG = LoggerFactory.getLogger(RagImportServiceImpl.class);
    private static final int MAX_FILE_BYTES = 32 * 1024 * 1024;
    private final RagImportJobMapper jobs;
    private final RagImportTargetMapper targets;
    private final DocumentMapper sourceDocuments;
    private final KnowledgeDocumentMetaMapper metadata;
    private final KnowledgeMapper knowledge;
    private final KnowledgeSettingsMapper settings;
    private final KnowledgeResourceMapper resources;
    private final KnowledgeVersionMapper versions;
    private final KnowledgeTaskMapper indexTasks;
    private final RagImportProgress progress;
    private final RagSpreadsheetChunker chunker;
    private final RagPdfParser pdf;
    private final RagDocumentParser textDocuments;
    private final RagTableService tables;
    private final KnowledgeManagementServiceImpl documents;
    private final TransactionTemplate transactions;

    /**
     * 注入任务、知识库、资源、表格、文档及事务组件。
     *
     * @param jobs 持久化导入任务数据访问接口
     * @param targets 旧文档新版本导入目标数据访问接口
     * @param sourceDocuments 现有文档数据访问接口
     * @param metadata 现有文档发布状态访问接口
     * @param knowledge 知识库数据访问接口
     * @param settings 知识库检索配置访问接口
     * @param resources 原始文件资源访问接口
     * @param versions 文档版本访问接口
     * @param indexTasks 向量索引任务访问接口
     * @param chunker 工作簿结构化分片组件
     * @param pdf 独立类加载器中的本地 PDF 解析器
     * @param textDocuments 文本及 Word 文档解析器
     * @param tables 结构化表格服务
     * @param documents 现有文档与向量索引服务
     * @param progress 解析及识别任务的租约与断点服务
     * @param transactionManager 数据库事务管理器
     */
    public RagImportServiceImpl(RagImportJobMapper jobs, RagImportTargetMapper targets,
            DocumentMapper sourceDocuments, KnowledgeDocumentMetaMapper metadata, KnowledgeMapper knowledge,
            KnowledgeSettingsMapper settings, KnowledgeResourceMapper resources,
            KnowledgeVersionMapper versions, KnowledgeTaskMapper indexTasks, RagSpreadsheetChunker chunker, RagPdfParser pdf, RagDocumentParser textDocuments,
            RagTableService tables, KnowledgeManagementServiceImpl documents,
            PlatformTransactionManager transactionManager, RagImportProgress progress) {
        this.progress = progress;
        this.jobs = jobs;
        this.targets = targets;
        this.sourceDocuments = sourceDocuments;
        this.metadata = metadata;
        this.knowledge = knowledge;
        this.settings = settings;
        this.resources = resources;
        this.versions = versions;
        this.indexTasks = indexTasks;
        this.chunker = chunker;
        this.pdf = pdf;
        this.textDocuments = textDocuments;
        this.tables = tables;
        this.documents = documents;
        this.transactions = new TransactionTemplate(transactionManager);
    }

    /**
     * 保存原始文件并创建独立任务。相同幂等键和相同文件重复提交时返回原任务。
     *
     * @param knowledgeId 目标知识库标识
     * @param requestKey 请求幂等键
     * @param file 待导入的 PDF、Word、Excel、图片或文本文件
     * @return 包含任务 ID 和当前状态的摘要
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> create(long knowledgeId, String requestKey, MultipartFile file) {
        return create(knowledgeId, null, requestKey, file);
    }

    /**
     * 创建文档导入任务；指定已有文档时记录当前发布版本，后续使用乐观校验。
     *
     * @param knowledgeId 目标知识库标识
     * @param documentId 已有文档标识；NULL 表示创建新文档
     * @param requestKey 客户端生成的幂等标识
     * @param file 原始文件
     * @return 新任务或已存在的相同任务摘要
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> create(long knowledgeId, Long documentId, String requestKey, MultipartFile file) {
        if (file == null || file.isEmpty() || file.getSize() > MAX_FILE_BYTES)
            throw new IllegalArgumentException("文件为空或超过 32 MB");
        byte[] bytes;
        try {
            bytes = file.getBytes();
        } catch (IOException error) {
            throw new IllegalArgumentException("读取上传文件失败", error);
        }
        KnowledgeResource resource = new KnowledgeResource();
        resource.originalName = file.getOriginalFilename();
        resource.mimeType = file.getContentType();
        resource.content = bytes;
        return enqueue(knowledgeId, documentId, requestKey, resource);
    }

    /**
     * 读取现有资源时重新校验租户归属、扩展名和文件内容，拒绝客户端指定路径。
     *
     * @param knowledgeId 当前知识库
     * @param documentId 新版本所属文档，可为空
     * @param requestKey 导入幂等标识
     * @param resourceId 已经持久化的文件资源
     * @return 新任务或已存在任务
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> fromResource(long knowledgeId, Long documentId, String requestKey, long resourceId) {
        TenantContext.require();
        KnowledgeResource resource = resources.selectById(resourceId);
        if (resource == null || resource.content == null) throw new IllegalArgumentException("原始文件不存在");
        return enqueue(knowledgeId, documentId, requestKey, resource);
    }

    /**
     * 从已下线版本找回原始文件。只建新的草稿，禁止直接把历史索引切换为线上索引。
     *
     * @param versionId 待恢复的历史版本
     * @param requestKey 前端操作标识
     * @return 需要重新建索引和发布的任务
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> restore(long versionId, String requestKey) {
        TenantContext.require();
        KnowledgeVersion source = versions.selectById(versionId);
        if (source == null || !"OFFLINE".equals(source.publishStatus))
            throw new IllegalArgumentException("仅可恢复已下线的历史版本");
        RagImportJob original = jobs.selectOne(new QueryWrapper<RagImportJob>()
                .eq("version_id", versionId).eq("knowledge_id", source.knowledgeId));
        if (original == null) throw new IllegalArgumentException("该历史版本没有自动导入原件，请重新上传");
        return fromResource(source.knowledgeId, source.documentId, requestKey, original.resourceId);
    }

    /**
     * 三种导入入口共用同一套文件检查和并发基线。仅当文件是新上传时才创建资源。
     *
     * @param knowledgeId 目标知识库标识
     * @param documentId 需保留当前版本的文档，新增时为空
     * @param requestKey 请求去重标识
     * @param resource 上传文件或从租户范围内加载的资源
     * @return 可供轮询的任务摘要
     */
    private Map<String, Object> enqueue(long knowledgeId, Long documentId, String requestKey, KnowledgeResource resource) {
        byte[] bytes = resource.content;
        String filename = resource.originalName;
        long tenantId = TenantContext.require();
        Knowledge target = knowledge.selectById(knowledgeId);
        if (target == null) throw new IllegalArgumentException("目标知识库不存在");
        KnowledgeSettings setting = settings.selectById(knowledgeId);
        if (setting == null || setting.embeddingModelId == null)
            throw new IllegalArgumentException("请先为知识库配置向量模型");
        if (requestKey == null || !requestKey.matches("[A-Za-z0-9_-]{8,80}"))
            throw new IllegalArgumentException("导入请求标识无效");
        if (filename == null || filename.isBlank() || filename.length() > 255
                || filename.contains("/") || filename.contains("\\") || filename.matches(".*[\\p{Cntrl}].*"))
            throw new IllegalArgumentException("文件名无效");
        String lower = filename.toLowerCase(Locale.ROOT);
        if (!lower.endsWith(".csv") && !lower.endsWith(".xls") && !lower.endsWith(".xlsx") && !lower.endsWith(".pdf")
                && !lower.endsWith(".doc") && !lower.endsWith(".docx")
                && !lower.endsWith(".txt") && !lower.endsWith(".md") && !lower.endsWith(".png")
                && !lower.endsWith(".jpg") && !lower.endsWith(".jpeg"))
            throw new IllegalArgumentException("支持 PDF、Word、Excel、CSV、TXT、Markdown、PNG 和 JPEG 文件");
        if (bytes.length == 0 || bytes.length > MAX_FILE_BYTES) throw new IllegalArgumentException("文件大小无效");
        boolean zip = bytes.length >= 4 && bytes[0] == 0x50 && bytes[1] == 0x4b;
        boolean ole = bytes.length >= 4 && (bytes[0] & 0xff) == 0xd0 && (bytes[1] & 0xff) == 0xcf;
        boolean pdfFile = bytes.length >= 5 && bytes[0] == '%' && bytes[1] == 'P'
                && bytes[2] == 'D' && bytes[3] == 'F' && bytes[4] == '-';
        boolean pngFile = bytes.length >= 8 && (bytes[0] & 0xff) == 0x89 && bytes[1] == 'P'
                && bytes[2] == 'N' && bytes[3] == 'G' && bytes[4] == 13 && bytes[5] == 10
                && bytes[6] == 26 && bytes[7] == 10;
        boolean jpegFile = bytes.length >= 3 && (bytes[0] & 0xff) == 0xff
                && (bytes[1] & 0xff) == 0xd8 && (bytes[2] & 0xff) == 0xff;
        boolean textual = lower.endsWith(".txt") || lower.endsWith(".md") || lower.endsWith(".csv");
        if (textual && (zip || ole || pdfFile || pngFile || jpegFile))
            throw new IllegalArgumentException("文件内容与文本格式不一致");
        if (((lower.endsWith(".xlsx") || lower.endsWith(".docx")) && !zip)
                || ((lower.endsWith(".xls") || lower.endsWith(".doc")) && !ole)
                || (lower.endsWith(".pdf") && !pdfFile) || (lower.endsWith(".png") && !pngFile)
                || ((lower.endsWith(".jpg") || lower.endsWith(".jpeg")) && !jpegFile))
            throw new IllegalArgumentException("文件内容与扩展名不一致");
        RagImportJob previous = jobs.selectOne(new QueryWrapper<RagImportJob>()
                .eq("knowledge_id", knowledgeId).eq("request_key", requestKey));
        if (previous != null) {
            KnowledgeResource old = resources.selectById(previous.resourceId);
            RagImportTarget oldTarget = targets.selectById(previous.id);
            Long oldDocumentId = oldTarget == null ? null : oldTarget.documentId;
            if (old == null || !filename.equals(old.originalName) || !java.util.Objects.equals(oldDocumentId, documentId) || !Arrays.equals(old.content, bytes))
                throw new IllegalArgumentException("请求标识已用于其他文件");
            return view(previous);
        }
        KnowledgeDocumentMeta original = null;
        if (documentId != null) {
            if (documentId <= 0) throw new IllegalArgumentException("目标文档标识无效");
            Document document = sourceDocuments.selectById(documentId);
            original = metadata.selectOne(new QueryWrapper<KnowledgeDocumentMeta>().eq("id", documentId).last("FOR UPDATE"));
            if (document == null || !Long.valueOf(knowledgeId).equals(document.knowledgeId) || original == null)
                throw new IllegalArgumentException("目标文档不存在或不属于当前知识库");
        }
        if (resource.id == null) {
            resource.fileSize = (long) bytes.length;
            resource.createdAt = LocalDateTime.now();
            resources.insert(resource);
        }
        RagImportJob job = new RagImportJob();
        job.tenantId = tenantId;
        job.knowledgeId = knowledgeId;
        job.resourceId = resource.id;
        job.title = filename.length() > 200 ? filename.substring(0, 200) : filename;
        job.requestKey = requestKey;
        job.status = "QUEUED";
        job.stage = "PARSE";
        job.leaseToken = "";
        job.retryCount = 0;
        job.lastError = "";
        job.warningText = "";
        job.createdAt = LocalDateTime.now();
        job.updatedAt = job.createdAt;
        jobs.insert(job);
        if (documentId != null) {
            RagImportTarget targetVersion = new RagImportTarget();
            targetVersion.jobId = job.id;
            targetVersion.tenantId = tenantId;
            targetVersion.knowledgeId = knowledgeId;
            targetVersion.documentId = documentId;
            targetVersion.expectedVersionId = original.currentVersionId;
            targets.insert(targetVersion);
        }
        return view(job);
    }

    /**
     * 查询当前租户知识库最近的导入任务，不返回源文件或敏感数据。
     *
     * @param knowledgeId 当前租户的知识库标识
     * @return 最近任务的状态摘要
     */
    public List<Map<String, Object>> list(long knowledgeId) {
        return list(knowledgeId, null);
    }

    /**
     * 查询整个知识库或指定已有文档最近的自动导入任务。
     *
     * @param knowledgeId 当前租户可访问的知识库标识
     * @param documentId 可选的目标文档标识
     * @return 最近任务状态；不返回原始文件和密钥
     */
    public List<Map<String, Object>> list(long knowledgeId, Long documentId) {
        if (knowledge.selectById(knowledgeId) == null) throw new IllegalArgumentException("目标知识库不存在");
        QueryWrapper<RagImportJob> query = new QueryWrapper<RagImportJob>().eq("knowledge_id", knowledgeId);
        if (documentId != null) {
            Document document = sourceDocuments.selectById(documentId);
            if (document == null || !Long.valueOf(knowledgeId).equals(document.knowledgeId))
                throw new IllegalArgumentException("目标文档不存在或不属于当前知识库");
            List<Long> identifiers = new java.util.ArrayList<Long>();
            for (RagImportTarget item : targets.selectList(new QueryWrapper<RagImportTarget>()
                    .eq("knowledge_id", knowledgeId).eq("document_id", documentId).orderByDesc("job_id").last("LIMIT 10")))
                identifiers.add(item.jobId);
            if (identifiers.isEmpty()) return List.of();
            query.in("id", identifiers);
        }
        List<Map<String, Object>> result = new java.util.ArrayList<Map<String, Object>>();
        for (RagImportJob job : jobs.selectList(query.orderByDesc("id").last("LIMIT 10"))) {
            result.add(view(job));
        }
        return result;
    }

    /**
     * 获取当前租户的任务摘要，不返回源文件和敏感内容。
     *
     * @param jobId 当前租户的任务标识
     * @return 任务、阶段、版本和错误摘要
     */
    public Map<String, Object> status(long jobId) {
        RagImportJob job = jobs.selectById(jobId);
        if (job == null) throw new IllegalArgumentException("导入任务不存在");
        return view(job);
    }

    /**
     * 重试失败的当前租户任务；若草稿已创建，只恢复其隔离的索引任务。
     *
     * <p>锁定任务后验证草稿及索引归属，防止并发重试重复创建版本，
     * 整个过程不会修改已有的已发布版本。
     *
     * @param jobId 当前租户的导入任务标识
     * @return 重新进入队列或索引阶段的任务摘要
     */
    @Transactional(rollbackFor = Exception.class)
    public Map<String, Object> retry(long jobId) {
        TenantContext.require();
        RagImportJob job = jobs.selectOne(new QueryWrapper<RagImportJob>().eq("id", jobId).last("FOR UPDATE"));
        if (job == null) throw new IllegalArgumentException("导入任务不存在");
        if (!"FAILED".equals(job.status)) throw new IllegalArgumentException("只有失败的任务可以重试");
        if (job.versionId == null) {
            if (resources.selectById(job.resourceId) == null) throw new IllegalStateException("原始文件不存在，无法重试");
            job.status = "QUEUED";
            job.stage = "PARSE";
            job.retryCount = 0;
        } else {
            KnowledgeVersion version = versions.selectById(job.versionId);
            if (version == null || !job.knowledgeId.equals(version.knowledgeId)
                    || !"DRAFT".equals(version.publishStatus))
                throw new IllegalStateException("原草稿不存在或状态已改变，不能重试索引");
            KnowledgeTask task = indexTasks.selectOne(new QueryWrapper<KnowledgeTask>()
                    .eq("version_id", version.id).eq("task_type", "UPSERT_DRAFT_VECTOR")
                    .eq("status", "QUARANTINED").last("FOR UPDATE"));
            if (task == null || !job.knowledgeId.equals(task.knowledgeId))
                throw new IllegalStateException("没有可重试的草稿索引任务");
            documents.replay(job.knowledgeId, task.id);
            version.vectorStatus = "PENDING";
            version.updatedAt = LocalDateTime.now();
            versions.updateById(version);
            job.status = "INDEXING";
            job.stage = "INDEX";
        }
        job.lastError = "";
        job.leaseToken = "";
        job.updatedAt = LocalDateTime.now();
        jobs.updateById(job);
        return view(job);
    }

    /**
     * 恢复租约过期任务、同步索引状态，并领取一个等待中的任务。
     * 必须由调度器预先设置可信租户上下文。
     */
    public void processTasks() {
        TenantContext.require();
        LocalDateTime now = LocalDateTime.now();
        // 只恢复少量到期任务并逐个按主键条件更新，避免每轮扫描更新整个租户任务集。
        for (RagImportJob expired : jobs.selectList(new QueryWrapper<RagImportJob>()
                .eq("status", "PROCESSING").lt("lease_until", now).orderByAsc("id").last("LIMIT 10"))) {
            UpdateWrapper<RagImportJob> update = new UpdateWrapper<RagImportJob>().eq("id", expired.id)
                    .eq("status", "PROCESSING").lt("lease_until", now)
                    .set("updated_at", now);
            if (expired.retryCount != null && expired.retryCount >= 2) {
                update.set("status", "FAILED").set("last_error", "任务多次中断，请重试或重新上传");
            } else {
                update.set("status", "QUEUED").set("lease_token", "").set("lease_until", null)
                        .setSql("retry_count = retry_count + 1");
            }
            jobs.update(null, update);
        }
        reconcileIndexes();
        List<RagImportJob> waiting = jobs.selectList(new QueryWrapper<RagImportJob>()
                .eq("status", "QUEUED").orderByAsc("id").last("LIMIT 1"));
        if (waiting.isEmpty()) return;
        RagImportJob job = waiting.get(0);
        String token = UUID.randomUUID().toString();
        int changed = jobs.update(null, new UpdateWrapper<RagImportJob>().eq("id", job.id)
                .eq("status", "QUEUED").set("status", "PROCESSING").set("lease_token", token)
                .set("lease_until", now.plusMinutes(10)).set("updated_at", now));
        if (changed != 1) return;
        progress.begin(job.id, token);
        try {
            process(job.id, token);
        } finally {
            progress.end();
        }
    }

    /**
     * 解析前保留临时文件与堆余量。只检查当前进程及本地临时分区，不触碰数据库和容器卷。
     * <p>开启任务需至少 512 MiB 临时空间，已使用堆距 JVM 上限至少 192 MiB。
     * 这是启动门槛，实际解压、页数、行数和单元格仍由各解析器独立限制。
     *
     * @throws IOException 无法读取临时目录空间时停止当前任务
     */
    private void ensureCapacity() throws IOException {
        var temp = java.nio.file.Path.of(System.getProperty("java.io.tmpdir"));
        if (java.nio.file.Files.getFileStore(temp).getUsableSpace() < 512L * 1024 * 1024)
            throw new IllegalArgumentException("临时目录可用空间不足 512 MiB，请释放空间后重试");
        Runtime runtime = Runtime.getRuntime();
        long headroom = runtime.maxMemory() - runtime.totalMemory() + runtime.freeMemory();
        if (headroom < 192L * 1024 * 1024) throw new IllegalArgumentException("解析内存余量不足，请稍后重试");
    }

    /**
     * 解析已保存的工作簿，并在租约仍有效时原子创建草稿、表格和草稿索引任务。
     *
     * @param jobId 当前租户的导入任务标识
     * @param token 本次领取任务的租约标识
     */
    private void process(final long jobId, final String token) {
        try {
            RagImportJob job = jobs.selectById(jobId);
            if (job == null) throw new IllegalStateException("导入任务不存在");
            // 压力测试中压缩文件可能在解析时膨胀数百 MiB，先检查临时分区与进程余量。
            ensureCapacity();
            KnowledgeResource source = resources.selectById(job.resourceId);
            if (source == null || source.content == null) throw new IllegalStateException("原始文件不存在");
            boolean spreadsheet = source.originalName.toLowerCase(Locale.ROOT).endsWith(".xls")
                    || source.originalName.toLowerCase(Locale.ROOT).endsWith(".xlsx");
            List<KnowledgeChunkDraft> parts;
            List<RagStructuredTable> structured = List.of();
            String warning;
            if (spreadsheet) {
                parts = chunker.split(new ByteArrayInputStream(source.content));
                warning = "";
                for (KnowledgeChunkDraft part : parts) {
                    if (part.needsReview()) {
                        warning = "表格存在公式、合并区域或字段不确定，相关精确统计不可用。";
                        break;
                    }
                }
            } else if (source.originalName.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
                RagPdfParser.PdfResult parsed = pdf.parse(source.content);
                structured = parsed.tables();
                parts = parsed.chunks();
                warning = String.join(" ", parsed.warnings());
            } else {
                RagDocumentParser.Result parsed = textDocuments.parse(source.content, source.originalName);
                parts = parsed.chunks();
                warning = String.join(" ", parsed.warnings());
                structured = parsed.tables();
            }
            progress.heartbeat("VERIFY");
            if (parts.isEmpty()) throw new IllegalArgumentException("没有可用的文档内容");
            if (parts.size() > 100000) throw new IllegalArgumentException("分片超过十万条，文件未发布");
            final String savedWarning = warning;
            final List<RagStructuredTable> savedTables = structured;
            Map<String, String> params = new LinkedHashMap<String, String>();
            params.put("knowledgeId", String.valueOf(job.knowledgeId));
            params.put("title", job.title);
            params.put("resourceId", String.valueOf(source.id));
            params.put("chunkStrategy", "AUTO");
            // 原始工作簿和各行正文有独立存储，避免把整个大表重新拼接到单个数据库字段。
            KnowledgePreparedUpload prepared = new KnowledgePreparedUpload(source.originalName, source.mimeType,
                    source.content, false, params, "文档原始内容保存在文件资源和结构化分片中。", parts);
            transactions.execute(new TransactionCallback<Void>() {
                /**
                 * 锁定任务并重新检查租约，再一次性保存所有草稿数据。
                 *
                 * @param status 当前数据库事务状态
                 * @return 本事务没有返回值
                 */
                public Void doInTransaction(org.springframework.transaction.TransactionStatus status) {
                    RagImportJob locked = jobs.selectOne(new QueryWrapper<RagImportJob>()
                            .eq("id", jobId).last("FOR UPDATE"));
                    if (locked == null || !"PROCESSING".equals(locked.status)
                            || !token.equals(locked.leaseToken)
                            || locked.leaseUntil == null || locked.leaseUntil.isBefore(LocalDateTime.now()))
                        throw new IllegalStateException("导入任务租约已失效");
                    RagImportTarget targetVersion = targets.selectById(jobId);
                    Map<String, Object> result = targetVersion == null ? documents.commitPrepared(prepared)
                            : documents.commitPreparedForDocument(prepared, targetVersion.documentId,
                                    targetVersion.expectedVersionId);
                    Object rawVersion = result.get("version");
                    if (!(rawVersion instanceof Map<?, ?>)) throw new IllegalStateException("草稿版本创建失败");
                    Object identifier = ((Map<?, ?>) rawVersion).get("versionId");
                    if (!(identifier instanceof Number)) throw new IllegalStateException("草稿版本标识无效");
                    long versionId = ((Number) identifier).longValue();
                    if (targetVersion != null) {
                        targetVersion.draftVersionId = versionId;
                        targets.updateById(targetVersion);
                    }
                    if (spreadsheet) tables.importSpreadsheet(versionId, new ByteArrayInputStream(source.content));
                    else if (!savedTables.isEmpty()) tables.importStructured(versionId, savedTables);
                    documents.prepareDraftIndex(versionId);
                    progress.complete(jobId);
                    locked.versionId = versionId;
                    locked.warningText = savedWarning;
                    locked.status = "INDEXING";
                    locked.stage = "INDEX";
                    locked.leaseToken = "";
                    locked.leaseUntil = null;
                    locked.updatedAt = LocalDateTime.now();
                    jobs.updateById(locked);
                    return null;
                }
            });
        } catch (Exception error) {
            LOG.warn("RAG 导入任务失败：jobId={}, errorType={}", jobId, error.getClass().getSimpleName());
            String description = "文件解析或草稿索引准备失败，请检查文件和模型配置";
            if (error instanceof IllegalArgumentException && error.getMessage() != null
                    && error.getMessage().length() <= 150) description = error.getMessage();
            if (error instanceof IOException && error.getMessage() != null
                    && error.getMessage().startsWith("本地 PDF 解析 SDK")) description = error.getMessage();
            jobs.update(null, new UpdateWrapper<RagImportJob>().eq("id", jobId)
                    .eq("status", "PROCESSING").eq("lease_token", token)
                    .set("status", "FAILED").set("last_error", description)
                    .set("updated_at", LocalDateTime.now()));
        }
    }

    /** 根据真实向量任务状态更新导入任务，不自动发布草稿。 */
    private void reconcileIndexes() {
        for (RagImportJob job : jobs.selectList(new QueryWrapper<RagImportJob>()
                .eq("status", "INDEXING").orderByAsc("id").last("LIMIT 10"))) {
            KnowledgeVersion version = job.versionId == null ? null : versions.selectById(job.versionId);
            if (version == null || "FAILED".equals(version.vectorStatus)) {
                job.status = "FAILED";
                job.lastError = "向量索引失败，请检查模型和向量服务";
            } else if (("INDEXED".equals(version.vectorStatus) && "DRAFT".equals(version.publishStatus))
                    || "PUBLISHED".equals(version.publishStatus) || "OFFLINE".equals(version.publishStatus)) {
                job.status = job.warningText == null || job.warningText.isBlank() ? "READY" : "READY_WITH_WARNING";
                job.stage = "DONE";
            } else continue;
            // 防止其他线程已经重试或修改任务后，使用旧快照覆盖新状态。
            jobs.update(null, new UpdateWrapper<RagImportJob>().eq("id", job.id).eq("status", "INDEXING")
                    .set("status", job.status).set("stage", job.stage).set("last_error", job.lastError)
                    .set("updated_at", LocalDateTime.now()));
        }
    }

    /**
     * 构造不含文件内容和租约标识的任务状态。
     *
     * @param job 当前租户的导入任务
     * @return 面向后台界面的任务摘要
     */
    private Map<String, Object> view(RagImportJob job) {
        Map<String, Object> result = new LinkedHashMap<String, Object>();
        result.put("jobId", job.id);
        result.put("retryCount", job.retryCount);
        result.put("updatedAt", job.updatedAt);
        result.put("parserVersion", "rag-auto-v2");
        result.put("errorCode", !"FAILED".equals(job.status) ? "" : "INDEX".equals(job.stage) ? "INDEX_FAILED" : "PARSE_FAILED");
        result.put("knowledgeId", job.knowledgeId);
        RagImportTarget targetVersion = targets.selectById(job.id);
        result.put("documentId", targetVersion == null ? null : targetVersion.documentId);
        result.put("versionId", job.versionId);
        result.put("title", job.title);
        result.put("status", job.status);
        result.put("stage", job.stage);
        if (job.versionId != null) {
            KnowledgeVersion version = versions.selectById(job.versionId);
            if (version != null) result.put("publishStatus", version.publishStatus);
            KnowledgeTask index = indexTasks.selectOne(new QueryWrapper<KnowledgeTask>()
                    .eq("version_id", job.versionId).eq("task_type", "UPSERT_DRAFT_VECTOR")
                    .orderByDesc("id").last("LIMIT 1"));
            if (index != null) {
                result.put("processed", index.done);
                result.put("total", index.total);
            }
        }
        result.put("lastError", job.lastError);
        result.put("warningText", job.warningText);
        return result;
    }
}
