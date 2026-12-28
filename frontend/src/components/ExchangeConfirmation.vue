<script setup lang="ts">
import { computed, ref } from 'vue'
import type { AssetExchange } from '../api/types'

const props = defineProps<{ exchange: AssetExchange; busy: boolean; canCancel: boolean }>()
const emit = defineEmits<{ confirm: []; cancel: [] }>()
const heading = ref<HTMLHeadingElement | null>(null)
const sides = computed(() => [
  { key: 'give', label: '你付出', items: props.exchange.give },
  { key: 'receive', label: '你获得', items: props.exchange.receive },
])

/** 将焦点移到确认卡标题，供键盘及读屏用户先阅读条款。 */
function focus() { heading.value?.focus({ preventScroll: true }) }

/** 显示物品分类，未知分类保留引擎提供的文字。
 * @param category 引擎提供的展示分类
 */
function typeLabel(category: string): string { return ({ currency: '货币', food: '食物', consumable: '消耗品', weapon: '武器', armor: '护甲', accessory: '饰品', material: '材料', loot: '战利品' } as Record<string, string>)[category] ?? category }

defineExpose({ focus })
</script>

<template>
  <section class="exchange-card" aria-labelledby="exchange-heading" :aria-busy="busy">
    <h3 id="exchange-heading" ref="heading" tabindex="-1">与 {{ exchange.counterparty }} 交换</h3>
    <div class="exchange-sides" tabindex="0" role="group" aria-label="交换明细">
      <section v-for="side in sides" :key="side.key" :class="side.key">
        <h4>{{ side.label }}</h4>
        <p v-if="!side.items.length">无</p>
        <article v-for="(item, index) in side.items" :key="item.itemId + ':' + index">
          <div class="item-heading">
            <strong>{{ item.name }} <small>{{ typeLabel(item.category) }}</small></strong>
            <b>× {{ item.count.toLocaleString() }}</b>
          </div>
          <p v-if="item.effectSummary">{{ item.effectSummary }}</p>
          <small>背包 {{ item.beforeCount.toLocaleString() }} → {{ item.afterCount.toLocaleString() }}</small>
        </article>
      </section>
    </div>
    <footer>
      <button v-if="canCancel" type="button" :disabled="busy" @click="emit('cancel')">取消交易</button>
      <button type="button" class="confirm" :disabled="busy" @click="emit('confirm')">{{ busy ? '处理中…' : '确认交换' }}</button>
    </footer>
  </section>
</template>

<style scoped>
.exchange-card {
  width: 100%; min-width: 0; padding: 10px 16px; border-radius: 9px;
  border: 1px solid #89734f; border-left: 3px solid var(--accent, #c5a96a); background: linear-gradient(135deg, #272a2e, #1a202c);
  box-shadow: 0 8px 24px #07091066; color: #eeeae1; overflow-wrap: anywhere;
  font-size: 13px; line-height: 1.5;
}
.exchange-card[inert] { visibility: hidden; }
h3 { margin: 0; font-size: 15px; }
.exchange-sides {
  margin: 9px 0; display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 160px), 1fr));
  gap: 8px; max-height: clamp(106px, 29dvh, 260px); overflow-y: auto; overscroll-behavior: contain;
}
.exchange-sides section { min-width: 0; background: #141a23; border-radius: 6px; padding: 7px 10px; color: #ebc48b; }
.exchange-sides .receive { color: #95d9c1; }
h4 { margin: 0 0 3px; font-size: 12px; }
article + article { margin-top: 6px; padding-top: 6px; border-top: 1px solid #364047; }
.item-heading, footer { display: flex; align-items: center; flex-wrap: wrap; gap: 4px 8px; }
.item-heading { justify-content: space-between; }
strong { color: #f3f3f4; font-size: 14px; }
small, p { font-size: 12px; font-weight: 400; }
small { color: #acbac7; }
p { color: #d6dde3; margin: 2px 0; }
footer { justify-content: flex-end; }
button {
  padding: 6px 12px; min-height: 32px; border: 1px solid #576171; border-radius: 6px;
  font: inherit; color: #d2d8e1; background: #272e39; cursor: pointer;
}
.confirm { color: #201e19; border-color: #e8c18a; background: #e8c18a; font-weight: 700; }
button:hover:enabled { filter: brightness(1.12); }
button:disabled { opacity: .6; cursor: default; }
:focus-visible { outline: 2px solid #e8c18a; outline-offset: 2px; }
</style>
