package com.gameneko.aigame;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gameneko.aigame.application.GameSaveService;
import com.gameneko.aigame.application.GameSaveService.ContextEntry;
import com.gameneko.aigame.application.port.GameRepository.Narration;
import com.gameneko.aigame.application.port.GameRepository.SavedGame;
import com.gameneko.aigame.application.port.GameRepository.TurnEntry;
import com.gameneko.aigame.application.port.GameRepository.TurnInput;
import com.gameneko.aigame.engine.GameInstance;
import com.gameneko.aigame.engine.CharacterProfile;
import com.gameneko.aigame.engine.WorldState;
import com.gameneko.aigame.persistence.FileGameRepository;
import com.gameneko.aigame.infrastructure.ClasspathGameStateTypeResolver;
import com.gameneko.aigame.application.port.GamePersistenceException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** 验证存档读写、版本检查及单份异常隔离。 */
class FileGameRepositoryTests {
    @TempDir
    Path saveRoot;

    @Test
    void savesAndLoadsGameInstance() {
        FileGameRepository repository = new FileGameRepository(new ObjectMapper(), saveRoot, new ClasspathGameStateTypeResolver());
        WorldState state = state();
        GameInstance<?> instance = GameInstance.narrativeOnly("demo", state, new CharacterProfile("林舟", 28, "未指定", "商队向导"));

        repository.save(instance);

        GameInstance<?> loaded = repository.load("demo").orElseThrow();
        assertEquals(instance.gameId(), loaded.gameId());
        assertEquals(instance.worldId(), loaded.worldId());
        assertEquals(instance.rulesetId(), loaded.rulesetId());
        assertEquals(instance.lifecycle(), loaded.lifecycle());
        assertEquals(state, loaded.worldState());
        assertEquals(instance.character(), loaded.character());
        assertTrue(Files.exists(saveRoot.resolve("demo.json")));
    }

    /** 较早的信封版本只要仍能完整解码，就允许从列表和直接入口继续游戏。 */
    @Test
    void acceptsReadablePreviousEnvelopeWithoutRewritingIt() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        FileGameRepository repository = new FileGameRepository(mapper, saveRoot, new ClasspathGameStateTypeResolver());
        GameInstance<?> instance = GameInstance.narrativeOnly("legacy", state());
        repository.save(instance);
        Path path = saveRoot.resolve("legacy.json");
        ObjectNode envelope = (ObjectNode) mapper.readTree(Files.readString(path));
        String document = mapper.writeValueAsString(envelope.put("schemaVersion", 2));
        Files.writeString(path, document);

