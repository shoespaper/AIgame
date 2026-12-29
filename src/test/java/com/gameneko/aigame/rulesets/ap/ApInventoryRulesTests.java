package com.gameneko.aigame.rulesets.ap;

import com.gameneko.aigame.CharacterFixture;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.engine.ActionIntent;
import com.gameneko.aigame.engine.ActionProtocol;
import com.gameneko.aigame.engine.CharacterProfile;
import com.gameneko.aigame.engine.InitializationValue;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ApState;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;
import java.util.Collections;
import java.io.IOException;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** 验证统一背包、精确使用、无库存交付与复杂协议的边界。 */
class ApInventoryRulesTests {
    private final ObjectMapper mapper = new ObjectMapper();

    /** 同质物品忽略来源合并，不同规则效果保留不同条目。 */
    @Test
    void mergeIdentityAndZeroRemoval() throws Exception {
        ApItem first = medicine("药水", 5, 2);
        ApInventory bag = ApInventory.empty().add(first).add(medicine("药水", 5, 3)).add(medicine("药水", 20, 1));
        assertEquals(2, bag.items().size());
        assertEquals(5, bag.require(first.id()).count());
        assertEquals(bag, mapper.readValue(mapper.writeValueAsString(bag), ApInventory.class));
        ApInventory consumed = bag.remove(first.id(), 5);
        assertThrows(IllegalArgumentException.class, () -> consumed.require(first.id()));
        ApInventory reacquired = consumed.add(medicine("药水", 5, 1));
        assertThrows(IllegalArgumentException.class, () -> reacquired.require(first.id()));
        assertEquals(2, first.count());
    }

    /** 数量非法或合并超过上限时原背包保持不变。 */
    @Test
    void boundedCountsAndDuplicateIdentity() {
        ApItem item = medicine("药", 5, ApItem.MAX_COUNT);
        ApInventory bag = ApInventory.empty().add(item);
        assertThrows(IllegalArgumentException.class, () -> bag.add(medicine("药", 5, 1)));
        assertThrows(IllegalArgumentException.class, () -> bag.remove(item.id(), 0));
        assertThrows(IllegalArgumentException.class, () -> bag.remove(item.id(), ApItem.MAX_COUNT + 1));
        assertThrows(IllegalArgumentException.class, () -> new ApInventory(List.of(item, item)));
        assertEquals(ApItem.MAX_COUNT, bag.require(item.id()).count());
    }

    /** 名称不参与用药分流，恢复按上限截断且其他物品不变。
     * @param name 容易触发旧别名逻辑的药名
     */
    @ParameterizedTest
    @ValueSource(strings = {"药水", "potion", "向导特制药"})
    void usesExactItemAndActualHealing(String name) throws Exception {
        ApGameEngineRuntime engine = engine();
        ApState state = initial(engine);
        ApItem selected = medicine(name, 5, 1);
        state = state.withPlayer(state.player().withInventory(state.player().inventory().add(selected))).withVitality(state.hpMax() - 2, state.spCurrent());
        ApItemUseRules.Result result = ApItemUseRules.use(state.player(), selected.id());
        assertEquals(2, result.hp());
        assertEquals(state.hpMax(), result.player().hpCurrent());
        assertThrows(IllegalArgumentException.class, () -> result.player().inventory().require(selected.id()));
        assertEquals(state.player().inventory().copper(), result.player().inventory().copper());
        assertEquals(selected.id(), result.receipt().itemId());
        assertEquals(1, result.receipt().count());
        assertEquals(0, result.receipt().remainingCount());
    }

    /** 删除旧动作、名称参数、未知 ID 与重复参数，均不得替换物品。 */
    @Test
    void rejectsObsoleteOrAmbiguousCommands() throws Exception {
        ApGameEngineRuntime engine = engine();
        ApState state = initial(engine);
        for (ActionIntent action : List.of(new ActionIntent("use_potion", "", List.of()),
                new ActionIntent("use_item", "药水", List.of()),
                new ActionIntent("use_item", "", List.of(text("itemName", "基础药水"))),
                new ActionIntent("use_item", "", List.of(text("itemId", "missing"))),
                new ActionIntent("use_item", "", List.of(text("itemId", "a"), text("itemId", "b"))))) {
            assertThrows(IllegalArgumentException.class, () -> engine.resolve(state, action));
        }
        ApItem potion = state.inventory().stream().filter(item -> item.effects().requiresMissingHp()).findFirst().orElseThrow();
        assertThrows(IllegalArgumentException.class, () -> ApItemUseRules.use(state.player(), potion.id()));
    }

