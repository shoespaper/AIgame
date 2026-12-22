import { createRouter, createWebHistory } from 'vue-router'
import HomeView from './views/HomeView.vue'
import SettingsView from './views/SettingsView.vue'
import GameView from './views/GameView.vue'
import WorldbooksView from './views/WorldbooksView.vue'
import ImageLibraryView from './views/ImageLibraryView.vue'

export default createRouter({
  history: createWebHistory(),
  routes: [
    { path: '/', name: 'home', component: HomeView },
    { path: '/settings', name: 'settings', component: SettingsView },
    { path: '/worldbooks', name: 'worldbooks', component: WorldbooksView },
    { path: '/images', name: 'images', component: ImageLibraryView },
    { path: '/game', name: 'game', component: GameView },
    { path: '/game/:gameId', name: 'saved-game', component: GameView },
  ],
})
