package com.gameneko.aigame.application;

import com.gameneko.aigame.application.NarrativeRuntimeSettingsService.Settings;

/** 将不可变的请求快照显式传到虚拟线程，执行结束即释放凭据引用。 */
public final class ModelSettingsScope implements AutoCloseable {
    private static final ThreadLocal<Settings> CURRENT = new ThreadLocal<>();
    private final Settings previous = CURRENT.get();

    /** 进入指定配置作用域。
     * @param settings 当前操作快照，非 HTTP 调用可为空
     */
    public ModelSettingsScope(Settings settings) { CURRENT.set(settings); }

    /** 返回当前快照，无请求上下文时为空。 */
    public static Settings current() { return CURRENT.get(); }

    /** 在提交线程捕获快照，工作线程只沿用该快照。
     * @param work 一次完整业务操作
     */
    public static Runnable capture(Runnable work) {
        Settings snapshot = current();
        return PlayerSpace.capture(() -> {
            try (ModelSettingsScope ignored = new ModelSettingsScope(snapshot)) { work.run(); }
        });
    }

    /** 退出后恢复外层作用域。 */
    @Override public void close() {
        if (previous == null) CURRENT.remove();
        else CURRENT.set(previous);
    }
}