    /** 面包与肉干都能补给，币值直接以枚数结算，无效果字段保持空对象。 */
    @Test
    void foodAndMoneyUseItems() throws Exception {
        ApInventory bag = ApInventory.empty().add(new ApItem(null, "面包", "food", 2, ApItemEffect.food(), "", 0, 0))
                .add(new ApItem(null, "肉干", "food", 3, ApItemEffect.food(), "", 0, 0)).add(new ApItem("铜币", "currency", "", 7));
        assertEquals(5, bag.foodCount());
        assertEquals(7, bag.copper());
        assertTrue(mapper.valueToTree(bag.items().get(2)).path("effects").isEmpty());
        ApGameEngineRuntime engine = engine();
        ApState state = initial(engine).withPlayer(initial(engine).player().withInventory(bag));
        ApState used = engine.resolve(state, new ActionIntent("use_item", "", List.of(text("itemId", bag.items().getFirst().id())))).nextState();
        assertEquals(4, used.player().inventory().foodCount());
        assertEquals(7, used.player().inventory().copper());
    }

    /** 新人物不持库存，合法交付可结算，重复扣款和余额不足原子拒绝。 */
    @Test
    void exchangeChecksOnlyPlayerAssets() throws Exception {
        ApGameEngineRuntime engine = engine();
        ApState state = engine.resolve(initial(engine), new ActionIntent("register_npc", "", List.of(text("npcId", "smith"), text("name", "铁匠"), text("npcType", "smith")))).nextState();
        ApItem copper = state.inventory().stream().filter(item -> item.type().equals("currency")).findFirst().orElseThrow();
        ApRulesetRuntime.InventoryPayment payment = new ApRulesetRuntime.InventoryPayment(copper.id(), 2);
        ApItem goods = medicine("铁匠赠药", 3, 1);
        ApState next = ApExchangeRules.resolve(state, new ApRulesetRuntime.ExchangeWithNpc("smith", List.of(payment), List.of(goods))).nextState();
        assertEquals(state.player().inventory().copper() - 2, next.player().inventory().copper());
        assertEquals(goods, next.player().inventory().require(goods.id()));
        assertFalse(mapper.valueToTree(next.systems().npcs().getFirst()).has("inventory"));
        ApState before = state;
        assertThrows(IllegalArgumentException.class, () -> ApExchangeRules.resolve(before, new ApRulesetRuntime.ExchangeWithNpc("smith", List.of(payment, payment), List.of(goods))));
        assertThrows(IllegalArgumentException.class, () -> ApExchangeRules.resolve(before, new ApRulesetRuntime.ExchangeWithNpc("smith", List.of(new ApRulesetRuntime.InventoryPayment(copper.id(), copper.count() + 1)), List.of(goods))));
        assertEquals(copper.count(), state.player().inventory().copper());
    }

    /** 未实现和格式错误的物品效果拒绝登记。
     * @param json 非法物品 JSON
     */
    @ParameterizedTest
    @ValueSource(strings = {
            "{\"name\":\"药\",\"type\":\"consumable\",\"count\":1,\"effects\":{\"hpRecovery\":\"5\"}}",
            "{\"name\":\"药\",\"type\":\"consumable\",\"count\":1,\"effects\":{\"teleport\":1}}",
            "{\"name\":\"药\",\"type\":\"consumable\",\"count\":0,\"effects\":{}}",
            "{\"name\":\"药\",\"type\":\"consumable\",\"count\":1,\"effects\":{\"battlePowerBonus\":1}}",
            "{\"name\":\"铜币\",\"type\":\"currency\",\"count\":1,\"effects\":{\"hpRecovery\":1}}"
    })
    void rejectsInvalidItemDescriptions(String json) throws Exception {
        JsonNode node = mapper.readTree(json);
        assertThrows(IllegalArgumentException.class, () -> ApItemProtocol.read(node));
    }

