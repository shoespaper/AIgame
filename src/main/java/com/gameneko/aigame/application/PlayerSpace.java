package com.gameneko.aigame.application;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** 在共享服务中按已认证玩家分配目录，单人模式保留原来的各项路径。 */
@Component
public final class PlayerSpace {
    /** 实例启动时确定模式，拼写错误阻止启动。 */
    public enum Mode { LOCAL, SHARED }

    private static final ThreadLocal<UUID> CURRENT = new ThreadLocal<>();
    @Value("${aigame.model-bases:}")
    private String modelBases = "";
    private final Mode mode;
    private final Path players;

    /** 配置玩家目录和允许的运行模式。
     * @param mode 本地单人或共享模式
     * @param root 内容根目录
     * @param templates 是否启用尚未隔离的模板登记表
     */
    public PlayerSpace(@Value("${aigame.mode:LOCAL}") Mode mode,
                       @Value("${aigame.content.root:./data}") String root,
                       @Value("${aigame.templates.enabled:false}") boolean templates) {
        if (mode == null) throw new IllegalStateException("未指定运行模式");
        this.mode = mode;
        this.players = Path.of(root).toAbsolutePath().normalize().resolve("players");
        if (shared() && templates) throw new IllegalStateException("共享模式暂不支持世界模板登记");
    }

    /** 直接构造仓库时沿用单人目录。 */
    public static PlayerSpace local() { return new PlayerSpace(Mode.LOCAL, "./data", false); }

    /** 判断当前实例是否需要账号。 */
    public boolean shared() { return mode == Mode.SHARED; }

    /** 仅从已认证的请求上下文取得玩家目录，禁止共享模式退回单人文件。
     * @param local 单人模式已有的完整路径
     * @param name 服务端固定的文件或目录名
     */
    public Path path(Path local, String name) {
        if (!shared()) {
            if (isPlayerRequest()) throw new IllegalStateException("共享请求不能访问单人目录");
            return local;
        }
        return players.resolve(ownerId()).resolve(name);
    }

    /** 获取共享仓库查询所需的账号标识，缺少认证上下文时拒绝操作。 */
    public static String ownerId() {
        UUID owner = CURRENT.get();
        if (owner == null) throw new IllegalStateException("缺少已认证的玩家");
        return owner.toString();
    }

    /** 共享实例只向管理员逐项批准的 HTTPS 基础地址发送请求。
     * @param base 已去掉末尾斜杠的模型服务基础地址
     */
    public void requireModelBase(String base) {
        if (shared() && (!base.startsWith("https://") || Arrays.stream(modelBases.split(","))
                .map(String::strip).noneMatch(base::equals))) {
            throw GameRequestException.invalid("共享服务未开放此模型地址，请联系管理员。");
        }
    }

    /** 判断当前操作是否属于已登录玩家。 */
    public static boolean isPlayerRequest() { return CURRENT.get() != null; }

    /** 为进程内索引附加账号前缀。
     * @param id 原始业务标识，不改变返回给客户端的值
     */
    public static String key(String id) {
        UUID owner = CURRENT.get();
        return owner == null ? "local:" + id : owner + ":" + id;
    }

    /** 为每个账号独立维护按插入顺序淘汰的记录，调用方继续使用原有业务锁。
     * @param <K> 业务标识类型
     * @param <V> 记录类型
     */
    public static final class Index<K, V> {
        private final ConcurrentHashMap<String, LinkedHashMap<K, V>> entries = new ConcurrentHashMap<>();

        /** 返回当前账号独立的有序集合。 */
        public LinkedHashMap<K, V> current() {
            return entries.computeIfAbsent(key(""), ignored -> new LinkedHashMap<>());
        }
    }

    /** 在认证完成后绑定玩家，结束时恢复外层上下文。
     * @param owner 由服务端认证得到的账号，单人模式可为空
     */
    public static AutoCloseableScope enter(UUID owner) {
        UUID previous = CURRENT.get();
        if (owner == null) CURRENT.remove();
        else CURRENT.set(owner);
        return () -> {
            if (previous == null) CURRENT.remove();
            else CURRENT.set(previous);
        };
    }

    /** 传递玩家身份，不保留请求、会话或登录凭据。
     * @param work 虚拟线程执行的任务
     */
    public static Runnable capture(Runnable work) {
        UUID owner = CURRENT.get();
        return () -> {
            try (AutoCloseableScope ignored = enter(owner)) { work.run(); }
        };
    }

    /** 退出玩家上下文时无需处理受检异常。 */
    public interface AutoCloseableScope extends AutoCloseable {
        /** 恢复此前的玩家身份。 */
        @Override void close();
    }
}
