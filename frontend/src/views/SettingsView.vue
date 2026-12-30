<script setup lang="ts">
import { onMounted } from 'vue'
import { useRouter } from 'vue-router'
import ImageModelForm from '../components/ImageModelForm.vue'
import TextModelForm from '../components/TextModelForm.vue'
const router = useRouter()
onMounted(() => {
  if (router.currentRoute.value.hash === '#image-model') document.getElementById('image-model')?.scrollIntoView()
})
</script>
<template><section class="settings-page page-content"><div class="section-heading"><div><p class="eyebrow">SETTINGS</p><h1>模型配置</h1><p class="lede">AI 是开始游戏的必要条件。配置外部模型后，GM 才能进行初始化提问和叙事。</p></div><button class="quiet-button" type="button" @click="router.push('/')">返回首页</button></div><TextModelForm /><ImageModelForm /></section></template>
