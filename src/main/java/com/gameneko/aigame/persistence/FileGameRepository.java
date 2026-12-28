package com.gameneko.aigame.persistence;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gameneko.aigame.application.GameRequestException;
import com.gameneko.aigame.application.port.GamePersistenceException;
import com.gameneko.aigame.application.port.GameRepository;
import com.gameneko.aigame.engine.GameInstance;
import com.gameneko.aigame.engine.GameStateTypeResolver;
import com.gameneko.aigame.engine.WorldState;
import com.gameneko.aigame.logging.DiagnosticLog;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/** 将当前游戏状态读写到本地 JSON 存档。 */
@Component
public final class FileGameRepository implements GameRepository {
    private static final int SCHEMA_VERSION = 3;
    private static final Pattern SAFE_GAME_ID = Pattern.compile("[A-Za-z0-9_-]{1,80}");
    private final ObjectMapper objectMapper;
    private final Path saveRoot;
    private final GameStateTypeResolver stateTypes;

    @Autowired
    public FileGameRepository(ObjectMapper objectMapper,
                              @Value("${aigame.persistence.root:${user.home}/.aigame/saves}") String saveRoot,
                              GameStateTypeResolver stateTypes) {
        this(objectMapper, Path.of(saveRoot), stateTypes);
    }

    public FileGameRepository(ObjectMapper objectMapper, Path saveRoot, GameStateTypeResolver stateTypes) {
        this.objectMapper = objectMapper;
        this.saveRoot = saveRoot.toAbsolutePath().normalize();
        this.stateTypes = stateTypes;
    }

    /** 读取指定游戏的存档，并区分文件读取与解析失败。
     * @param gameId 游戏存档标识
     */
    @Override
    public Optional<GameInstance<?>> load(String gameId) {
        ObjectNode envelope = readEnvelope(gameId);
        return envelope == null ? Optional.empty() : Optional.of(decodeInstance(gameId, envelope));
    }

    /** 从磁盘读取存档信封，仅在文件不存在时返回空值。
     * @param gameId 游戏存档标识
     */
    private ObjectNode readEnvelope(String gameId) {
        Path path = savePath(gameId);
        String document;
        try {
            document = Files.readString(path);
        } catch (NoSuchFileException exception) {
            return null;
        } catch (IOException exception) {
            throw new GamePersistenceException("Unable to read save: " + gameId, exception,
                    "game_save", gameId, "read", "read_file");
        }
        try {
            JsonNode contents = objectMapper.reader().with(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).readTree(document);
            if (contents instanceof ObjectNode envelope) return envelope;
            throw new IOException("Invalid game save");
        } catch (IOException exception) {
            throw new GamePersistenceException("Unable to read save: " + gameId, exception,
                    "game_save", gameId, "read", "parse_json");
        }
    }

    /** 列表与直接加载使用同一套身份校验和当前引擎解码规则。
     * @param gameId 文件对应的游戏标识
     * @param envelope 已读取的存档信封
     */
    private GameInstance<?> decodeInstance(String gameId, ObjectNode envelope) {
        try {
            validateEnvelope(envelope, gameId);
            return decodeState(envelope.get("state"));
        } catch (IOException | IllegalArgumentException | GamePersistenceException exception) {
            String message = exception instanceof GamePersistenceException
                    ? exception.getMessage() : "Unable to read save: " + gameId;
            throw new GamePersistenceException(message, exception, "game_save", gameId, "read", "parse_json");
        }
    }

    /** 通过引擎注册的类型还原完整游戏状态。
     * @param state 权威实例或回合前快照的 JSON 对象
     */
    private GameInstance<?> decodeState(JsonNode state) throws IOException {
        String rulesetId = state.path("rulesetId").asText("");
        Class<?> stateType = rulesetId.isBlank() ? WorldState.class : stateTypes.stateType(rulesetId);
        return objectMapper.treeToValue(state,
                objectMapper.getTypeFactory().constructParametricType(GameInstance.class, stateType));
    }

    /** 先写入临时文件，再替换指定游戏存档。
     * @param instance 待持久化的权威游戏实例
     */
    @Override
    public synchronized void save(GameInstance<?> instance) {
        if (instance == null) throw new IllegalArgumentException("game instance must not be null");
        write(instance, readTimeline(instance.gameId()), "save");
    }

    /** 写入新建存档及已确认的开场。
     * @param instance 结算开场后的权威状态
     * @param opening 开场描写或系统回执，可为空
     */
    @Override
    public synchronized void saveOpening(GameInstance<?> instance, Narration opening) {
        ObjectNode timeline = objectMapper.createObjectNode();
        if (opening != null) timeline.set("opening", objectMapper.valueToTree(opening));
        write(instance, timeline, "opening");
    }

