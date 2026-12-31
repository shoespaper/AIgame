<script setup lang="ts">
import { onMounted } from 'vue'
import { useRouter } from 'vue-router'
import AccountForm from '../components/AccountForm.vue'
import { playerUsername, signOut } from '../api/client'
import ImageModelForm from '../components/ImageModelForm.vue'
import TextModelForm from '../components/TextModelForm.vue'
const router = useRouter()
onMounted(() => {
  if (router.currentRoute.value.hash === '#image-model') document.getElementById('image-model')?.scrollIntoView()
})
</script>
<template><section class="settings-page page-content"><div class="section-heading"><div><p class="eyebrow">SETTINGS</p><h1>{{ playerUsername ? '账号与模型' : '模型配置' }}</h1><p class="lede">AI 是开始游戏的必要条件。配置外部模型后，GM 才能进行初始化提问和叙事。</p></div><button class="quiet-button" type="button" @click="router.push('/')">返回首页</button></div><div v-if="playerUsername" class="account-options">
  <span>{{ playerUsername }}</span>
  <button class="quiet-button" @click="signOut">退出登录</button>
  <details><summary>修改密码</summary><AccountForm initial="password" /></details>
</div><TextModelForm /><ImageModelForm /></section></template>
<style scoped>
.account-options { margin: 0 0 20px; border: 1px solid var(--line); padding: 18px; border-radius: 10px; overflow-wrap: anywhere; }
.account-options button { margin-left: 12px; }
summary { margin-top: 12px; cursor: pointer; color: var(--teal); }
</style>
