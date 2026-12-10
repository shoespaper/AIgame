package com.gameneko.aigame.rulesets.ap;

/** 记录一次已经结算的物品使用，供回执和 GM 描写共同引用。
 * @param itemId 被消耗的稳定条目标识
 * @param itemName 结算时的物品名称
 * @param count 实际消耗数量
 * @param hpRecovery 实际恢复生命量，已经受上限截断
 * @param spRecovery 实际恢复法力量，已经受上限截断
 * @param remainingCount 本次消耗后同一条目剩余份数，为零时已移除
 */
public record ApItemUseReceipt(String itemId, String itemName, long count, int hpRecovery, int spRecovery, long remainingCount) {}
