package com.gameneko.aigame.persistence;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gameneko.aigame.application.port.GamePersistenceException;
import com.gameneko.aigame.application.port.GameRepository;
import com.gameneko.aigame.engine.GameInstance;
import com.gameneko.aigame.engine.GameStateTypeResolver;
import com.gameneko.aigame.engine.WorldState;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

/** 统一两种仓库的引擎解码、正文修订和选项修订。 */
abstract class JsonGameRepository implements GameRepository {
    protected static final Pattern SAFE_GAME_ID = Pattern.compile("[A-Za-z0-9_-]{1,80}");
    protected final ObjectMapper objectMapper;
    private final GameStateTypeResolver stateTypes;

    /** 配置存档解码器。
     * @param objectMapper 应用的 JSON 编解码器
     * @param stateTypes 所选引擎的状态类型解析器
     */
    JsonGameRepository(ObjectMapper objectMapper, GameStateTypeResolver stateTypes) {
        this.objectMapper = objectMapper;
        this.stateTypes = stateTypes;
    }

    /** 通过引擎注册的类型还原完整游戏状态。
     * @param state 权威实例或回合前快照的 JSON 对象
     */
    protected GameInstance<?> decodeState(JsonNode state) throws IOException {
        String rulesetId = state.path("rulesetId").asText("");
        Class<?> stateType = rulesetId.isBlank() ? WorldState.class : stateTypes.stateType(rulesetId);
        return objectMapper.treeToValue(state,
                objectMapper.getTypeFactory().constructParametricType(GameInstance.class, stateType));
    }

    /** 解码游玩页需要的回合历史，列表检查时直接复用已读取的信封。
     * @param gameId 游戏存档标识
     * @param timeline 存档中的时间线对象
     */
    protected History decodeHistory(String gameId, ObjectNode timeline) {
        try {
            List<Correction> corrections = new ArrayList<>();
            Map<UUID, String> replacements = new HashMap<>();
            for (JsonNode node : timeline.path("corrections")) {
                Correction change = objectMapper.treeToValue(node, Correction.class);
                corrections.add(change);
                if (change.kind() == Kind.TEXT) {
                    replacements.put(change.turnId(), change.after());
                }
            }
            List<TurnEntry> entries = new ArrayList<>();
            JsonNode turns = timeline.path("turns");
            if (!turns.isMissingNode() && !turns.isArray()) throw new IOException("Invalid game turns");
            for (JsonNode turn : turns) {
                TurnEntry entry = objectMapper.treeToValue(turn.get("entry"), TurnEntry.class);
                if (entry == null || entry.input() == null || entry.input().id() == null || entry.display() == null) {
                    throw new IOException("Incomplete game turn");
                }
                String replacement = replacements.get(entry.input().id());
                Narration effective = replacement == null ? null
                        : new Narration(replacement, List.of(), false, entry.display().requestId());
                for (Correction change : corrections) {
                    if (change.kind() == Kind.OPTION && entry.input().id().equals(change.turnId())) {
                        Narration base = effective == null ? entry.display() : effective;
                        effective = new Narration(base.narration(), base.options().stream().map(option ->
                                option.equals(change.before()) ? change.after() : option).toList(), base.receiptOnly(), base.requestId());
                    }
                }
                entries.add(effective == null ? entry : new TurnEntry(entry.input(), entry.revision(), effective,
                        entry.events(), entry.worldEvents()));
            }
            return new History(objectMapper.treeToValue(timeline.get("opening"), Narration.class), entries,
                    objectMapper.treeToValue(timeline.get("lastRewind"), RewindReceipt.class), corrections);
        } catch (IOException | IllegalArgumentException exception) {
            throw timelineReadFailure(gameId, exception);
        }
    }

    /** 分类记录时间线读取失败。
     * @param gameId 游戏存档标识
     * @param exception 底层读取或解码异常
     */
    protected static GamePersistenceException timelineReadFailure(String gameId, Exception exception) {
        return new GamePersistenceException("Unable to read game timeline: " + gameId, exception,
                "game_save", gameId, "read", "read_timeline");
    }
}
