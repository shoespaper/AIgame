package com.gameneko.aigame.rulesets.ap;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.gameneko.aigame.engine.ActionIntent;
import com.gameneko.aigame.engine.EngineActionChoice.AssetChange;
import com.gameneko.aigame.engine.InitializationValue;
import com.gameneko.aigame.engine.WorldState.Period;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ApEvent;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ApState;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/** 解析发布条款并生成各阶段的实际支付事实。
 * @param reward 两阶段奖励
 * @param due 可省略的最后有效时段
 * @param days 从接取日算起的相对期限，零表示未指定
 */
record ApQuestTerms(ApQuest.Reward reward, ApQuest.Moment due, long days) {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final Set<String> FIELDS = Set.of("advance", "completion");
    private static final String RETENTION = "放弃、失败或逾期时已发预付由玩家保留，无需返还，验收奖励取消。";
    static final String INSTRUCTION = "仅含奖励。advance为接取即发物品列表，completion为验收另发物品列表，不含已预付部分。"
            + "两者可省略，指定物品时不传rewardType。每项沿用交换receive的完整物品描述含effects，不传id。" + RETENTION;
    static final String DEADLINE = "仅明确约定逾期失效才传deadline。预计耗时、集合与出发时间均不算期限。固定截止用{\"day\":4,\"period\":\"evening\"}，"
            + "day为实际游戏日正整数，period取" + Arrays.stream(Period.values()).map(Period::id).collect(Collectors.joining("/"))
            + "，含该时段。相对期限用{\"days\":2}，正整数天，含接取当天。两种形式互斥，无期限省略deadline。";

    /** 校验发布时的可选奖励及独立期限。
     * @param intent 单份委托动作
     * @param fixed 引擎选定的固定奖励
     */
    static ApQuestTerms read(ActionIntent intent, ApQuest.Reward fixed) {
        ApQuest.Reward reward = fixed;
        JsonNode deadline = null;
        for (ActionIntent.Argument arg : intent.arguments()) {
            if ("deadline".equals(arg.name())) {
                if (!(arg.value() instanceof InitializationValue.ObjectValue object)) throw new IllegalArgumentException(DEADLINE);
                deadline = object.value();
            }
            if (!"terms".equals(arg.name())) continue;
            if (intent.arguments().stream().anyMatch(a -> "rewardType".equals(a.name()))) {
                throw new IllegalArgumentException("terms 和 rewardType 互斥。已约定具体物品时保留 terms，移除 rewardType。");
            }
            if (!(arg.value() instanceof InitializationValue.ObjectValue object) || object.value().isEmpty()) {
                throw new IllegalArgumentException(INSTRUCTION);
            }
            JsonNode node = object.value();
            node.fieldNames().forEachRemaining(key -> {
                if (!FIELDS.contains(key)) throw new IllegalArgumentException("terms 不支持字段 " + key + "。" + DEADLINE);
            });
            reward = new ApQuest.Reward(fixed.experience(), items(node.path("advance")), items(node.path("completion")));
        }
        if (deadline == null) return new ApQuestTerms(reward, null, 0);
        if (deadline.size() == 1 && deadline.has("days")) {
            return new ApQuestTerms(reward, null, positiveDay(deadline.get("days")));
        }
        if (deadline.size() != 2 || !deadline.has("day") || !deadline.has("period")) throw new IllegalArgumentException(DEADLINE);
        String id = deadline.get("period").textValue();
        Period period = Arrays.stream(Period.values()).filter(p -> p.id().equals(id)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException(DEADLINE));
        return new ApQuestTerms(reward, new ApQuest.Moment(positiveDay(deadline.get("day")), period), 0);
    }

    /** 读取游戏日或期限天数。@param value JSON 正整数 */
    private static long positiveDay(JsonNode value) {
        if (!value.isIntegralNumber() || !value.canConvertToLong() || value.longValue() < 1)
            throw new IllegalArgumentException(DEADLINE);
        return value.longValue();
    }

