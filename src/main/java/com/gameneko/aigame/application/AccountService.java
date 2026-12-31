package com.gameneko.aigame.application;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.Pbkdf2PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

/** 管理共享玩家账号。用户名由数据库唯一索引判重。 */
@Service
@ConditionalOnProperty(name = "aigame.mode", havingValue = "SHARED")
public class AccountService {
    private static final String SELECT = "SELECT user_id, username, password_hash, status, session_version FROM player_account ";
    private final Pbkdf2PasswordEncoder passwords = new Pbkdf2PasswordEncoder("", 16, 600000,
            Pbkdf2PasswordEncoder.SecretKeyFactoryAlgorithm.PBKDF2WithHmacSHA256);
    private final String dummy = passwords.encode(UUID.randomUUID().toString());
    private final JdbcClient jdbc;
    private final TransactionTemplate transactions;

    /** 装配账号存储。
     * @param jdbc 共享数据库客户端
     * @param transactions 修改密码时锁定账号的事务模板
     */
    public AccountService(JdbcClient jdbc, TransactionTemplate transactions) {
        this.jdbc = jdbc;
        this.transactions = transactions;
    }

    /** 登录会话仅保存账号标识、展示用户名与撤销版本。
     * @param id 稳定玩家标识
     * @param username 注册时的用户名
     * @param version 当前会话版本
     */
    public record Identity(UUID id, String username, long version) {
        /** 避免调试输出玩家用户名。 */
        @Override public String toString() { return "Identity[" + id + "]"; }
    }

    /** 账号查询结果只在业务层短暂使用。
     * @param identity 会话身份
     * @param hash 密码哈希
     * @param status 账号状态
     */
    private record Account(Identity identity, String hash, String status) {
        /** 避免调试输出哈希。 */
        @Override public String toString() { return identity.toString(); }
    }

    /** 从受限查询中读取账号。
     * @param column 内部固定的查询列
     * @param value 用户名或用户标识
     * @param lock 是否在当前事务内锁定账号
     */
    private Account find(String column, String value, boolean lock) {
        return jdbc.sql(SELECT + "WHERE " + column + " = ?" + (lock ? " FOR UPDATE" : "")).param(value)
                .query((row, index) -> new Account(new Identity(UUID.fromString(row.getString("user_id")),
                        row.getString("username"), row.getLong("session_version")),
                        row.getString("password_hash"), row.getString("status"))).optional().orElse(null);
    }

    /** 原样校验用户名，保留展示大小写。
     * @param raw 注册或登录输入
     */
    private static String username(String raw) {
        if (raw == null || !raw.matches("[A-Za-z_]{1,64}"))
            throw GameRequestException.invalid("用户名只能包含英文字母和下划线，长度为 1 至 64 个字符。");
        return raw;
    }

    /** 核对新密码和确认值，保留原始空格。
     * @param password 新密码
     * @param confirmation 确认密码
     */
    private String encode(String password, String confirmation) {
        if (password == null || password.isBlank() || password.length() < 12 || password.length() > 128)
            throw GameRequestException.invalid("密码需要 12 至 128 个字符。");
        if (!password.equals(confirmation)) throw GameRequestException.invalid("两次输入的密码不一致。");
        return passwords.encode(password);
    }

    /** 创建可立即登录的账号。
     * @param raw 用户名
     * @param password 注册密码
     * @param confirmation 确认密码
     * @param accepted 是否同意站点使用说明
     */
    public void register(String raw, String password, String confirmation, boolean accepted) {
        if (!accepted) throw GameRequestException.invalid("请先阅读并同意使用说明。");
        String name = username(raw);
        String hash = encode(password, confirmation);
        try {
            jdbc.sql("""
                    INSERT INTO player_account(user_id,username,password_hash,terms_accepted_at)
                    VALUES (?,?,?,UTC_TIMESTAMP(6))
                    """).params(UUID.randomUUID().toString(), name, hash).update();
        } catch (DuplicateKeyException duplicate) {
            throw GameRequestException.invalid("该用户名已被使用，请换一个。");
        }
    }

    /** 校验密码，拒绝不受支持的输入长度。
     * @param value 用户输入
     * @param hash 已保存的哈希
     */
    private boolean matches(String value, String hash) {
        return value != null && value.length() <= 128 && passwords.matches(value, hash);
    }

    /** 登录只接受未停用的账号。
     * @param raw 登录用户名
     * @param password 玩家密码
     */
    public Identity login(String raw, String password) {
        Account account = find("username", username(raw), false);
        if (!matches(password, account == null ? dummy : account.hash()) || account == null
                || !"ACTIVE".equals(account.status()))
            throw GameRequestException.invalid("用户名或密码有误，或账号已停用。");
        return account.identity();
    }

    /** 校验请求是否仍可使用当前会话。
     * @param identity 已登录时保存在服务端的身份
     */
    public boolean valid(Identity identity) {
        return jdbc.sql("SELECT COUNT(*) FROM player_account WHERE user_id=? AND status='ACTIVE' AND session_version=?")
                .params(identity.id().toString(), identity.version()).query(Integer.class).single() == 1;
    }

    /** 修改密码需要当前凭据和有效的会话版本。
     * @param identity 服务端认证身份
     * @param current 原密码
     * @param password 新密码
     * @param confirmation 新密码确认值
     */
    public void change(Identity identity, String current, String password, String confirmation) {
        String next = encode(password, confirmation);
        String id = identity.id().toString();
        transactions.executeWithoutResult(tx -> {
            Account account = find("user_id", id, true);
            if (account == null || !identity.equals(account.identity()) || !"ACTIVE".equals(account.status())
                    || !matches(current, account.hash())) throw GameRequestException.invalid("原密码有误或会话已失效。");
            replacePassword(id, next);
        });
    }

    /** 在账号锁内替换哈希，撤销旧会话。
     * @param id 账号标识
     * @param hash 新密码哈希
     */
    private void replacePassword(String id, String hash) {
        jdbc.sql("UPDATE player_account SET password_hash=?, session_version=session_version+1 WHERE user_id=?")
                .params(hash, id).update();
    }
}
