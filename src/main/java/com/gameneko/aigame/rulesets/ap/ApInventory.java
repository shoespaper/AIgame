package com.gameneko.aigame.rulesets.ap;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** 管理唯一背包的不可变条目、同质合并、精确扣减与只读汇总。
 * @param items 当前物品集合，不能为空
 */
public record ApInventory(@JsonValue List<ApItem> items) {
    /** 复制条目并拒绝重复 ID 或尚未合并的同质条目。
     * @param items 当前背包物品列表
     */
    @JsonCreator(mode = JsonCreator.Mode.DELEGATING)
    public ApInventory {
        items = List.copyOf(items);
        Set<String> ids = new HashSet<>();
        for (int i = 0; i < items.size(); i++) {
            ApItem item = items.get(i);
            if (!ids.add(item.id())) throw new IllegalArgumentException("背包物品 ID 重复");
            for (int j = 0; j < i; j++) if (item.sameKind(items.get(j))) throw new IllegalArgumentException("同质物品须合并数量");
        }
    }

    /** 返回空背包。 */
    public static ApInventory empty() { return new ApInventory(List.of()); }

    /** 把物品加入背包，同质时保留原条目 ID。
     * @param item 已校验的新物品描述
     */
    public ApInventory add(ApItem item) {
        List<ApItem> next = new ArrayList<>(items);
        for (int i = 0; i < next.size(); i++) {
            ApItem existing = next.get(i);
            if (existing.sameKind(item)) {
                next.set(i, existing.withCount(Math.addExact(existing.count(), item.count())));
                return new ApInventory(next);
            }
            if (existing.id().equals(item.id())) throw new IllegalArgumentException("不同物品不能共用 ID");
        }
        next.add(item);
        return new ApInventory(next);
    }

    /** 原子合并整批物品，失败时原背包不变。@param additions 本次新增条目 */
    public ApInventory addAll(List<ApItem> additions) {
        ApInventory next = this;
        for (ApItem item : additions) next = next.add(item);
        return next;
    }

    /** 按 ID 获取当前持有条目，不按名称回退。
     * @param itemId 当前物品稳定 ID
     */
    public ApItem require(String itemId) {
        return items.stream().filter(item -> item.id().equals(itemId)).findFirst()
                .orElseThrow(() -> new IllegalArgumentException("当前背包不存在指定物品 ID：" + itemId));
    }

    /** 精确扣减一条物品，用尽后删除。
     * @param itemId 当前物品 ID
     * @param count 正整数消耗数量
     */
    public ApInventory remove(String itemId, long count) {
        ApItem item = require(itemId);
        if (count <= 0 || count > item.count()) throw new IllegalArgumentException("指定物品数量不足或消耗量无效");
        List<ApItem> next = new ArrayList<>(items);
        int index = next.indexOf(item);
        if (count == item.count()) next.remove(index); else next.set(index, item.withCount(item.count() - count));
        return new ApInventory(next);
    }

    /** 根据当前物品计算铜币总枚数。 */
    public long copper() { return items.stream().filter(item -> "currency".equals(item.type()) && "铜币".equals(item.name())).mapToLong(ApItem::count).reduce(0, Math::addExact); }

    /** 根据食品效果计算可用补给份数。 */
    public long foodCount() { return items.stream().filter(item -> item.effects().supplyUnits() > 0).mapToLong(ApItem::count).reduce(0, Math::addExact); }

    /** 生成物品化的初始钱粮药背包。
     * @param copper 铜币枚数
     * @param food 一份补给食物的数量
     * @param potions 基础药水瓶数
     */
    public static ApInventory supplies(long copper, long food, long potions) {
        ApInventory next = empty();
        if (copper < 0 || food < 0 || potions < 0) throw new IllegalArgumentException("初始物品数量不能为负数");
        if (copper > 0) next = next.add(new ApItem("铜币", "currency", "", copper));
        if (food > 0) next = next.add(new ApItem(null, "干粮", "food", food, ApItemEffect.food(), "", 0, 0));
        if (potions > 0) next = next.add(new ApItem(null, "基础药水", "consumable", potions, ApItemEffect.potion(), "", 0, 0));
        return next;
    }
}
