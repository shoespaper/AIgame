package com.gameneko.aigame.application.port;

import com.gameneko.aigame.engine.GameInstance;
import com.gameneko.aigame.engine.ConfirmedEvent;
import com.gameneko.aigame.engine.WorldEvent;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 游戏存档持久化端口，写入与删除应使用同一实例锁，以便应用层原子地校验并更新存档。 */
public interface GameRepository {
    Optional<GameInstance<?>> load(String gameId);

    void save(GameInstance<?> instance);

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
     * @param turnId 目标自由文本回合的标识
     */
    default GameInstance<?> rewind(GameInstance<?> current, UUID turnId) {
        throw new UnsupportedOperationException("Rewind persistence is not supported");
    }

    /** 一次正式叙事或已结算的系统回执。
     * @param narration 玩家看到的正文
     * @param options GM 的候选行动
     * @param receiptOnly 是否为系统回执
     */
    record Narration(String narration, List<String> options, boolean receiptOnly) {
        /** 保存 GM 描写和不可变的候选行动。 */
        public Narration { options = List.copyOf(options); }

        /** 生成确认结果已提交时使用的系统回执。
         * @param outcomes 已确认事件的玩家可读结果，可为空列表
         */
        public static Narration receipt(List<String> outcomes) {
            String text = outcomes.isEmpty() ? "本轮已记录，没有确认新的规则变化。" : String.join("\n", outcomes);
            return new Narration(text, List.of("继续行动", "观察四周", "查看状态"), true);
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
     * @param text 待回填的玩家原文
     */
    record RewindReceipt(UUID turnId, long revision, String text) {}

    /** 包含目前保留的开场与按提交顺序排列的回合。
     * @param opening 已确认开场，可为空
     * @param turns 当前时间线的所有回合
     * @param lastRewind 最近的回溯回执，可为空
     */
    record History(Narration opening, List<TurnEntry> turns, RewindReceipt lastRewind) {
        /** 拷贝时间线列表，防止读取方修改。 */
        public History { turns = List.copyOf(turns); }
    }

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
