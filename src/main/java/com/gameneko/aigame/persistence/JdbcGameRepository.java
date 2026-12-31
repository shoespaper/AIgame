package com.gameneko.aigame.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gameneko.aigame.application.GameRequestException;
import com.gameneko.aigame.application.PlayerSpace;
import com.gameneko.aigame.engine.GameInstance;
import com.gameneko.aigame.engine.GameStateTypeResolver;
import com.gameneko.aigame.logging.DiagnosticLog;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/** 共享存档按玩家和游戏标识定位。状态与回执同事务提交，后续描写只能补写当前回合。 */
@Component
@ConditionalOnProperty(name = "aigame.mode", havingValue = "SHARED")
public final class JdbcGameRepository extends JsonGameRepository {
    private final JdbcClient jdbc;
    private final TransactionTemplate transactions;

    /** 装配共享存档仓库。
     * @param mapper 应用 JSON 编解码器
     * @param types 引擎状态类型解析器
     * @param jdbc 数据库客户端
     * @param transactions 共享数据源的事务模板
     */
    public JdbcGameRepository(ObjectMapper mapper, GameStateTypeResolver types, JdbcClient jdbc,
                              TransactionTemplate transactions) {
        super(mapper, types);
        this.jdbc = jdbc;
        this.transactions = transactions;
    }

    /** 检查存档标识并返回当前认证账号。
     * @param gameId 存档标识
     */
    private static String owner(String gameId) {
        if (gameId == null || !SAFE_GAME_ID.matcher(gameId).matches()) throw GameRequestException.invalid("无效的存档标识。");
        return PlayerSpace.ownerId();
    }

    /** 解析数据库中的 JSON。
     * @param id 存档标识
     * @param json 快照、历史或回合对象
     */
    private ObjectNode document(String id, String json) {
        try {
            return objectMapper.readValue(json, ObjectNode.class);
        } catch (IOException failure) {
            throw timelineReadFailure(id, failure);
        }
    }

    /** 还原引擎状态并核对归属的存档与修订号。
     * @param id 存档标识
     * @param json 当前或回合前的快照
     * @param revision 期望的状态修订号
     */
    private GameInstance<?> state(String id, String json, long revision) {
        try {
            GameInstance<?> game = decodeState(document(id, json));
            if (!id.equals(game.gameId()) || game.revision() != revision) throw new IOException("Save identity mismatch");
            return game;
        } catch (IOException | IllegalArgumentException failure) {
            throw timelineReadFailure(id, failure);
        }
    }

    /** 读取最新权威状态。
     * @param gameId 存档标识
     */
    @Override
    public Optional<GameInstance<?>> load(String gameId) {
        return jdbc.sql("SELECT snapshot,revision FROM game_save WHERE user_id=? AND game_id=?")
                .params(owner(gameId), gameId).<GameInstance<?>>query((row, index) ->
                        state(gameId, row.getString(1), row.getLong(2))).optional();
    }

    /** 只查询列表展示字段，按最后保存时间排序。 */
    @Override
    public List<SavedGame> list() {
        return jdbc.sql("""
                SELECT game_id, JSON_VALUE(snapshot,'$.worldId'), JSON_VALUE(snapshot,'$.rulesetId'),
                       JSON_VALUE(snapshot,'$.worldState.day' RETURNING SIGNED), revision, updated_at
                FROM game_save WHERE user_id=? ORDER BY updated_at DESC, game_id
                """).param(PlayerSpace.ownerId()).query((row, index) -> new SavedGame(row.getString(1),
                row.getString(2), row.getString(3), row.getLong(4), row.getLong(5),
                row.getTimestamp(6).toInstant(), true)).list();
    }

    /** 新建存档时禁止覆盖同名游戏。
     * @param instance 已初始化的状态
     * @param opening 可为空的开场
     */
    @Override
    public synchronized void saveOpening(GameInstance<?> instance, Narration opening) {
        String id = instance.gameId();
        ObjectNode timeline = objectMapper.createObjectNode();
        if (opening != null) timeline.set("opening", objectMapper.valueToTree(opening));
        try {
            jdbc.sql("INSERT INTO game_save(user_id,game_id,revision,snapshot,timeline) VALUES (?,?,?,?,?)")
                    .params(owner(id), id, instance.revision(), objectMapper.valueToTree(instance).toString(),
                            timeline.toString()).update();
        } catch (DuplicateKeyException duplicate) {
            throw new GameRequestException(GameRequestException.Code.CONTENT_ALREADY_EXISTS, "存档已存在。");
        }
        committed(instance, "opening");
    }