        assertEquals(instance, repository.load("legacy").orElseThrow());
        assertEquals(List.of("legacy"), repository.list().stream().filter(SavedGame::loadable).map(SavedGame::gameId).toList());
        assertEquals(document, Files.readString(path));
    }

    /** 引擎状态不可用时仍可只读预览最近五轮，并按标识独立删除。 */
    @Test
    void previewsAndDeletesUnavailableSave() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        FileGameRepository repository = new FileGameRepository(mapper, saveRoot, new ClasspathGameStateTypeResolver());
        GameSaveService service = new GameSaveService(repository);
        GameInstance<?> instance = GameInstance.narrativeOnly("preview", state());
        repository.save(GameInstance.narrativeOnly("other", state()));
        assertTrue(service.recentContext("other").isEmpty());
        repository.saveOpening(instance, new Narration("抵达城门。", List.of(), false, "opening-request"));
        assertEquals(List.of(new ContextEntry(null, null, "抵达城门。", false)), service.recentContext("preview"));
        for (int round = 1; round <= 6; round++) {
            TurnInput input = new TurnInput(UUID.randomUUID(), "行动" + round, true);
            Narration display = round == 6 ? Narration.receipt(List.of("已进城"), "request-6")
                    : new Narration("回复" + round, List.of(), false, "request-" + round);
            repository.saveTurn(instance, instance, new TurnEntry(input, round, display, List.of(), List.of()));
        }
        assertEquals("opening-request", repository.history("preview").opening().requestId());
        for (TurnEntry entry : repository.history("preview").turns()) {
            assertEquals("request-" + entry.revision(), entry.display().requestId());
        }
        Path file = saveRoot.resolve("preview.json");
        ObjectNode envelope = (ObjectNode) mapper.readTree(Files.readString(file));
        ((ObjectNode) envelope.get("state")).remove("character");
        String document = envelope.toString();
        Files.writeString(file, document);
        assertThrows(GamePersistenceException.class, () -> service.load("preview"));
        List<ContextEntry> preview = service.recentContext("preview");
        assertEquals(List.of("行动6", "行动5", "行动4", "行动3", "行动2"),
                preview.stream().map(ContextEntry::text).toList());
        assertTrue(preview.getFirst().receiptOnly());
        assertEquals("已进城", preview.getFirst().narration());
        assertEquals("回复2", preview.getLast().narration());
        assertEquals(document, Files.readString(file));
        service.delete("preview");
        assertFalse(Files.exists(file));
        assertTrue(repository.load("other").isPresent());
    }

    /** 旧版缺角色、同版旧引擎、损坏文件和异常历史都只禁用对应存档。 */
    @Test
    void isolatesUnreadableSavesAndRechecksOnRefresh() throws Exception {
        ObjectMapper mapper = new ObjectMapper();
        FileGameRepository repository = new FileGameRepository(mapper, saveRoot, new ClasspathGameStateTypeResolver());
        for (String id : List.of("current", "legacy", "flat-ap", "history", "mismatch", "future")) {
            repository.save(GameInstance.narrativeOnly(id, state()));
        }
        Path legacyPath = saveRoot.resolve("legacy.json");
        String original = Files.readString(legacyPath);
        ObjectNode legacy = (ObjectNode) mapper.readTree(original);
        legacy.put("schemaVersion", 2);
        ((ObjectNode) legacy.get("state")).remove("character");
        Files.writeString(legacyPath, legacy.toString());

        Path apPath = saveRoot.resolve("flat-ap.json");
        ObjectNode ap = (ObjectNode) mapper.readTree(Files.readString(apPath));
        ap.put("engineId", "ap").put("engineVersion", "baseline-1");
        ObjectNode apState = (ObjectNode) ap.get("state");
        apState.put("rulesetId", "ap").put("rulesetVersion", "baseline-1");
        apState.putObject("rulesetState").put("characterName", "旧角色").putObject("systems");
        Files.writeString(apPath, ap.toString());

        Path historyPath = saveRoot.resolve("history.json");
        ObjectNode history = (ObjectNode) mapper.readTree(Files.readString(historyPath));
        history.putObject("timeline").putArray("turns").addObject();
        Files.writeString(historyPath, history.toString());
        Path mismatchPath = saveRoot.resolve("mismatch.json");
        ObjectNode mismatch = (ObjectNode) mapper.readTree(Files.readString(mismatchPath));
        ((ObjectNode) mismatch.get("state")).put("gameId", "current");
        Files.writeString(mismatchPath, mismatch.toString());
        Path futurePath = saveRoot.resolve("future.json");
        ObjectNode future = (ObjectNode) mapper.readTree(Files.readString(futurePath));
        Files.writeString(futurePath, future.put("schemaVersion", 99).toString());
        Files.writeString(saveRoot.resolve("broken.json"), "{");

        Map<String, SavedGame> saves = repository.list().stream()
                .collect(Collectors.toMap(SavedGame::gameId, save -> save));
        assertEquals(7, saves.size());
        assertTrue(saves.get("current").loadable());
        for (String id : List.of("legacy", "flat-ap", "broken", "history", "mismatch", "future")) {
            assertFalse(saves.get(id).loadable(), id);
            assertNull(saves.get(id).day());
            assertNull(saves.get(id).revision());
        }
        assertEquals(state().worldId(), saves.get("flat-ap").worldId());
        assertNull(saves.get("broken").worldId());
        assertThrows(GamePersistenceException.class, () -> repository.load("legacy"));
        assertThrows(GamePersistenceException.class, () -> repository.load("flat-ap"));
        assertThrows(GamePersistenceException.class, () -> repository.history("history"));
        assertThrows(GamePersistenceException.class, () -> repository.history("mismatch"));
        assertThrows(GamePersistenceException.class, () -> repository.history("broken"));
        assertEquals(legacy.toString(), Files.readString(legacyPath));
        Files.writeString(legacyPath, original);
        assertTrue(repository.list().stream().anyMatch(save -> save.gameId().equals("legacy") && save.loadable()));
    }

    @Test
    void returnsEmptyForMissingSave() {
        FileGameRepository repository = new FileGameRepository(new ObjectMapper(), saveRoot, new ClasspathGameStateTypeResolver());
        assertTrue(repository.load("missing").isEmpty());
    }

    @Test
    void rejectsTraversalAndCorruptSave() throws Exception {
        FileGameRepository repository = new FileGameRepository(new ObjectMapper(), saveRoot, new ClasspathGameStateTypeResolver());
        assertThrows(IllegalArgumentException.class, () -> repository.load("../outside"));

        Files.createDirectories(saveRoot);
        Files.writeString(saveRoot.resolve("broken.json"), "{\"schemaVersion\":99}");
        assertThrows(GamePersistenceException.class, () -> repository.load("broken"));
    }

    private static WorldState state() {
        return new WorldState("isekai_grey", "1.0", 0, "灰烬界", null,
                "白栎镇", "forest", null, 1, "清晨",
                Map.of(), "", List.of(), List.of(), Map.of(), List.of());
    }
}