    /** 将回合前快照与回执放进同一次游戏状态写入。
     * @param before 回合开始前的权威游戏实例
     * @param after 已完成结算的游戏实例
     * @param entry 回合信息和已确认的结算回执
     */
    @Override
    public synchronized void saveTurn(GameInstance<?> before, GameInstance<?> after, TurnEntry entry) {
        ObjectNode timeline = readTimeline(after.gameId());
        ObjectNode turn = timeline.withArray("turns").addObject();
        turn.set("before", objectMapper.valueToTree(before));
        turn.set("entry", objectMapper.valueToTree(entry));
        write(after, timeline, "turn");
    }

    /** 只更新当前回合的展示文本，跳过与已存回执相同的内容。
     * @param instance 当前权威游戏实例
     * @param turnId 需要完成描写的当前回合标识
     * @param narration 新的展示内容
     */
    @Override
    public synchronized void finishTurn(GameInstance<?> instance, UUID turnId, Narration narration) {
        ObjectNode envelope = readEnvelope(instance.gameId());
        if (envelope == null || envelope.at("/state/revision").asLong(-1) != instance.revision()) return;
        JsonNode turns = envelope.at("/timeline/turns");
        if (!(turns.path(turns.size() - 1).path("entry") instanceof ObjectNode latest)
                || !turnId.toString().equals(latest.at("/input/id").asText())) return;
        JsonNode display = objectMapper.valueToTree(narration);
        if (display.equals(latest.get("display"))) return;
        latest.set("display", display);
        writeEnvelope(instance.gameId(), envelope);
        DiagnosticLog.narrationArchived(instance.gameId(), turnId, instance.revision());
    }

    /** 只解码指定回合的快照，不向问答模型提供整份存档。
     * @param gameId 存档标识
     * @param turnId 已确认回合标识
     */
    @Override
    public synchronized Optional<GameInstance<?>> beforeTurn(String gameId, UUID turnId) {
        for (JsonNode turn : readTimeline(gameId).path("turns")) {
            if (!turnId.toString().equals(turn.at("/entry/input/id").asText())) continue;
            try { return Optional.of(decodeState(turn.get("before"))); }
            catch (IOException | IllegalArgumentException failure) { throw timelineReadFailure(gameId, failure); }
        }
        return Optional.empty();
    }

    /** 同一个信封提交修订与状态，原始正文保留在回合条目中。
     * @param instance 新版本权威实例
     * @param change 本次确认的修订
     */
    @Override
    public synchronized void saveCorrection(GameInstance<?> instance, Correction change) {
        ObjectNode timeline = readTimeline(instance.gameId());
        timeline.withArray("corrections").add(objectMapper.valueToTree(change));
        write(instance, timeline, "correction");
    }

    /** 读取回合展示和结算回执，保持快照的 JSON 延迟解码。
     * @param gameId 游戏存档标识
     */
    @Override
    public synchronized History history(String gameId) {
        ObjectNode envelope = readEnvelope(gameId);
        if (envelope == null) {
            throw new GameRequestException(GameRequestException.Code.SAVE_NOT_FOUND, "Save not found: " + gameId);
        }
        // 详情可以独立于引擎状态读取，但不能展示其他存档的历史。
        if (!gameId.equals(envelope.path("gameId").textValue())
                || !gameId.equals(envelope.at("/state/gameId").textValue())) {
            throw timelineReadFailure(gameId, new IOException("Save identity mismatch"));
        }
        return decodeHistory(gameId, timelineOf(gameId, envelope));
    }

