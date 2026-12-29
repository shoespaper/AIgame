package com.gameneko.aigame;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.application.GameRequestException;
import com.gameneko.aigame.application.GameSaveService;
import com.gameneko.aigame.application.GmService;
import com.gameneko.aigame.application.GmService.Question;
import com.gameneko.aigame.application.NarrativeApplicationService;
import com.gameneko.aigame.application.port.GameRepository.Correction;
import com.gameneko.aigame.application.port.GameRepository.Narration;
import com.gameneko.aigame.application.port.GameRepository.TurnEntry;
import com.gameneko.aigame.application.port.GameRepository.TurnInput;
import com.gameneko.aigame.content.ContentCatalog;
import com.gameneko.aigame.content.WorldContentException;
import com.gameneko.aigame.content.WorldDefinition;
import com.gameneko.aigame.engine.ActionIntent;
import com.gameneko.aigame.engine.CharacterProfile;
import com.gameneko.aigame.engine.ConfirmedEvent;
import com.gameneko.aigame.engine.EngineResolution;
import com.gameneko.aigame.engine.InitializationValue;
import com.gameneko.aigame.rulesets.ap.ApGameEngineRuntime;
import com.gameneko.aigame.rulesets.ap.ApInventory;
import com.gameneko.aigame.rulesets.ap.ApItem;
import com.gameneko.aigame.rulesets.ap.ApItemEffect;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ApState;
import com.gameneko.aigame.engine.GameInstance;
import com.gameneko.aigame.engine.WorldState;
import com.gameneko.aigame.infrastructure.ClasspathGameStateTypeResolver;
import com.gameneko.aigame.narrative.GmConsultation;
import com.gameneko.aigame.narrative.NarrativeProviderException;
import com.gameneko.aigame.persistence.FileGameRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** 使用确定性问答模型和真实文件存档验证隔离与确认。 */
class GmServiceTests {
    @TempDir Path root;
    private final ObjectMapper mapper = new ObjectMapper();
    private final Queue<JsonNode> replies = new ArrayDeque<>();
    private final UUID turn = UUID.randomUUID();
    private FileGameRepository repository;
    private GmService service;
    private final ContentCatalog content = mock(ContentCatalog.class);
    private String consultationInput;

    /** 构造一个错误代答的已归档回合。 */
    @BeforeEach
    void prepare() {
        repository = new FileGameRepository(mapper, root, new ClasspathGameStateTypeResolver());
        when(content.world("isekai_grey")).thenReturn(new WorldDefinition("isekai_grey", "1.0", "灰烬界", "明砂遇水会发光。"));
        service = new GmService(repository, new GameSaveService(repository),
                new NarrativeApplicationService(repository, content, null, null), content,
                new GmConsultation((stage, instruction, input) -> {
                    consultationInput = input;
                    return replies.remove();
                }), mapper);
        WorldState world = new WorldState("isekai_grey", "1.0", 0, "灰烬界", null,
                "白栎镇", "forest", null, 1, "清晨", Map.of(), "", List.of(), List.of(), Map.of(), List.of());
        GameInstance<?> before = GameInstance.narrativeOnly("demo", world);
        repository.saveOpening(before, new Narration("初见。", List.of(), false));
        append(before, turn);
    }

    /** 模拟问答回复，核对设定按本局读取，目录缺失时不会阻断对原文的咨询。 */
    @Test
    void includesWorldSettingWithoutRequiringIt() throws Exception {
        replies.add(mapper.createObjectNode().put("kind", "ANSWER").put("answer", "说明"));
        service.ask("demo", question(1));
        assertEquals("明砂遇水会发光。", mapper.readTree(consultationInput).path("worldSetting").asText());
        when(content.world("isekai_grey")).thenThrow(new WorldContentException("世界书已删除"));
        replies.add(mapper.createObjectNode().put("kind", "ANSWER").put("answer", "仅依据原文"));
        service.ask("demo", question(1));
        assertNull(mapper.readTree(consultationInput).path("worldSetting").textValue());
        assertEquals(1, repository.load("demo").orElseThrow().revision());
    }

    /** 提交测试回合。@param before 初态 @param id 回合标识 */
    private void append(GameInstance<?> before, UUID id) {
        GameInstance<?> after = before.withRevision(before.revision() + 1);
        repository.saveTurn(before, after, new TurnEntry(new TurnInput(id, "多少钱？", true), after.revision(),
                new Narration("你答应了。", List.of("启程"), false, "original-request"), List.of(), List.of()));
    }

