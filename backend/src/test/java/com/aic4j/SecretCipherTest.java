package com.aic4j;

import static org.junit.jupiter.api.Assertions.*;

import com.aic4j.security.SecretCipher;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclFileAttributeView;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 验证密钥密文与主密钥持久化行为。 */
class SecretCipherTest {
    @TempDir Path temporaryDirectory;

    /**
     * 验证配置保持一致时，加密保存的值在重新创建组件后仍可读取。
     * @throws Exception 测试准备或被测方法执行失败时交由测试框架报告。
     */
    @Test
    void encryptedValueCanBeReadAfterRestart() throws Exception {
        Path keyFile = temporaryDirectory.resolve("master.key");
        SecretCipher first = new SecretCipher(keyFile.toString());
        AclFileAttributeView acl = Files.getFileAttributeView(keyFile, AclFileAttributeView.class);
        if (acl != null) {
            for (AclEntry entry : acl.getAcl()) {
                String principal = entry.principal().getName().toLowerCase();
                assertFalse(
                        principal.endsWith("\\users")
                                || principal.endsWith("\\authenticated users"));
            }
        }
        String firstValue = first.encrypt("example-secret");
        String secondValue = first.encrypt("example-secret");
        assertNotEquals("example-secret", firstValue);
        assertNotEquals(firstValue, secondValue);
        SecretCipher restarted = new SecretCipher(keyFile.toString());
        assertEquals("example-secret", restarted.decrypt(firstValue));
        assertEquals("example-secret", restarted.decrypt(secondValue));
    }
}
