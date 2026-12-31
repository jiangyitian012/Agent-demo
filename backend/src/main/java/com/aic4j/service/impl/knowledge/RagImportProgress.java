package com.aic4j.service.impl.knowledge;

import com.aic4j.entity.RagImportJob;
import com.aic4j.entity.RagOcrCheckpoint;
import com.aic4j.mapper.RagImportJobMapper;
import com.aic4j.mapper.RagOcrCheckpointMapper;
import com.aic4j.security.TenantContext;
import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.HexFormat;
import org.springframework.stereotype.Component;

/**
 * 维护同步解析线程的任务租约，按图像内容保存耗时的本地 OCR 结果。
 * <p>只在同一租户、同一任务及同一处理器版本内恢复，不缓存未成功的结果。
 * 发布或索引失败均不需要重做已提交的解析工作，草稿落库时同步清除临时文本。
 */
@Component
public class RagImportProgress {
    private static final String ENGINE = "PP-OCRv4-render150-v1";
    private final ThreadLocal<Lease> context = new ThreadLocal<Lease>();
    private final RagImportJobMapper jobs;
    private final RagOcrCheckpointMapper checkpoints;

    /** 当前线程持有的任务标识与随机租约令牌。 */
    private record Lease(long id, String token) {}

    /** 注入导入任务和断点访问接口。 */
    public RagImportProgress(RagImportJobMapper jobs, RagOcrCheckpointMapper checkpoints) {
        this.jobs = jobs;
        this.checkpoints = checkpoints;
    }

    /** 调度器已经领取本任务，将租约绑定到当前线程。 */
    void begin(long id, String token) { context.set(new Lease(id, token)); }

    /** 必须在 finally 清除上下文，避免线程池复用造成任务交叉。 */
    void end() { context.remove(); }

    /**
     * 按当前租户、任务、状态与令牌续约。旧线程若已被接管不得再提交结果。
     *
     * @param stage PARSE 表示解析，OCR 表示图片识别，VERIFY 表示核对与写入
     */
    void heartbeat(String stage) {
        Lease lease = context.get();
        if (lease == null) return;
        LocalDateTime now = LocalDateTime.now();
        int changed = jobs.update(null, new UpdateWrapper<RagImportJob>().eq("id", lease.id)
                .eq("status", "PROCESSING").eq("lease_token", lease.token).gt("lease_until", now)
                .set("lease_until", now.plusMinutes(10)).set("updated_at", now).set("stage", stage));
        if (changed != 1) throw new IllegalStateException("导入任务已过期或被接管");
    }

    /**
     * 计算实际渲染图片的摘要作为断点键，独立调用解析器时不进行持久化。
     *
     * @param file 当前导入任务创建的本地图片
     * @return 内容摘要，非导入线程返回空字符串
     * @throws IOException 文件不可读
     */
    String key(Path file) throws IOException {
        if (context.get() == null) return "";
        heartbeat("OCR");
        try (InputStream stream = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] buffer = new byte[8192];
            int read;
            while ((read = stream.read(buffer)) != -1) digest.update(buffer, 0, read);
            return HexFormat.of().formatHex(digest.digest());
        } catch (java.security.NoSuchAlgorithmException error) {
            throw new IllegalStateException("无法生成图片摘要", error);
        }
    }

    /** 精确查找任务内可恢复的结果，null 表示尚未完成，空文本表示识别后未发现内容。 */
    String find(String hash) {
        if (hash.isEmpty()) return null;
        RagOcrCheckpoint saved = checkpoints.selectOne(new QueryWrapper<RagOcrCheckpoint>()
                .eq("job_id", context.get().id).eq("image_hash", hash).eq("engine_version", ENGINE));
        return saved == null ? null : saved.recognizedText;
    }

    /** 只有完整的单张识别成功后才写断点。保存前再次检查租约是否有效。 */
    void save(String hash, String text) {
        if (hash.isEmpty()) return;
        heartbeat("OCR");
        RagOcrCheckpoint row = new RagOcrCheckpoint();
        row.jobId = context.get().id;
        row.tenantId = TenantContext.require();
        row.imageHash = hash;
        row.engineVersion = ENGINE;
        row.recognizedText = text;
        row.createdAt = LocalDateTime.now();
        checkpoints.insert(row);
    }

    /** 清除已成功提交的当前任务临时文本，与草稿写入在同一事务中完成。 */
    void complete(long jobId) {
        checkpoints.delete(new QueryWrapper<RagOcrCheckpoint>().eq("job_id", jobId));
    }
}