    /** 按背包规则校验并合并同阶段同质奖励。@param list 可省略的奖励列表 */
    private static List<ApItem> items(JsonNode list) {
        if (list.isMissingNode()) return List.of();
        if (!list.isArray()) throw new IllegalArgumentException(INSTRUCTION);
        ApInventory inventory = ApInventory.empty();
        for (JsonNode entry : list) inventory = inventory.add(ApItemProtocol.read(entry));
        return inventory.items();
    }

    /** 生成本次实际入包数量和合并后的稳定标识，未付款阶段不生成收款记录。
     * @param q 迁移后的委托
     * @param before 迁移前状态
     * @param after 最终状态
     */
    static ApEvent event(ApQuest q, ApState before, ApState after) {
        List<ApItem> paid = switch (q.status()) {
            case ACTIVE -> q.reward().advance();
            case COMPLETED -> q.reward().completion();
            default -> List.of();
        };
        List<AssetChange> changes = paid.stream().map(item -> ApExchangePresentation.change(
                after.inventory().stream().filter(item::sameKind).findFirst().orElseThrow(), item.count(), before, after)).toList();
        String title = "「" + q.title() + "」";
        String type = switch (q.status()) {
            case AVAILABLE -> "quest_offered";
            case ACTIVE -> "quest_accepted";
            case COMPLETED -> "quest_completed";
            case FAILED -> "quest_failed";
        };
        String outcome = switch (q.status()) {
            case AVAILABLE -> "委托" + title + "已发布，尚未付款。接取发放" + summary(q.reward().advance())
                    + "，验收另发" + summary(q.reward().completion()) + "及经验" + q.reward().experience() + "。";
            case ACTIVE -> "已接取委托" + title + (paid.isEmpty() ? "，没有发放预付款或报酬。" : "，收到预付" + ApExchangePresentation.describe(changes) + "。");
            case COMPLETED -> "完成" + title + "，获得 " + q.reward().experience() + " 点经验，验收发放"
                    + ApExchangePresentation.describe(changes) + "。已结清，不重复发放预付。";
            case FAILED -> title + ("deadline_expired".equals(q.failureReason()) ? "已逾期" :
                    "abandoned".equals(q.failureReason()) ? "已放弃" : "已失败")
                    + (q.accepted() != null && !q.reward().advance().isEmpty() ? "，已发预付保留，无需返还：" + summary(q.reward().advance()) : "，无预付")
                    + "，取消验收奖励：" + summary(q.reward().completion()) + "及经验" + q.reward().experience() + "。";
        };
        if (q.status() == ApQuest.Status.ACTIVE || q.status() == ApQuest.Status.AVAILABLE) {
            if (q.due() != null) {
                outcome += "第" + q.due().day() + "天" + q.due().period().label() + "结束前有效，含该时段。";
            } else if (q.deadlineDays() > 0) {
                outcome += "自接取起有效" + q.deadlineDays() + "天，含接取当天。";
            } else {
                outcome += "无期限。";
            }
            if (!q.reward().advance().isEmpty()) outcome += RETENTION;
        }
        long xp = q.status() == ApQuest.Status.COMPLETED ? q.reward().experience() : 0;
        return new ApEvent(type, q.status() == ApQuest.Status.COMPLETED ? xp : 1, 0, outcome,
                q.questGiverNpcId(), q.questId(), null, Map.of(
                "paidItems", new InitializationValue.ListValue(MAPPER.valueToTree(changes)),
                "experience", new InitializationValue.IntegerNumber(xp),
                "status", new InitializationValue.Text(q.status().name())));
    }

    /** 描述尚未发放的约定清单。@param items 当前阶段物品 */
    private static String summary(List<ApItem> items) {
        return items.isEmpty() ? "无物品" : items.stream().map(i -> i.name() + "×" + i.count()).collect(Collectors.joining("、"));
    }
}
