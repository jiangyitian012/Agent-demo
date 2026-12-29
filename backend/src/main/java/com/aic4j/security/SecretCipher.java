package com.aic4j.security;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.AclEntry;
import java.nio.file.attribute.AclEntryPermission;
import java.nio.file.attribute.AclEntryType;
import java.nio.file.attribute.AclFileAttributeView;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.UserPrincipal;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.EnumSet;
import java.util.List;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** 用独立主密钥加密数据库中的模型密钥。请备份主密钥文件。 */
@Component
public class SecretCipher {
    private static final int NONCE_BYTES = 12;
    private final SecretKeySpec masterKey;
    private final SecureRandom random = new SecureRandom();

    /**
     * 创建该组件实例并接收运行所需的依赖对象。
     * @param filename filename文本值。
     * @throws IOException 文件或流读写失败时抛出。
     */
    public SecretCipher(@Value("${app.security.master-key-file}") String filename)
            throws IOException {
        Path path = Path.of(filename).toAbsolutePath().normalize();
        Files.createDirectories(path.getParent());
        if (!Files.exists(path)) {
            byte[] generated = new byte[32];
            random.nextBytes(generated);
            try {
                Files.createFile(path);
                try {
                    restrictAccess(path);
                    Files.writeString(
                            path,
                            Base64.getEncoder().encodeToString(generated),
                            StandardCharsets.US_ASCII,
                            StandardOpenOption.TRUNCATE_EXISTING);
                } catch (IOException error) {
                    Files.deleteIfExists(path);
                    throw error;
                }
            } catch (java.nio.file.FileAlreadyExistsException ignored) {
                // 另一个进程已创建密钥时，读取已有文件。
            }
        }
        byte[] bytes;
        try {
            bytes =
                    Base64.getDecoder()
                            .decode(Files.readString(path, StandardCharsets.US_ASCII).trim());
        } catch (IllegalArgumentException error) {
            throw new IOException("模型密钥主文件格式错误，请恢复原文件", error);
        }
        if (bytes.length != 32) throw new IOException("模型密钥主文件长度错误，请恢复原文件");
        masterKey = new SecretKeySpec(bytes, "AES");
    }

    /** 新建主密钥时限制文件权限，现有文件由部署方维护权限。 */
    /** 在写入敏感初始凭据前限制文件访问，仅允许文件所有者和系统账号。
     * @param path 请求路径。
     * @throws IOException 文件或流读写失败时抛出。
     */
    public static void restrictAccess(Path path) throws IOException {
        PosixFileAttributeView posix =
                Files.getFileAttributeView(path, PosixFileAttributeView.class);
        if (posix != null) {
            Files.setPosixFilePermissions(
                    path,
                    EnumSet.of(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
            return;
        }
        AclFileAttributeView acl = Files.getFileAttributeView(path, AclFileAttributeView.class);
        if (acl != null) {
            List<AclEntry> entries = new ArrayList<AclEntry>();
            UserPrincipal user =
                    path.getFileSystem()
                            .getUserPrincipalLookupService()
                            .lookupPrincipalByName(System.getProperty("user.name"));
            entries.add(fullControl(user));
            UserPrincipal owner = Files.getOwner(path);
            if (!owner.equals(user)) entries.add(fullControl(owner));
            try {
                UserPrincipal system =
                        path.getFileSystem()
                                .getUserPrincipalLookupService()
                                .lookupPrincipalByName("NT AUTHORITY\\SYSTEM");
                if (!system.equals(user) && !system.equals(owner)) entries.add(fullControl(system));
            } catch (java.nio.file.attribute.UserPrincipalNotFoundException ignored) {
                // 非 Windows 文件系统可能没有 SYSTEM 账户。
            }
            acl.setAcl(entries);
            return;
        }
        throw new IOException("无法限制敏感文件的访问权限");
    }

    /**
     * 处理完整控制相关数据，并返回处理结果。
     * @param principal 认证主体。
     * @return 返回本次处理得到的完整控制对象或结果。
     */
    private static AclEntry fullControl(UserPrincipal principal) {
        return AclEntry.newBuilder()
                .setType(AclEntryType.ALLOW)
                .setPrincipal(principal)
                .setPermissions(EnumSet.allOf(AclEntryPermission.class))
                .build();
    }

    /**
     * 执行密钥Cipher操作处理并返回相应结果。
     * @param value 映射值。
     * @return 返回处理后的密钥Cipher操作文本或标识。
     */
    public String encrypt(String value) {
        try {
            byte[] nonce = new byte[NONCE_BYTES];
            random.nextBytes(nonce);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE, masterKey, new GCMParameterSpec(128, nonce));
            byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[nonce.length + encrypted.length];
            System.arraycopy(nonce, 0, combined, 0, nonce.length);
            System.arraycopy(encrypted, 0, combined, nonce.length, encrypted.length);
            return Base64.getEncoder().encodeToString(combined);
        } catch (Exception error) {
            throw new IllegalStateException("模型密钥加密失败", error);
        }
    }

    /**
     * 执行密钥Cipher操作处理并返回相应结果。
     * @param value 映射值。
     * @return 返回处理后的密钥Cipher操作文本或标识。
     */
    public String decrypt(String value) {
        try {
            byte[] combined = Base64.getDecoder().decode(value);
            if (combined.length <= NONCE_BYTES) throw new IllegalArgumentException("密文长度错误");
            byte[] nonce = new byte[NONCE_BYTES];
            byte[] encrypted = new byte[combined.length - NONCE_BYTES];
            System.arraycopy(combined, 0, nonce, 0, nonce.length);
            System.arraycopy(combined, nonce.length, encrypted, 0, encrypted.length);
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, masterKey, new GCMParameterSpec(128, nonce));
            return new String(cipher.doFinal(encrypted), StandardCharsets.UTF_8);
        } catch (Exception error) {
            throw new IllegalStateException("模型密钥解密失败，请确认主密钥文件未变更", error);
        }
    }
}