    /** 更新失败时区分已删档和并发修改。
     * @param count 匹配到的存档数量
     * @param id 存档标识
     */
    private void requireUpdate(int count, String id) {
        if (count == 1) return;
        if (load(id).isEmpty()) throw missing();
        throw new GameRequestException(GameRequestException.Code.REVISION_MISMATCH, "存档已更新，请重新载入。");
    }

    /** 对不存在和无权访问的存档返回一致的错误。 */
    private static GameRequestException missing() {
        return new GameRequestException(GameRequestException.Code.SAVE_NOT_FOUND, "存档不存在。");
    }

    /** 条件更新成功后持有存档行锁至当前事务结束。
     * @param game 下一修订的状态
     */
    private void advance(GameInstance<?> game) {
        String id = game.gameId();
        requireUpdate(jdbc.sql("""
                UPDATE game_save SET revision=?,snapshot=?,updated_at=CURRENT_TIMESTAMP(6)
                WHERE user_id=? AND game_id=? AND revision=?
                """).params(game.revision(), objectMapper.valueToTree(game).toString(), owner(id), id,
                game.revision() - 1).update(), id);
    }

    /** 在数据库提交后记录写入。
     * @param game 已保存的权威状态
     * @param purpose 保存用途
     */
    private static void committed(GameInstance<?> game, String purpose) {
        DiagnosticLog.saveCommitted(game.gameId(), game.worldId(), game.rulesetId(), game.revision(), purpose);
    }

    /** 保存没有附加叙事的状态变更。
     * @param instance 下一修订的游戏状态
     */
    @Override
    public synchronized void save(GameInstance<?> instance) {
        advance(instance);
        committed(instance, "save");
    }

    /** 手动保存不覆盖状态或已补写的描写。
     * @param instance 客户端已确认的修订
     */
    @Override
    public synchronized void checkpoint(GameInstance<?> instance) {
        String id = instance.gameId();
        requireUpdate(jdbc.sql("""
                UPDATE game_save SET updated_at=CURRENT_TIMESTAMP(6) WHERE user_id=? AND game_id=? AND revision=?
                """).params(owner(id), id, instance.revision()).update(), id);
        committed(instance, "save");
    }

    /** 事务内写入新状态、回执和回合前快照，重用回合标识将回滚整次提交。
     * @param before 结算前状态
     * @param after 结算后状态
     * @param entry 回合输入和已确认的回执
     */
    @Override
    public synchronized void saveTurn(GameInstance<?> before, GameInstance<?> after, TurnEntry entry) {
        String id = after.gameId();
        if (!id.equals(before.gameId()) || before.revision() + 1 != after.revision() || entry.revision() != after.revision())
            throw GameRequestException.invalid("回合与存档修订号不一致。");
        try {
            transactions.executeWithoutResult(tx -> {
                advance(after);
                jdbc.sql("""
                        INSERT INTO game_turn(user_id,game_id,revision,turn_id,before_state,turn_entry)
                        VALUES (?,?,?,?,?,?)
                        """).params(owner(id), id, after.revision(), entry.input().id().toString(),
                        objectMapper.valueToTree(before).toString(), objectMapper.valueToTree(entry).toString()).update();
            });
        } catch (DuplicateKeyException duplicate) {
            throw new GameRequestException(GameRequestException.Code.REVISION_MISMATCH, "回合已保存，请重新载入。");
        }
        committed(after, "turn");
    }

    /** 按原回合和当前修订补写正文，不触碰权威状态。
     * @param instance 已结算的实例
     * @param turnId 原回合标识
     * @param narration 最终描写
     */
    @Override
    public synchronized void finishTurn(GameInstance<?> instance, UUID turnId, Narration narration) {
        String id = instance.gameId();
        int count = jdbc.sql("""
                UPDATE game_turn t JOIN game_save s USING(user_id,game_id,revision)
                SET t.turn_entry=JSON_SET(t.turn_entry,'$.display',CAST(? AS JSON))
                WHERE t.user_id=? AND t.game_id=? AND t.revision=? AND t.turn_id=?
                """).params(objectMapper.valueToTree(narration).toString(), owner(id), id, instance.revision(),
                turnId.toString()).update();
        if (count == 1) DiagnosticLog.narrationArchived(id, turnId, instance.revision());
    }

    /** 读取开场、修订和回溯回执。
     * @param id 存档标识
     */
    private ObjectNode timeline(String id) {
        return document(id, jdbc.sql("SELECT timeline FROM game_save WHERE user_id=? AND game_id=?")
                .params(owner(id), id).query(String.class).optional().orElseThrow(JdbcGameRepository::missing));
    }