    /** 效果类型说明与实际校验共用字段定义，纠错明确指出布尔字段。 */
    @Test
    void effectTypeHintsIdentifyRejectedBooleanLists() throws Exception {
        assertTrue(ApItemProtocol.instruction().contains("clearStatuses（布尔值true/false）"));
        JsonNode wrong = mapper.readTree("{\"name\":\"解毒剂\",\"type\":\"consumable\",\"count\":1,\"effects\":{\"clearStatuses\":[\"poison\"]}}");
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class, () -> ApItemProtocol.read(wrong));
        assertTrue(failure.getMessage().contains("effects.clearStatuses"));
        assertTrue(failure.getMessage().contains("true/false"));
        ApItem valid = ApItemProtocol.read(mapper.readTree("{\"name\":\"解毒剂\",\"type\":\"consumable\",\"count\":1,\"effects\":{\"clearStatuses\":true}}"));
        assertTrue(valid.effects().clearStatuses());
    }

    /** 通用协议边界与模型提示共用定义，拒绝超长、超深与空值。 */
    @Test
    void protocolBoundaries() throws Exception {
        assertDoesNotThrow(() -> ActionProtocol.validateTree(mapper.valueToTree(Map.of("text", "x".repeat(ActionProtocol.MAX_TEXT)))));
        assertThrows(IllegalArgumentException.class, () -> ActionProtocol.validateTree(mapper.valueToTree(Map.of("text", "x".repeat(ActionProtocol.MAX_TEXT + 1)))));
        assertThrows(IllegalArgumentException.class, () -> ActionProtocol.validateTree(mapper.readTree("[null]")));
        assertThrows(IllegalArgumentException.class, () -> ActionProtocol.validateTree(mapper.readTree("[[[[[[[[0]]]]]]]]")));
        assertThrows(IllegalArgumentException.class, () -> ActionProtocol.validateTree(mapper.valueToTree(Collections.nCopies(ActionProtocol.MAX_ENTRIES + 1, 1))));
    }

    /** 怪物开战时固定掉落，胜利时用背包同质合并规则一次发放。 */
    @Test
    void structuredLootSettlesOnVictory() throws Exception {
        ApGameEngineRuntime engine = engine();
        ApState initial = initial(engine);
        ApItem old = medicine("药水", 5, 2);
        initial = initial.withPlayer(initial.player().withInventory(initial.player().inventory().add(old)));
        JsonNode drops = mapper.valueToTree(List.of(Map.of("name", "药水", "type", "consumable", "count", 3, "effects", Map.of("hpRecovery", 5))));
        ApState state = engine.resolve(initial, new ActionIntent("start_battle", "", List.of(text("monsterId", "basic_attack"), new ActionIntent.Argument("loot", new InitializationValue.ListValue(drops))))).nextState();
        for (int turn = 0; turn < 15 && state.battle().active(); turn++) {
            String action = state.battle().combatant("player").currentAp() >= 2 ? "attack" : "battle_rest";
            state = engine.resolve(state, new ActionIntent(action, action.equals("attack") ? "enemy-1" : "", List.of())).nextState();
        }
        assertEquals(ApBattle.Result.VICTORY, state.battle().result());
        assertEquals(5, state.player().inventory().require(old.id()).count());
        assertEquals(initial.player().inventory().copper() + 1, state.player().inventory().copper());
        ApState completed = state;
        assertThrows(IllegalArgumentException.class, () -> engine.resolve(completed, new ActionIntent("attack", "enemy-1", List.of())));
    }

    /** 构造无世界模板的引擎。 */
    private ApGameEngineRuntime engine() throws IOException { return ApTemplateContent.builtIn(new ApTemplatePolicy(mapper).defaults()); }

    /** 创建正常玩家状态。
     * @param engine 本次测试引擎
     */
    private ApState initial(ApGameEngineRuntime engine) { return engine.initialize(CharacterProfile.defaults(), engine.defaultInitializationAnswers(), CharacterFixture.standard()); }

    /** 创建已知效果的药品。
     * @param name 药名
     * @param hp 每份恢复量
     * @param count 数量
     */
    private ApItem medicine(String name, int hp, long count) { return new ApItem(null, name, "consumable", count, new ApItemEffect(hp, 0, false, List.of(), 0, 0, 0), "", 0, 0); }

    /** 创建结构化文本参数。
     * @param name 参数名
     * @param value 参数值
     */
    private ActionIntent.Argument text(String name, String value) { return new ActionIntent.Argument(name, new InitializationValue.Text(value)); }
}