    /** 构造与当前存档绑定的问题。@param revision 当前版本 */
    private Question question(long revision) {
        return new Question(revision, turn, "核对这句", List.of(), "", null);
    }

    /** 准备原文替换。 */
    private Correction preview() {
        replies.add(mapper.createObjectNode().put("answer", "只是询价。").put("kind", "TEXT")
                .put("original", "你答应了").put("replacement", "他等你答复"));
        return service.ask("demo", question(1)).proposal();
    }

    /** 达到字数边界仍只读，超限与跨局引用拒绝。 */
    @Test void consultationNeverAdvances() {
        replies.add(mapper.createObjectNode().put("answer", "答".repeat(GmConsultation.MAX_ANSWER)).put("kind", "ANSWER"));
        assertNull(service.ask("demo", new Question(1L, turn, "问".repeat(GmConsultation.MAX_QUESTION), null, "", null)).proposal());
        assertThrows(GameRequestException.class, () -> service.ask("demo",
                new Question(1L, turn, "问".repeat(GmConsultation.MAX_QUESTION + 1), null, "", null)));
        assertThrows(GameRequestException.class, () -> service.ask("demo", new Question(1L, UUID.randomUUID(), "问", null, "", null)));
        assertEquals(1, repository.load("demo").orElseThrow().revision());
        assertEquals(1, repository.history("demo").turns().size());
    }

    /** 越权和第二次错误输出均被拒绝，原文不变。 */
    @Test void rejectsActionsAndBadQuotes() {
        replies.add(mapper.createObjectNode().put("answer", "已扣钱").put("kind", "ANSWER").put("action", "buy"));
        replies.add(mapper.createObjectNode().put("answer", "修改").put("kind", "TEXT").put("original", "无此句").put("replacement", "改"));
        assertThrows(NarrativeProviderException.class, () -> service.ask("demo", question(1)));
        assertTrue(replies.isEmpty());
        assertTrue(service.overview("demo").changes().isEmpty());
    }

    /** 确认一次，重复确认只读回执，重载仍显示修订且不重放旧选项。 */
    @Test void confirmsOnceAndReloads() {
        Correction change = preview();
        assertEquals(1, repository.load("demo").orElseThrow().revision());
        assertEquals(change, service.confirm("demo", 1, change.id()));
        assertEquals(change, service.confirm("demo", 1, change.id()));
        assertEquals(2, repository.load("demo").orElseThrow().revision());
        assertEquals(new Narration("他等你答复。", List.of(), false, "original-request"),
                repository.history("demo").turns().getFirst().display());
        assertEquals("你答应了。", service.overview("demo").changes().getFirst().before());
        assertEquals(1, repository.history("demo").turns().size());
    }

    /** 取消的卡片、旧版本和非最新引用均不可写入。 */
    @Test void refusesExpiredPreview() {
        Correction cancelled = preview();
        service.cancel("demo", cancelled.id());
        assertThrows(GameRequestException.class, () -> service.confirm("demo", 1, cancelled.id()));
        Correction old = preview();
        append(repository.load("demo").orElseThrow(), UUID.randomUUID());
        assertThrows(GameRequestException.class, () -> service.confirm("demo", 1, old.id()));
        replies.add(mapper.createObjectNode().put("answer", "旧文").put("kind", "TEXT").put("original", "你答应了").put("replacement", "改"));
        assertNull(service.ask("demo", question(2)).proposal());
    }

    /** 以真实引擎使用药物，构造只有数量异常的测试样本。 */
    private EngineResolution<ApState> medicine() {
        ApState start = new ApRulesetRuntime().initialize(new ApRulesetRuntime.ApInitializationRequest("旅人", 16, "未定", CharacterFixture.scholar(), "adventure"));
        ApInventory inventory = start.player().inventory().add(new ApItem("medicine", "止血药", "consumable", 3,
                ApItemEffect.potion(), "", 0, 0)).add(new ApItem("other", "止血药", "consumable", 1,
                new ApItemEffect(1, 0, false, List.of(), 0, 0, 0), "", 0, 0));
        ApState initial = start.withPlayer(start.player().withInventory(inventory).withVitality(1, start.spCurrent()));
        WorldState world = repository.beforeTurn("demo", turn).orElseThrow().worldState();
        GameInstance<?> before = GameInstance.initialized("medicine", world, CharacterProfile.defaults(), "ap", "baseline-1", initial);
        repository.saveOpening(before, null);
        EngineResolution<ApState> result = new ApGameEngineRuntime().resolve(initial, new ActionIntent("use_item", "",
                List.of(new ActionIntent.Argument("itemId", new InitializationValue.Text("medicine")))));
        ApState next = result.nextState();
        ApState inconsistent = next.withPlayer(next.player().withInventory(next.player().inventory().remove("medicine", 1)));
        repository.saveTurn(before, before.withProgress(world.withRevision(1), inconsistent), new TurnEntry(
                new TurnInput(turn, "喝一瓶", true), 1, new Narration("还剩两瓶。", List.of(), false), result.events(), List.of()));
        return result;
    }