    /** 一致读取当前历史，沿用文件仓库的修订规则。
     * @param gameId 存档标识
     */
    @Override
    public synchronized History history(String gameId) {
        return transactions.execute(tx -> {
            ObjectNode timeline = timeline(gameId);
            ArrayNode turns = timeline.withArray("turns");
            jdbc.sql("SELECT turn_entry FROM game_turn WHERE user_id=? AND game_id=? ORDER BY revision")
                    .params(owner(gameId), gameId).query(String.class).list()
                    .forEach(json -> turns.addObject().set("entry", document(gameId, json)));
            return decodeHistory(gameId, timeline);
        });
    }

    /** 读取单个回合之前的完整状态。
     * @param gameId 存档标识
     * @param turnId 回合标识
     */
    @Override
    public Optional<GameInstance<?>> beforeTurn(String gameId, UUID turnId) {
        return jdbc.sql("SELECT before_state,revision FROM game_turn WHERE user_id=? AND game_id=? AND turn_id=?")
                .params(owner(gameId), gameId, turnId.toString()).<GameInstance<?>>query((row, index) ->
                        state(gameId, row.getString(1), row.getLong(2) - 1)).optional();
    }

    /** 更新本事务已锁定存档的附加历史。
     * @param id 存档标识
     * @param timeline 开场、修订和回溯回执
     */
    private void writeTimeline(String id, ObjectNode timeline) {
        jdbc.sql("UPDATE game_save SET timeline=? WHERE user_id=? AND game_id=?")
                .params(timeline.toString(), owner(id), id).update();
    }

    /** 状态修订与修订记录必须同时生效。
     * @param instance 修订后的状态
     * @param change 已确认的修订记录
     */
    @Override
    public synchronized void saveCorrection(GameInstance<?> instance, Correction change) {
        if (instance.revision() != change.revision()) throw GameRequestException.invalid("修订号不一致。");
        transactions.executeWithoutResult(tx -> {
            advance(instance);
            ObjectNode timeline = timeline(instance.gameId());
            timeline.withArray("corrections").add(objectMapper.valueToTree(change));
            writeTimeline(instance.gameId(), timeline);
        });
        committed(instance, "correction");
    }

    /** 恢复目标回合之前的状态，并在同一事务中截去后续历史。
     * @param current 回溯前的状态
     * @param turnId 需要重新选择或编辑的回合
     */
    @Override
    public synchronized GameInstance<?> rewind(GameInstance<?> current, UUID turnId) {
        String id = current.gameId();
        GameInstance<?> restored = transactions.execute(tx -> {
            GameRequestException unavailable = new GameRequestException(GameRequestException.Code.REWIND_UNAVAILABLE,
                    "这条记录已无法回溯，请重新选择。");
            GameInstance<?> before = beforeTurn(id, turnId).orElseThrow(() -> unavailable);
            boolean reselect = before.rulesetState() != null && before.rulesetState().choicesOnly();
            ObjectNode entry = document(id, jdbc.sql("""
                    SELECT turn_entry FROM game_turn WHERE user_id=? AND game_id=? AND turn_id=?
                    """).params(owner(id), id, turnId.toString()).query(String.class).optional().orElseThrow(() -> unavailable));
            if (!reselect && !entry.at("/input/editable").asBoolean()) throw unavailable;
            GameInstance<?> next = before.withRevision(current.revision() + 1);
            advance(next);
            ObjectNode timeline = timeline(id);
            ArrayNode changes = timeline.withArray("corrections");
            while (!changes.isEmpty() && changes.get(changes.size() - 1).path("revision").asLong() > before.revision()) {
                changes.remove(changes.size() - 1);
            }
            timeline.set("lastRewind", objectMapper.valueToTree(new RewindReceipt(turnId, next.revision(),
                    reselect ? "" : entry.at("/input/text").asText())));
            writeTimeline(id, timeline);
            jdbc.sql("DELETE FROM game_turn WHERE user_id=? AND game_id=? AND revision>?")
                    .params(owner(id), id, before.revision()).update();
            return next;
        });
        committed(restored, "rewind");
        return restored;
    }

    /** 通过外键同时删除该存档的回合和快照。
     * @param gameId 存档标识
     */
    @Override
    public synchronized void delete(String gameId) {
        jdbc.sql("DELETE FROM game_save WHERE user_id=? AND game_id=?").params(owner(gameId), gameId).update();
    }
}
