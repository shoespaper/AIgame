import { createApp } from 'vue'
import { createPinia } from 'pinia'
import SessionGate from './SessionGate.vue'
import router from './router'
import './styles.css'

createApp(SessionGate).use(createPinia()).use(router).mount('#app')
