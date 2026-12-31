package com.gameneko.aigame.application.port;

import com.gameneko.aigame.engine.GameInstance;
import com.gameneko.aigame.engine.ConfirmedEvent;
import com.gameneko.aigame.engine.WorldEvent;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/** 游戏存档持久化端口，写入与删除应使用同一实例锁，以便应用层原子地校验并更新存档。 */
public interface GameRepository {
    Optional<GameInstance<?>> load(String gameId);

    void save(GameInstance<?> instance);

    /** 仅刷新已有存档的保存时间。
     * @param instance 已校验修订号的当前实例
     */
    default void checkpoint(GameInstance<?> instance) { save(instance); }

    /** 保存新局开场及其权威状态。
     * @param instance 开场结算后的实例
     * @param opening 已确认的开场描写，可为空
     */
    default void saveOpening(GameInstance<?> instance, Narration opening) { save(instance); }

    /** 一次提交回合前快照、结算状态与回执。
     * @param before 回合前的完整权威实例
     * @param after 回合结算后的权威实例
     * @param entry 本轮玩家输入、展示内容和结算回执
     */
    default void saveTurn(GameInstance<?> before, GameInstance<?> after, TurnEntry entry) {
        throw new UnsupportedOperationException("Turn persistence is not supported");
    }

    /** 更新最后一轮的描写，保留已经提交的权威状态。
     * @param instance 当前权威游戏实例
     * @param turnId 需要完成描写的回合标识
     * @param narration 已完成的描写或系统回执
     */
    default void finishTurn(GameInstance<?> instance, UUID turnId, Narration narration) {}

    /** 读取当前时间线的开场、回合与最近一次回溯记录。
     * @param gameId 游戏存档标识
     */
    default History history(String gameId) { return new History(null, List.of(), null); }

    /** 恢复目标回合前的实例，原子截断时间线并保存本次回溯回执。
     * @param current 已在存档锁内核对的当前实例
     * @param turnId 目标文本或仅选项回合的标识
     */
    default GameInstance<?> rewind(GameInstance<?> current, UUID turnId) {
        throw new UnsupportedOperationException("Rewind persistence is not supported");
    }

    /** 一次正式叙事或已结算的系统回执。
     * @param narration 玩家看到的正文
     * @param options GM 的候选行动
     * @param receiptOnly 是否为系统回执
     * @param requestId 原始请求标识，无请求上下文时为空
     */
    record Narration(String narration, List<String> options, boolean receiptOnly, String requestId) {
        /** 创建没有关联 HTTP 请求的叙事。
         * @param narration 展示正文
         * @param options 文本建议
         * @param receiptOnly 是否仅有回执
         */
        public Narration(String narration, List<String> options, boolean receiptOnly) {
            this(narration, options, receiptOnly, null);
        }

        /** 保存 GM 描写和不可变的候选行动。 */
        public Narration { options = List.copyOf(options); }

        /** 生成确认结果已提交时使用的系统回执。
         * @param outcomes 已确认事件的玩家可读结果，可为空列表
         * @param requestId 原始请求标识，可为空
         */
        public static Narration receipt(List<String> outcomes, String requestId) {
            String text = outcomes.isEmpty() ? "本轮已记录，没有确认新的规则变化。" : String.join("\n", outcomes);
            return new Narration(text, List.of("继续行动", "观察四周", "查看状态"), true, requestId);
        }
    }

    /** 确定每个回合的标识与可编辑的玩家输入。
     * @param id 稳定回合标识
     * @param text 玩家原文或按钮的展示文案
     * @param editable 是否为可回溯编辑的自由文本
     */
    record TurnInput(UUID id, String text, boolean editable) {}

    /** 保存一次已结算的完整回合记录。
     * @param input 本轮的玩家输入
     * @param revision 结算后的权威修订号
     * @param display 当前展示的 GM 描写或系统回执
     * @param events 引擎确认事件
     * @param worldEvents 本轮新增的世界事件
     */
    record TurnEntry(TurnInput input, long revision, Narration display,
                     List<ConfirmedEvent> events, List<WorldEvent> worldEvents) {
        /** 保证历史中确认事件在读取与展示时不可变。 */
        public TurnEntry {
            events = List.copyOf(events);
            worldEvents = List.copyOf(worldEvents);
        }
    }

