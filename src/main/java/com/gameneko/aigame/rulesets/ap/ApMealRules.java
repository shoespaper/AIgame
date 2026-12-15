package com.gameneko.aigame.rulesets.ap;

import com.gameneko.aigame.engine.ConfirmedEvent;
import com.gameneko.aigame.engine.EngineResolution;
import com.gameneko.aigame.engine.InitializationValue;
import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ApState;
import com.gameneko.aigame.engine.WorldState;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 按难度和权威时间划分餐段，只检查漏餐，不自动选择或消耗食品。 */
final class ApMealRules {
    private static final Map<String, Integer> MEALS_PER_DAY = Map.of("story", 2, "adventure", 2, "hard", 3, "nightmare", 3);

    /** 阻止实例化无状态规则组件。 */
    private ApMealRules() {}

    /** 返回难度对应的每日餐数。
     * @param difficulty 已校验的AP难度标识
     */
    static int mealsPerDay(String difficulty) {
        Integer count = MEALS_PER_DAY.get(difficulty);
        if (count == null) throw new IllegalArgumentException("未知饮食难度：" + difficulty);
        return count;
    }

    /** 根据现有日期和时段生成当前餐段身份。
     * @param difficulty 已校验的AP难度标识
     * @param world 当前权威世界时间
     */
    static String windowId(String difficulty, WorldState world) {
        String period = world.period().id();
        return world.day() + ":" + (mealsPerDay(difficulty) == 2 && !"evening".equals(period) ? "daylight" : period);
    }

    /** 切换餐段时结算刚结束的一餐，初始化和同餐重复调用均不处罚。
     * @param state 时段切换前的AP状态
     * @param world 新时段的权威世界状态，跨多时段由编排逐次调用
     */
    static EngineResolution<ApState> onPeriodStarted(ApState state, WorldState world) {
        ApSystems previous = state.systems();
        String window = windowId(state.difficulty(), world);
        if (window.equals(previous.mealWindowId())) return new EngineResolution<>(state, List.of());
        int level = previous.hungerLevel();
        boolean initialized = !previous.mealWindowId().isEmpty();
        if (initialized && !previous.mealSatisfied()) level = Math.min(3, level + 1);
        ApState next = state.withSystems(previous.withMealState(level, window, initialized ? false : previous.mealSatisfied()));
        if (!initialized) return new EngineResolution<>(next, List.of());
        boolean firstHunger = previous.hungerLevel() == 0 && level > 0;
        String description = "上一餐" + (previous.mealSatisfied() ? "已进食" : "未进食")
                + "，饥饿lv" + previous.hungerLevel() + "→lv" + level + "。新餐段尚未进食，背包食品未自动消耗。"
                + effectDescription(level)
                + (firstHunger ? "首次感到饥饿。" : "");
        ConfirmedEvent event = new ConfirmedEvent("ap", "meal_window_started", description, level, "player", window,
                Map.of("hungerBefore", new InitializationValue.IntegerNumber(previous.hungerLevel()),
                        "hungerAfter", new InitializationValue.IntegerNumber(level),
                        "firstHunger", new InitializationValue.Flag(firstHunger),
                        "previousMealSatisfied", new InitializationValue.Flag(previous.mealSatisfied()),
                        "mealWindowId", new InitializationValue.Text(window)));
        return new EngineResolution<>(next, List.of(event));
    }

    /** 描述当前等级的实际约束，不为lv1附加旧版惩罚。
     * @param level 当前饥饿等级，0至3
     */
    static String effectDescription(int level) {
        return switch (level) {
            case 0 -> "无饥饿限制。";
            case 1 -> "饥饿lv1不影响AP。";
            case 2 -> "AP有效上限减半，仍可接任务与战斗，战斗休息可在有效上限内恢复。";
            case 3 -> "不能接取新任务。可以开战，战斗AP为0/0，休息仅让过回合。可主动进食解除饥饿。";
            default -> throw new IllegalArgumentException("饥饿等级必须为0至3");
        };
    }

    /** 生成与难度映射共用的模型规则说明。 */
    static String instruction() {
        String mapping = MEALS_PER_DAY.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .map(entry -> entry.getKey() + "每天" + entry.getValue() + "餐").collect(Collectors.joining("、"));
        return mapping + "。两餐按白天（上午下午合并）、晚上，三餐按上午、下午、晚上。"
                + "餐段结束未吃才升级饥饿，不自动扣粮。玩家明确说吃食品才提交use_item；一份补给食品清除全部饥饿并记本餐已吃，多吃不预支。"
                + "lv1无AP惩罚，lv2 AP上限减半但可恢复，lv3不能接新任务，可开战，战斗AP为0/0，休息不恢复。仅此时使用充饥食品免AP，仍占一回合，进食后恢复上限，当前AP仍为0。首次登记饥饿须按确认事件在正文描写，之后持续状态不必反复提醒。";
    }
}