    /** 解码游玩页需要的回合历史，列表检查时直接复用已读取的信封。
     * @param gameId 游戏存档标识
     * @param timeline 存档中的时间线对象
     */
    private History decodeHistory(String gameId, ObjectNode timeline) {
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

    /** 从目标回合的快照恢复权威状态并截断后续记录。
     * @param current 已持锁核对过修订号的当前实例
     * @param turnId 待回溯的文本或仅选项回合标识
     */
    @Override
    public synchronized GameInstance<?> rewind(GameInstance<?> current, UUID turnId) {
        ObjectNode timeline = readTimeline(current.gameId());
        ArrayNode turns = timeline.withArray("turns");
        try {
            for (int index = 0; index < turns.size(); index++) {
                JsonNode target = turns.get(index);
                JsonNode input = target.at("/entry/input");
                if (!turnId.toString().equals(input.path("id").asText())) continue;
                GameInstance<?> before = decodeState(target.get("before"));
                boolean reselect = before.rulesetState() != null && before.rulesetState().choicesOnly();
                if (!reselect && !input.path("editable").asBoolean()) break;
                GameInstance<?> restored = before.withRevision(current.revision() + 1);
                ArrayNode changes = timeline.withArray("corrections");
                while (!changes.isEmpty() && changes.get(changes.size() - 1).path("revision").asLong() > before.revision()) {
                    changes.remove(changes.size() - 1);
                }
                while (turns.size() > index) turns.remove(turns.size() - 1);
                timeline.set("lastRewind", objectMapper.valueToTree(new RewindReceipt(turnId, restored.revision(), reselect ? "" : input.path("text").asText())));
                write(restored, timeline, "rewind");
                return restored;
            }
        } catch (IOException exception) {
            throw timelineReadFailure(current.gameId(), exception);
        }
        throw new GameRequestException(GameRequestException.Code.REWIND_UNAVAILABLE, "这条记录已无法回溯，请重新选择。");
    }

    /** 读取存档中的时间线，尚未生成回合时使用空对象。
     * @param gameId 游戏存档标识
     */
    private ObjectNode readTimeline(String gameId) {
        return timelineOf(gameId, readEnvelope(gameId));
    }

    /** 从已有信封提取时间线，缺省时创建空时间线。
     * @param gameId 游戏存档标识
     * @param envelope 已读取的存档信封，新建存档时可为空
     */
    private ObjectNode timelineOf(String gameId, ObjectNode envelope) {
        JsonNode timeline = envelope == null ? null : envelope.get("timeline");
        if (timeline == null) return objectMapper.createObjectNode();
        if (timeline instanceof ObjectNode object) return object;
        throw timelineReadFailure(gameId, new IOException("Invalid game timeline"));
    }

    /** 分类记录时间线读取失败。
     * @param gameId 游戏存档标识
     * @param exception 底层读取或解码异常
     */
    private static GamePersistenceException timelineReadFailure(String gameId, Exception exception) {
        return new GamePersistenceException("Unable to read game timeline: " + gameId, exception,
                "game_save", gameId, "read", "read_timeline");
    }

    /** 写入临时文件后一次替换权威状态和完整时间线。
     * @param instance 待持久化的游戏实例
     * @param timeline 与游戏实例同次写入的时间线
     * @param purpose 写入用途
     */
    private void write(GameInstance<?> instance, ObjectNode timeline, String purpose) {
        ObjectNode envelope = objectMapper.createObjectNode();
        envelope.put("schemaVersion", SCHEMA_VERSION);
        envelope.put("gameId", instance.gameId());
        envelope.put("worldId", instance.worldId());
        envelope.put("worldVersion", instance.contentVersion());
        envelope.put("engineId", instance.rulesetId());
        envelope.put("engineVersion", instance.rulesetVersion());
        try {
            envelope.set("state", objectMapper.valueToTree(instance));
        } catch (IllegalArgumentException exception) {
            throw new GamePersistenceException("Unable to write save: " + instance.gameId(), exception,
                    "game_save", instance.gameId(), "write", "encode_json");
        }
        if (!timeline.isEmpty()) envelope.set("timeline", timeline);
        writeEnvelope(instance.gameId(), envelope);
        DiagnosticLog.saveCommitted(instance.gameId(), instance.worldId(), instance.rulesetId(), instance.revision(), purpose);
    }

    /** 原子替换存档文件，失败时删除本次创建的临时文件。
     * @param gameId 游戏存档标识
     * @param envelope 待保存的完整 JSON 信封
     */
    private void writeEnvelope(String gameId, ObjectNode envelope) {
        Path path = savePath(gameId);
        Path temporary = null;
        String stage = "create_directory";
        try {
            Files.createDirectories(saveRoot);
            stage = "encode_json";
            String document = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(envelope);
            stage = "write_temp";
            temporary = Files.createTempFile(saveRoot, "." + gameId + ".", ".tmp");
            Files.writeString(temporary, document, StandardOpenOption.TRUNCATE_EXISTING);
            stage = "replace_file";
            try {
                Files.move(temporary, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException atomicMoveUnavailable) {
                Files.move(temporary, path, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException | IllegalArgumentException exception) {
            TemporaryFiles.deleteAfterFailure(temporary, exception);
            throw new GamePersistenceException("Unable to write save: " + gameId, exception,
                    "game_save", gameId, "write", stage);
        }
    }

    /** 按已校验的游戏标识删除对应文件，支持对同一标识安全重试。
     * @param gameId 游戏存档标识
     */
    @Override
    public synchronized void delete(String gameId) {
        Path path = savePath(gameId);
        try {
            Files.deleteIfExists(path);
        } catch (IOException exception) {
            throw new GamePersistenceException("Unable to delete save: " + gameId, exception,
                    "game_save", gameId, "delete", "delete_file");
        }
    }

    /** 逐份检查存档并按保存时间倒序排列，单份失败不影响其他条目。 */
    @Override
    public synchronized List<SavedGame> list() {
        if (Files.notExists(saveRoot)) return List.of();
        try (Stream<Path> files = Files.list(saveRoot)) {
            List<SavedGame> saves = new ArrayList<>();
            for (Path path : files.filter(file -> file.getFileName().toString().endsWith(".json")).toList()) {
                String fileName = path.getFileName().toString();
                String gameId = fileName.substring(0, fileName.length() - ".json".length());
                if (!SAFE_GAME_ID.matcher(gameId).matches() || Files.isDirectory(path)) continue;
                inspectSave(path, gameId).ifPresent(saves::add);
            }
            return saves.stream()
                    .sorted(Comparator.comparing(SavedGame::updatedAt, Comparator.nullsLast(Comparator.reverseOrder()))
                            .thenComparing(SavedGame::gameId))
                    .toList();
        } catch (IOException | UncheckedIOException exception) {
            throw new GamePersistenceException("Unable to list saves", exception, "game_save", null, "list", "list_directory");
        }
    }

    /** 用同一份文件内容检查当前状态和历史，仅在文件已消失时省略条目。
     * @param path 列表中发现的存档路径
     * @param gameId 已校验的文件名标识
     */
    private Optional<SavedGame> inspectSave(Path path, String gameId) {
        Instant updatedAt = null;
        try {
            updatedAt = Files.getLastModifiedTime(path).toInstant();
        } catch (NoSuchFileException exception) {
            return Optional.empty();
        } catch (IOException exception) {
            // 无法获取保存时间时仍尝试解析内容。
        }
        ObjectNode envelope = null;
        try {
            envelope = readEnvelope(gameId);
            if (envelope == null) return Optional.empty();
            GameInstance<?> instance = decodeInstance(gameId, envelope);
            decodeHistory(gameId, timelineOf(gameId, envelope));
            return Optional.of(new SavedGame(gameId, instance.worldId(), instance.rulesetId(),
                    instance.worldState().day(), instance.revision(), updatedAt, true));
        } catch (GamePersistenceException exception) {
            String worldId = envelope != null && gameId.equals(envelope.path("gameId").textValue())
                    ? envelope.path("worldId").textValue() : null;
            return Optional.of(new SavedGame(gameId, worldId, null, null, null, updatedAt, false));
        }
    }

    /** 校验标识并解析其对应的存档路径。
     * @param gameId 由字母、数字、下划线或连字符组成的游戏标识
     */
    private Path savePath(String gameId) {
        if (gameId == null || !SAFE_GAME_ID.matcher(gameId).matches()) {
            throw GameRequestException.invalid("gameId must contain only letters, digits, '_' or '-'");
        }
        return saveRoot.resolve(gameId + ".json").normalize();
    }

    /**
     * 校验存档信封的格式与身份一致性。
     *
     * @param envelope JSON 存档信封，须为含 schemaVersion、gameId、state 的对象
     * @param gameId   请求加载的游戏标识，须与信封中的 gameId 一致
     */
    private static void validateEnvelope(JsonNode envelope, String gameId) {
        JsonNode version = envelope.path("schemaVersion");
        if (!version.isIntegralNumber() || !version.canConvertToInt()
                || version.intValue() < 1 || version.intValue() > SCHEMA_VERSION
                || !gameId.equals(envelope.path("gameId").textValue()) || !envelope.path("state").isObject()) {
            throw new GamePersistenceException("Invalid save format: " + gameId);
        }
        JsonNode state = envelope.path("state");
        if (!gameId.equals(state.path("gameId").textValue())
                || !envelope.path("worldId").asText().equals(state.path("worldId").asText())
                || !envelope.path("worldVersion").asText().equals(state.path("contentVersion").asText())) {
            throw new GamePersistenceException("Save identity does not match state: " + gameId);
        }
        String engine = envelope.path("engineId").isNull() ? null : envelope.path("engineId").asText(null);
        String stateEngine = state.path("rulesetId").isNull() ? null : state.path("rulesetId").asText(null);
        if (!Objects.equals(engine, stateEngine)) throw new GamePersistenceException("Save engine identity does not match state: " + gameId);
        String engineVersion = envelope.path("engineVersion").isNull() ? null : envelope.path("engineVersion").asText(null);
        String stateVersion = state.path("rulesetVersion").isNull() ? null : state.path("rulesetVersion").asText(null);
        if (!Objects.equals(engineVersion, stateVersion)) throw new GamePersistenceException("Save engine version does not match state: " + gameId);
    }
}