    /** 保存最近一次回溯的回执，以便同一请求丢失响应后重试。
     * @param turnId 被回溯的目标回合标识
     * @param revision 回溯提交后的修订号，前一修订号为请求版本
     * @param text 待回填的玩家原文，仅选项回合为空字符串
     */
    record RewindReceipt(UUID turnId, long revision, String text) {}

    /** 包含目前保留的开场与按提交顺序排列的回合。
     * @param opening 已确认开场，可为空
     * @param turns 当前时间线的所有回合
     * @param lastRewind 最近的回溯回执，可为空
     * @param corrections 本分支已提交的修订
     */
    record History(Narration opening, List<TurnEntry> turns, RewindReceipt lastRewind, List<Correction> corrections) {
        /** 构造尚无修订的时间线。
         * @param opening 开场内容
         * @param turns 当前回合列表
         * @param lastRewind 最近回溯回执
         */
        public History(Narration opening, List<TurnEntry> turns, RewindReceipt lastRewind) {
            this(opening, turns, lastRewind, List.of());
        }

        /** 计算本分支仍生效的约定，来源被改写后停止引用旧内容。 */
        public List<Correction> agreements() {
            Map<UUID, Correction> active = new LinkedHashMap<>();
            for (Correction change : corrections) {
                if (change.kind() == Kind.TEXT) {
                    active.values().removeIf(rule -> change.turnId().equals(rule.turnId()));
                } else {
                    if (change.target() != null) active.remove(change.target());
                    if (change.kind() == Kind.RULE) active.put(change.id(), change);
                }
            }
            return List.copyOf(active.values());
        }

        /** 拷贝时间线列表，防止读取方修改。 */
        public History { turns = List.copyOf(turns); corrections = List.copyOf(corrections); }
    }

    /** 获取指定回合的权威前态，仅用于后端复核。
     * @param gameId 存档标识
     * @param turnId 引用的稳定回合标识
     */
    default Optional<GameInstance<?>> beforeTurn(String gameId, UUID turnId) { return Optional.empty(); }

    /** 记录已确认的正文修订或叙事约定，不增加游玩回合。
     * @param instance 分配新修订号后的游戏实例
     * @param change 已经复核的单项变动及幂等回执
     */
    default void saveCorrection(GameInstance<?> instance, Correction change) {
        throw new UnsupportedOperationException("当前存档不支持修订");
    }

    /** 已提交修订，以预览 ID 直接作为唯一操作 ID。
     * @param id 服务端预览标识
     * @param revision 提交后版本
     * @param kind 修订种类
     * @param turnId 引用回合，开场或无引用时为空
     * @param target 被替换或停用的约定标识，可空
     * @param before 原文或旧值
     * @param after 新文或新值
     * @param objectId 被修复的引擎对象标识，其余修订为空
     */
    record Correction(UUID id, long revision, Kind kind, UUID turnId, UUID target, String before, String after, String objectId) {}

    /** 窗口内允许确认的修订种类。 */
    enum Kind { OPTION, TEXT, RULE, DISABLE, REPAIR }

    /** 删除指定存档，已不存在时视为成功。
     * @param gameId 游戏存档标识
     */
    default void delete(String gameId) {
        throw new UnsupportedOperationException("Save deletion is not supported by this repository");
    }

    /** 返回当前持久化适配器可见的全部存档及保存时间。 */
    default List<SavedGame> list() { return List.of(); }

    /** 列表只保留摘要，解析失败时不提供引擎和进度。
     * @param gameId 从存档文件名取得的稳定标识
     * @param worldId 世界标识，无法辨认时为空
     * @param engineId 可空的引擎标识
     * @param day 游戏天数，解析失败时为空
     * @param revision 存档修订号，解析失败时为空
     * @param updatedAt 存档的最后写入时间，可为空
     * @param loadable 当前代码能否读取游戏状态和回合历史
     */
    record SavedGame(String gameId, String worldId, String engineId, Long day, Long revision,
                     Instant updatedAt, boolean loadable) {}
}
