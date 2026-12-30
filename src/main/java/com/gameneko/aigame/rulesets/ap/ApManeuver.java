package com.gameneko.aigame.rulesets.ap;

import com.gameneko.aigame.engine.ActionIntent;
import com.gameneko.aigame.engine.EngineActionChoice;
import com.gameneko.aigame.engine.InitializationValue;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.Objects;
import java.util.stream.Collectors;

/** 特殊行动的规则档位。GM 提供场景描述，玩家选择实际目标，引擎绑定消耗与判定。 */
enum ApManeuver {
    QUICK("巧击", 1, 90, 75, 0),
    TEAM("强袭", 3, 75, 150, 50),
    RISK("险攻", 3, 55, 250, 0),
    FINISH("决胜", 4, 30, 0, 0);

    final String title;
    final int cost;
    final int chance;
    final int power;
    final int miss;

    /** 定义一个策略档位。
     * @param title 选项前缀
     * @param cost 行动点开销
     * @param chance 成功率百分比
     * @param power 成功时威力百分比，决胜直接结束战斗
     * @param miss 失手时威力百分比
     */
    ApManeuver(String title, int cost, int chance, int power, int miss) {
        this.title = title;
        this.cost = cost;
        this.chance = chance;
        this.power = power;
        this.miss = miss;
    }

    /** 生成供模型和玩家共同使用的效果摘要。 */
    private String summary() {
        return title + " " + cost + " AP · " + chance + "% · " + (this == FINISH ? "成功击败全敌" : "成功威力 " + power + "%")
                + (miss == 0 ? "，失手无伤害" : "，失手威力 " + miss + "%");
    }

    /** 根据本场观察进度限制高收益档位。@param surveyed 是否已观察战场 */
    boolean unlocked(boolean surveyed) {
        return surveyed || this == QUICK || this == TEAM;
    }

    /** 按当前行动点和观察进度列出可支付的特殊行动，避免将未解锁的档位写入正文。
     * @param surveyed 是否已观察战场
     * @param availableAp 轮到玩家时剩余的行动点
     */
    static String instruction(boolean surveyed, int availableAp) {
        String moves = Arrays.stream(values()).filter(move -> move.unlocked(surveyed) && move.cost <= availableAp)
                .map(ApManeuver::summary).collect(Collectors.joining("；"));
        if (moves.isEmpty()) return "当前行动点不足以使用特殊行动，options 只提示查看可用按钮。";
        return "战斗进行中，当前 " + availableAp + " AP，仍可出招。options 只列以下可用特殊行动，其他操作由按钮提供。"
                + moves + "。每条写成「档位｜目标ID｜具体做法」，目标ID用存活敌人实例id，通用动作或决胜用任意。"
                + "做法交代出手与伤害来源，省略数值、目标名称、方位和编号，界面另显目标。"
                + (surveyed && availableAp >= RISK.cost ? "优先利用观察发现，仅有合理全歼机会才给决胜。" : "")
                + "不得使用库存或消耗道具，道具另走物品菜单。"
                + "可利用环境或在场同伴，协助者下一轮休整，没有独立数值和额外回合。用过的一次性环境和已识破的骗术不再提供。";
    }

    /** 匹配已知档位。@param option 当前时间线中的建议 */
    static ApManeuver parse(String option) {
        return Arrays.stream(values()).filter(m -> option.length() > m.title.length() + 1
                && (option.startsWith(m.title + "｜") || option.startsWith(m.title + "|"))).findFirst().orElse(null);
    }

    /** 读取目标绑定，通用建议使用任意。@param plan 档位、目标和做法 */
    static String binding(String plan) {
        String[] fields = plan.replace('|', '｜').split("｜", -1);
        if (fields.length != 3 || fields[1].isBlank() || fields[2].isBlank()) return null;
        return fields[1];
    }

    /** 基于已保存的建议与活着的对手生成稳定选项，描写缺失时仍提供基础战术。
     * @param battle 当前战斗
     * @param options 本轮 GM 建议
     */
    static List<EngineActionChoice> choices(ApBattle.Snapshot battle, List<String> options) {
        boolean surveyed = battle.surveyed();
        List<EngineActionChoice> result = new ArrayList<>();
        for (ApBattle.Combatant enemy : battle.combatants()) {
            if (enemy.player() || !enemy.alive()) continue;
            List<String> plans = new ArrayList<>(options.stream().filter(s -> parse(s) != null && parse(s).unlocked(surveyed)
                    && (Objects.equals(binding(s), "任意") || enemy.id().equals(binding(s)))).distinct().toList());
            if (plans.stream().noneMatch(plan -> parse(plan) == QUICK)) plans.add("巧击｜任意｜佯攻后快速出手");
            if (plans.stream().noneMatch(plan -> parse(plan) == TEAM)) plans.add("强袭｜任意｜抢步压近，连续猛击");
            if (surveyed && plans.stream().noneMatch(plan -> parse(plan) == RISK || parse(plan) == FINISH)) {
                plans.add("险攻｜任意｜看准动作间隙，放弃防守全力突击");
            }
            for (String plan : plans.stream().distinct().toList()) {
                ApManeuver move = parse(plan);
                String key = UUID.nameUUIDFromBytes(plan.getBytes(StandardCharsets.UTF_8)).toString();
                String label = (move.unlocked(false) ? "" : "观察发现 · ") + plan.replace('|', '｜').split("｜", -1)[2] + " → "
                        + (move == FINISH ? "全体敌人" : enemy.name()) + " · " + move.summary();
                String reason = battle.currentActor().currentAp() < move.cost ? "行动点不足" : null;
                ActionIntent intent = new ActionIntent("battle_special", enemy.id(), List.of(
                        new ActionIntent.Argument("kind", new InitializationValue.Text(move.name()))));
                result.add(new EngineActionChoice("special:" + enemy.id() + ":" + key, label, intent, null,
                        new EngineActionChoice.Presentation(true, reason)));
            }
        }
        return List.copyOf(result);
    }
}
