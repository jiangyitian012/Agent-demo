package com.aic4j.service.impl.tool;

import com.aic4j.service.impl.knowledge.AttachmentServiceImpl;

import static org.junit.jupiter.api.Assertions.*;

import java.net.InetAddress;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** 附件下载不能访问保留地址，长文件按问题提取相关内容。 */
class AttachmentSecurityTest {
    /**
     * 验证远程地址校验拒绝私网及特殊用途地址。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test void rejectsPrivateAndSpecialAddresses() throws Exception {
        for (String address : List.of("127.0.0.1", "10.0.0.1", "172.16.0.1", "192.168.1.1",
                "169.254.169.254", "100.64.0.1", "::1", "fc00::1", "2002:7f00:1::"))
            assertFalse(SafeRemoteClient.publicAddress(InetAddress.getByName(address)), address);
        assertTrue(SafeRemoteClient.publicAddress(InetAddress.getByName("8.8.8.8")));
    }

    /**
     * 验证附件处理检查图片类型，并从长文档提取相关片段。
     */
    @Test void checksImageTypeAndRetrievesRelevantLongDocumentExcerpt() {
        AttachmentServiceImpl service = new AttachmentServiceImpl(null);
        assertThrows(IllegalArgumentException.class, new Executable()
        {
            /**
             * 执行当前操作并返回处理结果。
             */
            public void execute() { service.resolve(List.of(), List.of("data:image/png;base64,SGVsbG8=")); }
        });
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 600; i++) text.append("这里是无关的章节内容。\n");
        text.append("最后的项目暗号是紫色风筝。");
        List<String> selected = service.context(List.of(text.toString()), "项目暗号是什么？");
        assertTrue(String.join("\n", selected).contains("紫色风筝"));
        assertTrue(selected.get(0).contains("部分摘录"));
    }
}
