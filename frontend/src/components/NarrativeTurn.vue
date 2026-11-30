<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import type { EngineActionChoice, NarrativeResponse } from '../api/types'

const props = defineProps<{ turn: NarrativeResponse | null; actionChoices: EngineActionChoice[]; acting: boolean }>()
const emit = defineEmits<{ choose: [label: string]; execute: [choice: EngineActionChoice] }>()

const maxOptions = 4
const showMore = ref(false)
/** 优先展示引擎提供的可直接提交行动，并保留原顺序。 */
const visibleActions = computed(() => props.actionChoices.filter(choice => !choice.presentation?.secondary).slice(0, maxOptions))
const moreActions = computed(() => props.actionChoices.filter(choice => choice.presentation?.secondary))
/** 按原顺序用 GM 建议填补行动列表的剩余名额。 */
const visibleSuggestions = computed(() => (props.turn?.options ?? []).slice(0, maxOptions - visibleActions.value.length))
watch(() => props.actionChoices, () => { showMore.value = false })
</script>

<template>
  <section class="narrative-turn" aria-live="polite">
    <article v-if="turn?.narration" class="narrative-section narration-copy">
      <strong v-if="turn.receiptOnly">系统</strong>
      <p>{{ turn.narration }}</p>
    </article>
    <section v-if="visibleActions.length || visibleSuggestions.length || moreActions.length" class="narrative-section">
      <h3>候选行动</h3>
      <div class="narrative-options">
        <button v-for="choice in visibleActions" :key="`action:${choice.id}`" class="action-button engine-action"
          type="button" :disabled="acting" @click="emit('execute', choice)">{{ choice.label }}</button>
        <button v-for="(option, index) in visibleSuggestions" :key="`suggestion:${index}:${option}`" class="action-button"
          type="button" :disabled="acting" @click="emit('choose', option)">{{ option }}</button>
      </div>
      <button v-if="moreActions.length" class="choice-more-toggle secondary-button" type="button"
        :aria-expanded="showMore" aria-controls="more-action-choices" :disabled="acting" @click="showMore = !showMore">
        {{ showMore ? '收起更多行动' : '更多行动' }}
      </button>
      <div v-if="moreActions.length" v-show="showMore" id="more-action-choices" class="narrative-options more-action-options">
        <div v-for="choice in moreActions" :key="choice.id">
          <button class="action-button engine-action" type="button" :disabled="acting || !!choice.presentation?.unavailableReason"
            :aria-describedby="choice.presentation?.unavailableReason ? 'action-reason-' + choice.id : undefined"
            @click="emit('execute', choice)">{{ choice.label }}</button>
          <p v-if="choice.presentation?.unavailableReason" :id="'action-reason-' + choice.id" class="choice-unavailable">
            {{ choice.presentation.unavailableReason }}
          </p>
        </div>
      </div>
    </section>
  </section>
</template>

<style scoped>
.choice-more-toggle { margin-top: 8px; min-height: 36px; }
.more-action-options { margin-top: 8px; }
.more-action-options .action-button { width: 100%; }
.choice-unavailable { margin: 4px 0 0; color: var(--muted); font-size: 12px; }
</style>
