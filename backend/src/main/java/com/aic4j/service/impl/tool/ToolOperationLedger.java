package com.aic4j.service.impl.tool;

import com.aic4j.entity.ToolOperation;
import com.aic4j.mapper.ToolOperationMapper;
import com.aic4j.security.SecretCipher;
import com.baomidou.mybatisplus.core.conditions.update.UpdateWrapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.HexFormat;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;

/**
 * 外部动作的持久化领取记录。每次状态更新都带上租户、主体、原状态及令牌摘要条件。
 * <p>
 * 远程调用之前先单独提交 RUNNING，之后即使进程退出、检查点回退或重复确认，
 * 也不会把已经发出的请求误判为新任务。成功时存放加密结果，未知状态必须先核对下游。
 */
@Component
public class ToolOperationLedger {
    private final ToolOperationMapper operations;
    private final SecretCipher cipher;

    /**
     * @param operations 由租户拦截器隔离的动作表访问接口
     * @param cipher 加解密结果，禁止原始工具回包明文入库
     */
    public ToolOperationLedger(ToolOperationMapper operations, SecretCipher cipher) {
        this.operations = operations;
        this.cipher = cipher;
    }

    /**
     * 对 JSON 编码后的完整作用域或动作内容计算固定长度标识。
     *
     * @param input 规范化的 UTF-8 标识或请求内容
     * @return 64 位十六进制摘要
     */
    public static String digest(String input) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256").digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException error) {
            throw new IllegalStateException("无法生成动作标识", error);
        }
    }

    /**
     * 为一项确定的动作生成十分钟有效的待办。数据库主键冲突表示同轮已经规划过相同动作，
     * 必须复用已知结果或提示核对，不能创建另一个可执行凭据。
     *
     * @param agentId 当前智能体
     * @param scope 当前主体和会话轮次的摘要
     * @param id 绑定具体配置与参数的操作标识
     * @param toolId 工具编码或授权脚本类型
     * @param token 只返回给当前调用者的随机一次性令牌
     * @return 新待办或同作用域之前已经执行过的操作
     */
    ToolOperation prepare(long agentId, String scope, String id, String toolId, String token) {
        ToolOperation row = new ToolOperation();
        row.operationId = id;
        row.agentId = agentId;
        row.scopeHash = scope;
        row.toolId = toolId;
        row.tokenHash = digest(token);
        row.status = "WAITING";
        row.createdAt = LocalDateTime.now(ZoneOffset.UTC);
        row.updatedAt = row.createdAt;
        row.expiresAt = row.createdAt.plusMinutes(10);
        try {
            if (operations.insert(row) != 1) throw new IllegalStateException("无法保存工具确认记录");
            return row;
        } catch (DuplicateKeyException duplicate) {
            ToolOperation prior = owned(scope, id, null);
            if ("WAITING".equals(prior.status)) throw new IllegalStateException("该动作已在等待确认，请恢复原会话");
            return prior;
        }
    }

    /**
     * 在恢复时同时核对当前主体、动作和令牌。过期判断再写入条件，
     * 避免刚通过时间检查却在实际更新前过期。
     *
     * @param scope 本次重新计算的身份作用域
     * @param id 按当前工具配置和原始参数重新计算的操作标识
     * @param token 通过检查点校验的本次确认令牌
     * @return 非空值代表历史结果，调用者不得重复发送请求；空值表示本次领取成功
     */
    ToolOperation claim(String scope, String id, String token) {
        ToolOperation row = owned(scope, id, token);
        if (!"WAITING".equals(row.status)) return row;
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);
        if (operations.update(null, transition(row, "RUNNING").gt("expires_at", now)) == 1) return null;
        // 同时到来的取消、确认或超时最多一方能更新。未获执行权的请求仅报告最新状态。
        operations.update(null, transition(row, "EXPIRED").le("expires_at", now));
        return owned(scope, id, token);
    }

    /**
     * 在真实外部动作完成后写入加密结果。成功结果使用非空前缀，
     * 即便远程接口返回空响应也能正确解密和复用。
     *
     * @param scope 主体和会话范围
     * @param id 被领取的动作
     * @param token 本次令牌
     * @param output 有效的真实回包，null 表示结果未知
     */
    void finish(String scope, String id, String token, String output) {
        ToolOperation row = owned(scope, id, token);
        if (!"RUNNING".equals(row.status)) throw new IllegalStateException("工具执行状态已变化，请先核对结果");
        UpdateWrapper<ToolOperation> change = transition(row, output == null ? "UNKNOWN" : "SUCCESS");
        if (output != null) change.set("result_cipher", cipher.encrypt(id + output));
        if (operations.update(null, change) != 1) throw new IllegalStateException("工具执行结果待核对");
    }

    /**
     * 读取已成功的结果并检查密文所绑定的动作，避免误用其他工具回包。
     *
     * @param row 已校验归属的操作记录
     * @return 前次成功执行的真实工具输出
     */
    String completed(ToolOperation row) {
        if (!"SUCCESS".equals(row.status)) throw new IllegalStateException("操作尚无可复用结果");
        String saved = cipher.decrypt(row.resultCipher);
        if (!saved.startsWith(row.operationId)) throw new SecurityException("工具回包与当前操作不匹配");
        return saved.substring(row.operationId.length());
    }

    /**
     * 只允许取消尚未领取的动作；重复取消不报错，也不会覆盖已完成结果。
     *
     * @param scope 当前主体和会话范围
     * @param id 待取消的操作
     * @param token 本次待办的随机令牌
     */
    void cancel(String scope, String id, String token) {
        ToolOperation row = owned(scope, id, token);
        if ("WAITING".equals(row.status)) {
            String next = row.expiresAt.isAfter(LocalDateTime.now(ZoneOffset.UTC)) ? "CANCELLED" : "EXPIRED";
            if (operations.update(null, transition(row, next)) == 1) return;
            row = owned(scope, id, token);
        }
        if (!"CANCELLED".equals(row.status) && !"EXPIRED".equals(row.status))
            throw new IllegalStateException("工具已经开始执行，无法取消，请核对实际结果");
    }

    /**
     * 校验令牌、租户内的动作归属，并禁止跨会话借用其他动作的结果。
     *
     * @param scope 服务端计算的身份范围
     * @param id 原始操作标识
     * @param token 原始令牌，只有识别相同动作的插入冲突时允许为 null
     * @return 当前操作的真实数据库状态
     */
    private ToolOperation owned(String scope, String id, String token) {
        ToolOperation row = operations.selectById(id);
        if (row == null || !scope.equals(row.scopeHash) || (token != null && !digest(token).equals(row.tokenHash)))
            throw new SecurityException("工具确认已失效或不属于本次操作");
        return row;
    }

    /**
     * 各状态转换共享的比较并更新条件。数据库更新行数决定是否拥有操作权。
     *
     * @param row 已读取的操作快照
     * @param next 允许的下一个状态
     * @return 包含身份和状态约束的 MyBatis-Plus 更新条件
     */
    private UpdateWrapper<ToolOperation> transition(ToolOperation row, String next) {
        return new UpdateWrapper<ToolOperation>().eq("operation_id", row.operationId)
                .eq("scope_hash", row.scopeHash).eq("token_hash", row.tokenHash)
                .eq("status", row.status).set("status", next).set("updated_at", LocalDateTime.now(ZoneOffset.UTC));
    }
}