    /** 仅恢复事件指定的条目，重复确认、回溯与同名条目不产生额外变化。 */
    @Test void repairsSingleVerifiedCount() {
        EngineResolution<ApState> expected = medicine();
        replies.add(mapper.createObjectNode().put("kind", "REPAIR").put("answer", "核对数量"));
        Correction plan = service.ask("medicine", question(1)).proposal();
        assertNotNull(plan);
        assertEquals("medicine", plan.objectId());
        assertEquals(plan, service.confirm("medicine", 1, plan.id()));
        assertEquals(plan, service.confirm("medicine", 1, plan.id()));
        GameInstance<?> saved = repository.load("medicine").orElseThrow();
        assertEquals(expected.nextState(), saved.rulesetState());
        assertEquals(2, saved.revision());
        assertEquals(expected.events(), repository.history("medicine").turns().getFirst().events());
        replies.add(mapper.createObjectNode().put("kind", "REPAIR").put("answer", "再试"));
        assertNull(service.ask("medicine", question(2)).proposal());
        repository.rewind(saved, turn);
        assertTrue(service.overview("medicine").changes().isEmpty());
        assertThrows(GameRequestException.class, () -> service.confirm("medicine", 1, plan.id()));
    }

    /** 证明不足、多事件或其他属性变化时引擎拒绝，正常背包也不会重复补药。 */
    @Test void refusesUnprovenRepair() {
        EngineResolution<ApState> result = medicine();
        ApState before = (ApState) repository.beforeTurn("medicine", turn).orElseThrow().rulesetState();
        ApState current = (ApState) repository.load("medicine").orElseThrow().rulesetState();
        ConfirmedEvent event = result.events().getFirst();
        assertTrue(current.verifyRepair(before, List.of()).isEmpty());
        assertTrue(current.verifyRepair(before, List.of(event, event)).isEmpty());
        assertTrue(current.verifyRepair(before, List.of(new ConfirmedEvent("ap", "use_item", "喝药",
                event.amount(), "player", "medicine"))).isEmpty());
        assertTrue(result.nextState().verifyRepair(before, result.events()).isEmpty());
        assertTrue(current.withPlayer(current.player().withVitality(1, current.spCurrent())).verifyRepair(before, result.events()).isEmpty());
        replies.add(mapper.createObjectNode().put("kind", "REPAIR").put("answer", "试图补药"));
        assertNull(service.ask("demo", question(1)).proposal());
    }

    /** 预览后证据变化，即使修订号相同也要重新校验。 */
    @Test void rechecksBeforeCommit() {
        EngineResolution<ApState> expected = medicine();
        replies.add(mapper.createObjectNode().put("kind", "REPAIR").put("answer", "核对数量"));
        Correction plan = service.ask("medicine", question(1)).proposal();
        GameInstance<?> saved = repository.load("medicine").orElseThrow();
        repository.save(saved.withProgress(saved.worldState(), expected.nextState()));
        assertThrows(GameRequestException.class, () -> service.confirm("medicine", 1, plan.id()));
        assertTrue(service.overview("medicine").changes().isEmpty());
    }

    /** 分支回溯恢复之前有效的约定，旧停用回执不能重放。 */
    @Test void agreementsFollowRewind() {
        replies.add(mapper.createObjectNode().put("answer", "建议").put("kind", "RULE").put("replacement", "等".repeat(GmConsultation.MAX_RULE)));
        Correction change = service.ask("demo", question(1)).proposal();
        service.confirm("demo", 1, change.id());
        UUID later = UUID.randomUUID();
        append(repository.load("demo").orElseThrow(), later);
        Correction off = service.disable("demo", 3, change.id());
        service.confirm("demo", 3, off.id());
        assertTrue(service.overview("demo").rules().isEmpty());
        repository.rewind(repository.load("demo").orElseThrow(), later);
        assertEquals(List.of(change), service.overview("demo").rules());
        assertThrows(GameRequestException.class, () -> service.confirm("demo", 3, off.id()));
        repository.rewind(repository.load("demo").orElseThrow(), turn);
        assertTrue(service.overview("demo").changes().isEmpty());
    }
}
