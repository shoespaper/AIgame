<script setup lang="ts">
import { computed, ref } from 'vue'
import { ApiError, notifySessionChange, playerUsername, submitAccount } from '../api/client'
import type { AccountAction } from '../api/client'

const props = defineProps<{ initial: AccountAction }>()
const mode = ref(props.initial)
const username = ref(playerUsername.value)
const current = ref('')
const password = ref('')
const confirmation = ref('')
const accepted = ref(false)
const visible = ref(false)
const busy = ref(false)
const error = ref('')
const notice = ref('')
const titles = { login: '登录', register: '注册账号', password: '修改密码' }
const newPassword = computed(() => mode.value !== 'login')

/** 切换操作时释放密码和确认状态。
 * @param next 新表单类型
 * @param message 操作完成后的提示
 */
function switchTo(next: AccountAction, message = '') {
  mode.value = next
  current.value = password.value = confirmation.value = error.value = ''
  accepted.value = visible.value = false
  notice.value = message
}

/** 只提交当前表单对应的字段。 */
async function submit() {
  if (busy.value) return
  notice.value = error.value = ''
  if (newPassword.value && password.value !== confirmation.value) {
    error.value = '两次输入的密码不一致。'
    return
  }
  busy.value = true
  const action = mode.value
  try {
    await submitAccount(action, {
      ...(action !== 'password' ? { username: username.value } : {}),
      password: password.value,
      ...(newPassword.value ? { confirmation: confirmation.value } : {}),
      ...(action === 'password' ? { current: current.value } : {}),
      ...(action === 'register' ? { accepted: accepted.value } : {}),
    })
    if (action === 'login' || action === 'password') {
      notifySessionChange()
      if (action === 'login') window.location.reload()
      else window.location.replace('/')
      return
    }
    switchTo('login', '注册成功，请使用刚才的用户名和密码登录。')
  } catch (cause) {
    error.value = cause instanceof ApiError ? cause.message : '请求失败，请稍后重试。'
  } finally { busy.value = false }
}
</script>

<template>
  <form @submit.prevent="submit">
    <h2>{{ titles[mode] }}</h2>
    <p v-if="mode === 'password'">当前账号 {{ playerUsername }}。修改成功后，所有设备都需要重新登录。</p>
    <fieldset :disabled="busy">
      <label v-if="mode !== 'password'">用户名
        <input v-model="username" name="username" maxlength="64" pattern="[A-Za-z_]{1,64}" autocomplete="username"
          autocapitalize="none" :spellcheck="false" required aria-describedby="username-help" />
        <small id="username-help">仅限英文字母和下划线，最多 64 个字符，不区分大小写。</small>
      </label>
      <label v-if="mode === 'password'">原密码<input v-model="current" name="current" :type="visible ? 'text' : 'password'" autocomplete="current-password" required /></label>
      <label>{{ newPassword && mode !== 'register' ? '新密码' : '密码' }}
        <input v-model="password" name="password" :type="visible ? 'text' : 'password'" required maxlength="128"
          :minlength="newPassword ? 12 : 1" :placeholder="newPassword ? '12 至 128 个字符' : ''"
          :autocomplete="newPassword ? 'new-password' : 'current-password'" />
      </label>
      <label v-if="newPassword">确认密码<input v-model="confirmation" name="confirmation" :type="visible ? 'text' : 'password'" autocomplete="new-password" required /></label>
      <label class="check"><input type="checkbox" v-model="visible" />显示密码</label>
      <template v-if="mode === 'register'">
        <details><summary>本机开发版使用说明</summary>
          <p>请使用独立密码，当前不支持找回密码。游戏内容由服务端保存，开发数据可能清理。请勿填写真实模型密钥。接通模型后，请求内容会经本站发往你选择的服务商，费用由你承担。</p>
        </details>
        <label class="check"><input type="checkbox" required v-model="accepted" />我已阅读并同意使用说明</label>
      </template>
      <p v-if="notice" role="status">{{ notice }}</p>
      <p v-if="error" role="alert">{{ error }}</p>
      <button class="primary-button">{{ busy ? '正在提交…' : titles[mode] }}</button>
      <div v-if="mode !== 'password'" class="actions">
        <button v-if="mode !== 'login'" type="button" @click="switchTo('login')">返回登录</button>
        <button v-if="mode === 'login'" type="button" @click="switchTo('register')">注册账号</button>
      </div>
    </fieldset>
  </form>
</template>

<style scoped>
form { max-width: 420px; overflow-wrap:anywhere }
h2 { margin: 18px 0; font-size: 24px; }
fieldset { border: 0; padding: 0; margin: 0; min-width: 0; display: grid; gap: 15px; }
label, summary, p { font-size: 14px; line-height: 1.65; }
summary { cursor:pointer; color:var(--accent-strong) }
input:not([type=checkbox]) { display:block; margin-top:5px; width:100%; min-height:44px; padding:10px; border:1px solid var(--line); border-radius:7px; background:var(--canvas); color:var(--text); font-size:16px }
input:focus-visible { outline: 2px solid var(--teal) }
.check { display:flex; align-items:center; gap:6px; color:var(--muted) }
.check input { width:16px; height:16px; accent-color:var(--teal) }
.actions { display:flex; flex-wrap:wrap; justify-content:space-between; gap:10px }
.actions button { background:none; border:none; color:var(--teal); padding:6px 0; font-size:14px }
p { color:var(--muted) }
[role=status] { color:var(--teal); margin:0 }
[role=alert] { color:var(--danger); margin:0 }
</style>
