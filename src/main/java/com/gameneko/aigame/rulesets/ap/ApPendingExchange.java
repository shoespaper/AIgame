package com.gameneko.aigame.rulesets.ap;

import com.gameneko.aigame.rulesets.ap.ApRulesetRuntime.ExchangeWithNpc;

/** 记录一份已经谈妥、等待玩家处理的 AP 交换方案。
 * @param id 服务端生成的稳定方案标识
 * @param npcName 方案确认时展示的 NPC 名称
 * @param exchange 方案绑定的双方交付内容
 */
public record ApPendingExchange(String id, String npcName, ExchangeWithNpc exchange) {}
