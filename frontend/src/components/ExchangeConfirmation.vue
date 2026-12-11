<script setup lang="ts">
import { computed, ref } from 'vue'
import type { AssetExchange } from '../api/types'
import type { ExchangePhase } from './exchangePresentation'

const props = withDefaults(defineProps<{ exchange: AssetExchange; phase?: ExchangePhase; busy?: boolean; canCancel?: boolean }>(), { phase: 'pending', busy: false, canCancel: true })
const emit = defineEmits<{ confirm: []; cancel: [] }>()
const heading = ref<HTMLHeadingElement | null>(null)
const pending = computed(() => props.phase === 'pending')
const completed = computed(() => props.phase === 'confirmed')
const title = computed(() => ({ pending: '确认这笔交换？', confirmed: '交换完成', cancelled: '这笔交易已取消', expired: '这笔交易已失效' }[props.phase]))
const status = computed(() => ({ pending: '等待你的确认', confirmed: '已成交', cancelled: '已取消', expired: '未成交' }[props.phase]))
const sides = computed(() => [{ key: 'give', label: '你付出', items: props.exchange.give }, { key: 'receive', label: '你获得', items: props.exchange.receive }])

/** 将焦点移到确认卡标题，供键盘及读屏用户先阅读条款。 */
function focus() { heading.value?.focus({ preventScroll: true }) }

/** 提交当前确认，按钮禁用期间不重复发送。 */
function confirm() { if (pending.value && !props.busy) emit('confirm') }

/** 取消当前固定方案。
 * 只有当前取消选项仍存在时才发出事件。
 */
function cancel() { if (pending.value && !props.busy && props.canCancel) emit('cancel') }

/** 显示物品分类，未知分类保留引擎提供的文字。
 * @param category 引擎提供的展示分类
 */
function typeLabel(category: string): string { return ({ currency: '货币', food: '食物', consumable: '消耗品', weapon: '武器', armor: '护甲', accessory: '饰品', material: '材料', loot: '战利品' } as Record<string, string>)[category] ?? category }

defineExpose({ focus })
</script>

<template>
  <section class="exchange-card" :class="phase" aria-labelledby="exchange-heading" :aria-busy="busy">
    <div class="card-top"><span class="counterparty"><span class="portrait" aria-hidden="true">{{ exchange.counterparty.slice(0, 1) }}</span>{{ exchange.counterparty }}</span><span class="trade-status">{{ status }}</span></div>
    <h3 id="exchange-heading" ref="heading" tabindex="-1">{{ title }}</h3>
    <p class="intro">{{ pending ? '条件已经谈妥，交接前请核对两边的物品。' : completed ? '以下是这次交换的实际变化。' : '没有交接物品，你可以继续对话。' }}</p>
    <div class="exchange-sides">
      <template v-for="(side, index) in sides" :key="side.key">
        <span v-if="index" class="swap" aria-hidden="true">⇄</span>
        <section class="asset-side" :class="side.key" :aria-label="side.label">
          <h4>{{ side.label }}</h4>
          <p v-if="!side.items.length" class="empty">{{ side.key === 'give' ? '你无需交付物品' : '本次没有获得物品' }}</p>
          <article v-for="(item, itemIndex) in side.items" :key="`${item.itemId}:${itemIndex}`" class="asset-item">
            <div class="item-heading"><svg class="item-icon" viewBox="0 0 32 36" fill="none" stroke="currentColor" stroke-width="1.5" aria-hidden="true"><g v-if="item.category === 'currency'"><ellipse cx="16" cy="12" rx="11" ry="5"/><path d="M5 12v12c0 7 22 7 22 0V12M5 18c0 7 22 7 22 0M5 24c0 7 22 7 22 0"/></g><g v-else-if="item.category === 'food'"><path d="M5 24C-1 13 13 3 24 11c10 8 0 21-12 18Z"/><path d="m12 11 4 7m4-6 3 6m-15 0 4 6"/></g><g v-else><path d="M12 3h8v7l6 7v13c0 4-20 4-20 0V17l6-7Z"/><path d="M10 3h12M7 23c5-4 13 4 18 0M16 13v6m-3-3h6"/></g></svg><div><strong>{{ item.name }}</strong><span class="category">{{ typeLabel(item.category) }}</span></div><b class="quantity">× {{ item.count.toLocaleString() }}</b></div>
            <p class="effect">{{ item.effectSummary || '无主动使用效果' }}</p>
            <div class="counts"><span>{{ pending ? '整笔确认后数量' : '本次前后数量' }}</span><strong>{{ item.beforeCount.toLocaleString() }} <span class="arrow">→</span> <b>{{ item.afterCount.toLocaleString() }}</b></strong></div>
          </article>
        </section>
      </template>
    </div>
    <p class="unchanged">✓ {{ completed ? '其他物品未消耗，药品与食品没有自动使用。' : '其他物品保持不变，本次只交接物品。' }}</p>
    <footer class="card-footer"><p>{{ pending ? '请先确认或取消，再继续对话。' : completed ? '本次交付已经结算。' : '玩家资产没有因本方案发生变化。' }}</p><div v-if="pending" class="trade-actions"><button v-if="canCancel" type="button" class="cancel" :disabled="busy" @click="cancel">取消交易</button><button type="button" class="confirm" :disabled="busy" @click="confirm">{{ busy ? '正在处理…' : '确认交换 →' }}</button></div></footer>
  </section>
