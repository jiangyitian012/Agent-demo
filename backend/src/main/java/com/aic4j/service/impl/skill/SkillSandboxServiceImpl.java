package com.aic4j.service.impl.skill;

import com.aic4j.service.SkillSandboxService;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/** 脚本只允许在独立、显式配置且支持 runsc 的沙箱引擎中运行，默认关闭。 */
@Service
public class SkillSandboxServiceImpl implements SkillSandboxService {
    private static final int OUTPUT_LIMIT = 16000;
    private static final Semaphore SLOTS = new Semaphore(2);
    @Value("${app.skills.sandbox.enabled:false}") private boolean enabled;
    @Value("${app.skills.sandbox.docker-host:}") private String host;
    @Value("${app.skills.sandbox.image:}") private String image;
    private final ObjectMapper json;
    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param json 处理 JSON 序列化和解析的工具。
     */
    public SkillSandboxServiceImpl(ObjectMapper json) { this.json = json; }

    /**
     * 执行Python处理并返回相应结果。
     * @param script 脚本文本值。
     * @param input 当前请求输入。
     * @return 返回处理后的Python文本或标识。
     */
    public String executePython(String script, String input) {
        if (!enabled || host == null || host.isBlank() || image == null || !image.matches("sha256:[0-9a-f]{64}"))
            throw new IllegalStateException("技能脚本沙箱未配置：需要独立引擎、runsc 运行时和已审核的镜像摘要");
        if (script == null || script.length() > 32000 || input == null || input.length() > 8000)
            throw new IllegalArgumentException("技能脚本或输入超过限制");
        if (!SLOTS.tryAcquire()) throw new IllegalStateException("技能沙箱繁忙，请稍后重试");
        String name = "aic4j-sandbox-" + UUID.randomUUID().toString().replace("-", "");
        Process process = null;
        try {
            verifyImage();
            List<String> command = new ArrayList<String>();
            for (String arg : List.of("docker", "run", "--rm", "-i", "--name", name,
                    "--pull=never", "--runtime=runsc", "--network=none", "--read-only", "--user=65534:65534",
                    "--pids-limit=32", "--memory=128m", "--cpus=0.5", "--cap-drop=ALL",
                    "--security-opt=no-new-privileges", "--tmpfs=/tmp:rw,noexec,nosuid,size=8m",
                    "--entrypoint=python", image, "-I", "-S", "-c",
                    "import sys,json;d=json.load(sys.stdin);exec(compile(d['script'],'<skill>','exec'),{'__name__':'__main__','SKILL_INPUT':d['input']})")) command.add(arg);
            ProcessBuilder builder = new ProcessBuilder(command).redirectErrorStream(true);
            builder.environment().put("DOCKER_HOST", host); builder.environment().remove("DOCKER_CONTEXT");
            process = builder.start();
            final Process running = process; final byte[] bytes = json.writeValueAsBytes(Map.of("script", script, "input", input));
            Thread writer = new Thread(new Runnable()
            {
                /**
                 * 执行当前操作并返回处理结果。
                 */
                public void run() { try (OutputStream stream = running.getOutputStream()) { stream.write(bytes); } catch (Exception ignored) {} }
            }, "aic4j-sandbox-input");
            BoundedOutput output = new BoundedOutput(process.getInputStream());
            Thread reader = new Thread(output, "aic4j-sandbox-output"); writer.setDaemon(true); reader.setDaemon(true);
            writer.start(); reader.start();
            if (!process.waitFor(20, TimeUnit.SECONDS)) throw new IllegalStateException("技能脚本执行超时");
            reader.join(2000);
            if (reader.isAlive()) throw new IllegalStateException("技能脚本输出尚未结束");
            if (output.truncated) throw new IllegalStateException("技能脚本输出超过限制");
            if (process.exitValue() != 0) throw new IllegalStateException("技能脚本执行失败，请检查沙箱配置和脚本");
            return output.text();
        } catch (InterruptedException error) {
            Thread.currentThread().interrupt(); throw new IllegalStateException("技能脚本执行已中断");
        } catch (IllegalStateException error) { throw error; }
        catch (Exception error) { throw new IllegalStateException("技能沙箱不可用，请检查隔离引擎配置"); }
        finally {
            if (process != null && process.isAlive()) { process.destroyForcibly(); cleanup(name); }
            SLOTS.release();
        }
    }

    /** 拒绝带匿名卷声明的镜像，防止技能运行时创建额外持久卷。
     * @throws Exception 数据处理、模型调用或外部依赖执行失败时抛出。
     */
    private void verifyImage() throws Exception {
        ProcessBuilder builder = new ProcessBuilder("docker", "image", "inspect", "--format", "{{json .Config.Volumes}}", image)
                .redirectErrorStream(true);
        builder.environment().put("DOCKER_HOST", host); builder.environment().remove("DOCKER_CONTEXT");
        Process inspect = builder.start();
        if (!inspect.waitFor(5, TimeUnit.SECONDS)) { inspect.destroyForcibly(); throw new IllegalStateException("技能沙箱镜像检查超时"); }
        byte[] bytes = inspect.getInputStream().readNBytes(1025);
        String volumes = new String(bytes, StandardCharsets.UTF_8).trim();
        if (inspect.exitValue() != 0 || bytes.length > 1024 || !("null".equals(volumes) || "{}".equals(volumes)))
            throw new IllegalStateException("技能沙箱镜像不可用或声明了持久卷");
    }

    /** 超时只清理由本次运行随机创建的容器，绝不操作其他容器或镜像。
     * @param name 对象名称。
     */
    private void cleanup(String name) {
        if (!name.matches("aic4j-sandbox-[0-9a-f]{32}")) return;
        try {
            ProcessBuilder builder = new ProcessBuilder("docker", "rm", "--force", name).redirectErrorStream(true);
            builder.environment().put("DOCKER_HOST", host); builder.environment().remove("DOCKER_CONTEXT");
            Process cleanup = builder.start();
            if (!cleanup.waitFor(5, TimeUnit.SECONDS)) cleanup.destroyForcibly();
        } catch (InterruptedException error) { Thread.currentThread().interrupt(); }
        catch (Exception ignored) { /* 沙箱引擎故障时交给独立引擎的过期清理策略处理。 */ }
    }

    /**
     * 后端数据或处理对象，负责承载限长输出相关信息。
     */
    private static class BoundedOutput implements Runnable {
        private final InputStream stream; private final ByteArrayOutputStream output = new ByteArrayOutputStream();
        private volatile boolean truncated;
        /**
         * 创建该组件实例并接收运行所需的依赖对象。
         * @param stream 本次处理使用的流对象。
         */
        BoundedOutput(InputStream stream) { this.stream = stream; }
        /**
         * 执行当前操作并返回处理结果。
         */
        public void run() {
            try (InputStream source = stream) {
                byte[] block = new byte[4096]; int count;
                while ((count = source.read(block)) != -1) {
                    int remaining = OUTPUT_LIMIT - output.size();
                    if (remaining > 0) output.write(block, 0, Math.min(remaining, count));
                    if (count > remaining) truncated = true;
                }
            } catch (Exception ignored) { truncated = true; }
        }
        /**
         * 处理文本相关数据，并返回处理结果。
         * @return 返回处理后的文本文本或标识。
         */
        String text() { return output.toString(StandardCharsets.UTF_8); }
    }
}