</template>

<style scoped>
.exchange-card{padding:21px 23px;border:1px solid #77603e;border-radius:11px;background:linear-gradient(135deg,#292923,#232830);color:#eeeae1}
.card-top,.card-footer,.item-heading,.counts{display:flex;align-items:center;justify-content:space-between;gap:12px}.counterparty{display:flex;align-items:center;gap:9px;color:#c4c9c5;font-size:13px}.portrait{display:grid;place-items:center;width:28px;height:28px;border-radius:50%;background:#424337;color:#ded7b9}.trade-status{font-size:11px;color:#e6c58e;border:1px solid #6a5736;background:#393020;padding:3px 9px;border-radius:20px;white-space:nowrap}.confirmed .trade-status{color:#9bcab9;border-color:#496d5c;background:#253b31}.cancelled .trade-status,.expired .trade-status{color:#bcc5cb;border-color:#4a535b;background:#2d343b}
h3{margin:16px 0 5px;font-size:23px;font-weight:500}h3:focus-visible{outline:2px solid #e8c18a;outline-offset:4px}.intro{margin:0;color:#b0b6b7;font-size:12px}.exchange-sides{display:grid;grid-template-columns:minmax(0,1fr) 35px minmax(0,1fr);margin:20px 0 16px;align-items:stretch}.asset-side{padding:15px;border:1px solid #4e493d;border-radius:8px;background:#1a2025;min-width:0}.asset-side.receive{border-color:#3f554c}h4{margin:0 0 15px;color:#d1b386;font-size:12px;font-weight:500}.receive h4{color:#9bcab9}.swap{display:grid;place-items:center;color:#b2a284;font-size:23px}.asset-item+.asset-item{margin-top:18px;padding-top:15px;border-top:1px solid #364047}.item-heading{justify-content:flex-start;gap:11px}.item-heading>div{min-width:0}.item-icon{width:31px;height:36px;color:#d4ad71;font-size:31px;line-height:1;flex-shrink:0}.receive .item-icon{width:31px;height:36px;color:#9bcab9}.item-heading strong{font-size:16px;font-weight:500;overflow-wrap:anywhere}.category{display:block;color:#8f9a9f;font-size:11px;margin-top:3px}.quantity{margin-left:auto;color:#d5bb93;font-size:13px;font-weight:500;white-space:nowrap}.receive .quantity{color:#9bcab9}.effect{min-height:34px;color:#c7cecf;font-size:12px;line-height:1.8;margin:13px 0 10px;overflow-wrap:anywhere}.counts{padding-top:10px;border-top:1px solid #333c41;color:#919ea3;font-size:11px;flex-wrap:wrap}.counts strong{font-weight:400;font-size:15px;color:#e6dfd0}.counts b{font-weight:400;color:#e1ba7e}.receive .counts b{color:#9bcab9}.arrow{padding:0 6px;color:#717b80}.unchanged{margin:0;color:#adb8b3;font-size:11px;line-height:1.8}.empty{margin:0;min-height:122px;color:#a2adb2;font-size:13px;display:grid;place-items:center}.card-footer{margin-top:18px;padding-top:17px;border-top:1px solid #4c493e;flex-wrap:wrap}.card-footer>p{margin:0;color:#b3b9b9;font-size:11px}.trade-actions{display:flex;gap:9px;margin-left:auto}.trade-actions button{border:1px solid #62645f;border-radius:6px;padding:10px 17px;min-height:40px;font:inherit;font-size:12px;cursor:pointer;background:#2a2e30;color:#d2d4d1}.trade-actions .confirm{background:#e8c18a;border-color:#e8c18a;color:#201e19;font-weight:700}.trade-actions button:hover:not(:disabled){filter:brightness(1.1)}.trade-actions button:disabled{opacity:.5;cursor:default}.trade-actions button:focus-visible{outline:2px solid #e8c18a;outline-offset:3px}
@media(max-width:650px){.exchange-card{padding:17px 14px}.exchange-sides{grid-template-columns:1fr;gap:10px}.swap{height:18px;transform:rotate(90deg)}.asset-side{padding:13px}h3{font-size:22px}.effect{min-height:0}.empty{min-height:55px}.trade-actions{width:100%}.trade-actions button{flex:1}.card-footer{gap:13px}}
</style>
