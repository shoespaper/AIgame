import { ref } from 'vue'
import type { WorldbookPreview, WorldbookFormat } from './types'
import type { GmChange, GmOverview, GmQuestion, GmReply } from './types'
import type { CreationProgress, NarrationStreamEvent, NarrationTurnRequest } from './types'
import type { ImageJob, ImageLibrary, ImageSettings, ImageSettingsChange, ImageParameterProfile, ImageProtocol, SceneAsset, SceneBackground, SceneBinding, SceneGeneration, SceneSelection } from './types'
import type { ApiErrorPayload, GameCatalog, GameInstanceResponse, GameSelection, NarrativeResponse, RewindResponse, WorldState, TextProvider, NarrativeSettings, SaveContextEntry, SaveMetadata, InitializationSession, CheckedInitialization, InitializationFormValues, InitializationFinalizeResult, WorldbookEdit, WorldbookResponse, WorldbuildSession, WorldbuildTurn } from './types'

const apiRoot = (import.meta.env.VITE_API_BASE_URL || '/api').replace(/\/$/, '')

/** 页面生命周期内绑定账号，旧标签页不能自动改用新登录的账号提交。 */
export const playerId = ref('')

export const playerUsername = ref('')

/** 查询当前会话，身份只取自后端。 */
export async function playerSession() {
  const response = await fetch(`${apiRoot}/session`, { cache: 'no-store' })
  if (!response.ok) throw new Error('无法确认登录状态。')
  return await response.json() as { shared: boolean; player: string; username: string }
}

let sessionChannel: BroadcastChannel | undefined

/** 同一标签页共用一个通道，避免当前页面收到自己发出的通知。 */
export function watchSessionChanges() {
  if ('BroadcastChannel' in window && !sessionChannel) {
    sessionChannel = new BroadcastChannel('aigame-session')
    sessionChannel.onmessage = () => window.location.replace('/')
  }
}

/** 通知同站点的其他标签页重新读取会话。 */
export function notifySessionChange() {
  sessionChannel?.postMessage('changed')
}

/** 退出当前登录并移除内存中的游戏状态。 */
export async function signOut() {
  try {
    await fetchApi('/session', { method: 'DELETE' })
    notifySessionChange()
    window.location.replace('/')
  } catch { window.alert('退出未确认，请刷新后检查登录状态。') }
}

export type AccountAction = 'login' | 'register' | 'password'

/** 提交账号操作，凭据仅进入本次请求正文。
 * @param action 账号操作
 * @param fields 当前表单需要的字段
 */
export async function submitAccount(action: AccountAction, fields: Record<string, string | boolean>) {
  await fetchApi(`/account/${action}`, {
    method: 'POST', body: JSON.stringify(fields),
    headers: { 'X-AIgame-Player': action === 'password' ? playerId.value : 'account' },
  })
}

/** 为本地记录增加账号前缀，单人模式沿用原键。
 * @param name 浏览器存储键名
 */
export function playerKey(name: string) { return playerId.value ? `${playerId.value}.${name}` : name }

/** 图片元素无法设置自定义请求头，使用公开账号标识校验当前会话。 */
function imageQuery() { return playerId.value ? `?player=${playerId.value}` : '' }

export const lastFailedRequestId = ref<string | null>(null)

const apiErrorMessages: Readonly<Record<string, string>> = Object.freeze({
  ENGINE_REQUIRED: '当前游戏未选择引擎，无法执行该动作。',
  MODEL_CONFIGURATION_REQUIRED: '请在设置中启用并配置叙事模型。',
  PERSISTENCE_FAILED: '读取或写入游戏数据失败。',
  SAVE_NOT_FOUND: '这份存档已不存在。',
  WORLD_CONTENT_UNAVAILABLE: '服务器无法读取世界内容。',
  INTERNAL_ERROR: '服务器处理请求时出现错误。',
})

/** 保存 API 错误的响应字段，统一记录普通请求和流式请求的失败 ID。 */
export class ApiError extends Error {
  /** @param message 界面显示的错误提示
   * @param status HTTP 状态码，未收到响应时为 0
   * @param code 后端返回的稳定错误码，可空
   * @param requestId 后端生成的请求 ID，可空
   */
  constructor(message: string, public readonly status: number,
              public readonly code?: string, public readonly requestId?: string) {
    super(message)
    this.name = 'ApiError'
    lastFailedRequestId.value = requestId ?? null
  }
}

/** 发送 HTTP 请求，并将网络错误和失败响应统一转换为 ApiError。
 * @param path 相对 API 基址的请求路径
 * @param init 可选的请求方法、请求头和请求体
 */
async function fetchApi(path: string, init: RequestInit = {}): Promise<Response> {
  const headers = new Headers(init.headers)
  if (playerId.value && !headers.has('X-AIgame-Player')) headers.set('X-AIgame-Player', playerId.value)
  if (init.body && !(init.body instanceof FormData) && !headers.has('Content-Type')) headers.set('Content-Type', 'application/json')
  let response: Response
  try {
    response = await fetch(`${apiRoot}${path}`, { ...init, headers })
  } catch {
    throw new ApiError('无法连接到游戏服务器，请确认 Spring Boot 服务正在运行。', 0)
  }
  if (response.ok) return response
  if (playerId.value && (response.status === 401 || (response.status === 403 && response.headers.get('X-AIgame-Session') === 'mismatch'))) {
    window.location.replace('/')
    throw new ApiError('登录状态已改变，请重新进入。', response.status)
  }

  const data = await response.json().catch(() => null) as ApiErrorPayload | null
  const requestId = data?.requestId || response.headers.get('X-Request-Id') || undefined
  if (!data?.error && !requestId && [500, 502, 503, 504].includes(response.status)) {
    throw new ApiError('无法连接到游戏服务器，请确认 Spring Boot 服务正在运行。', response.status)
  }
  const message = data?.code && Object.hasOwn(apiErrorMessages, data.code) ? apiErrorMessages[data.code] : data?.error
  throw new ApiError(message || `请求失败（${response.status}）`, response.status, data?.code, requestId)
}

/** 读取普通 API 的 JSON 或空响应。
 * @param path 相对 API 基址的请求路径
 * @param init 可选的请求方法、请求头和请求体
 */
async function request<T>(path: string, init: RequestInit = {}): Promise<T> {
  const response = await fetchApi(path, init)
  const text = await response.text()
  if (!text) return null as T
  try { return JSON.parse(text) as T } catch { return text as T }
}

/** 获取各世界书已保存的图片清单。 */
export function listImageLibraries(): Promise<ImageLibrary[]> {
  return request('/image-libraries')
}

/** 构造素材库原图地址。
 * @param libraryId 素材库标识
 * @param id 素材标识
 */
export function libraryImageUrl(libraryId: string, id: string): string {
  return `${apiRoot}/image-libraries/${encodeURIComponent(libraryId)}/assets/${encodeURIComponent(id)}/image${imageQuery()}`
}

/** 下载指定范围的摘要并返回实际条数和完整性提示。
 * @param filter 请求标识、游戏与回合标识，或空对象表示最近记录
 */
export async function downloadLogs(filter: Record<string, string>): Promise<string> {
  const query = new URLSearchParams(filter).toString()
  const previous = lastFailedRequestId.value
  const response = await fetchApi('/settings/logs/export' + (query ? '?' + query : '')).catch((cause: unknown) => {
    lastFailedRequestId.value = previous
    throw cause
  })
  const disposition = response.headers.get('Content-Disposition') || ''
  const fileName = disposition.match(/filename="?([a-zA-Z0-9.-]+\.log)"?(?:;|$)/i)?.[1]
  if (!response.headers.get('Content-Type')?.toLowerCase().startsWith('text/plain')) {
    const requestId = response.headers.get('X-Request-Id') || undefined
    throw new ApiError('服务器返回的日志格式无效。', response.status, undefined, requestId)
  }
  const count = Number(response.headers.get('X-Log-Count'))
  const partial = response.headers.get('X-Log-Partial') === 'true'
  const truncated = response.headers.get('X-Log-Truncated') === 'true'
  const url = URL.createObjectURL(await response.blob())
  const link = document.createElement('a')
  link.href = url
  link.download = fileName || 'aigame-logs.log'
  document.body.append(link)
  try {
    link.click()
  } finally {
    link.remove()
    window.setTimeout(() => URL.revokeObjectURL(url), 1000)
  }
  return [count ? `已导出 ${count} 条摘要。` : '已导出摘要。', partial ? '部分日志无法读取。' : '',
    truncated ? '已达上限，仅包含最近的匹配记录。' : ''].join('')
}

function gamePath(gameId: string): string { return `/games/${encodeURIComponent(gameId)}` }
/** 创建可在回合或生图任务重连时复用的随机标识。 */
export function createRequestId(): string {
  if (crypto.randomUUID) return crypto.randomUUID()
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  const hex = Array.from(bytes, byte => byte.toString(16).padStart(2, '0')).join('')
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`
}
/** 读取生图配置，密钥由服务器保管。 */
export function getImageSettings(): Promise<ImageSettings> { return request('/settings/image') }
/** 保存独立生图配置。 @param settings 玩家提交的生图字段 */
export function saveImageSettings(settings: ImageSettingsChange): Promise<ImageSettings> {
  return request('/settings/image', { method: 'PUT', body: JSON.stringify(settings) })
}
/** 读取所选生图模型的高级选项和推荐值。
 * @param protocol 生图协议标识
 * @param model 模型或推理接入点标识
 */
export function getImageParameterProfile(protocol: ImageProtocol, model: string): Promise<ImageParameterProfile> {
  const query = new URLSearchParams({ protocol, model })
  return request(`/settings/image/parameters?${query}`)
}
/** 构建游戏的场景背景接口路径。 @param gameId 游戏存档标识 */
function scenePath(gameId: string): string { return `${gamePath(gameId)}/scene-background` }
/** 读取当前场景和素材。 @param gameId 游戏存档标识 */
export function getSceneBackground(gameId: string): Promise<SceneBackground> { return request(scenePath(gameId)) }
/** 修正当前类型或手动应用已有素材。 @param gameId 游戏存档标识 @param selection 玩家选项 */
export function selectSceneBackground(gameId: string, selection: SceneSelection): Promise<SceneBackground> {
  return request(scenePath(gameId), { method: 'PUT', body: JSON.stringify(selection) })
}
/** 启动独立生图任务。 @param gameId 游戏存档标识 @param input 场景、请求标识及绘图描述 */
export function startSceneImage(gameId: string, input: SceneGeneration): Promise<ImageJob> {
  return request(`${scenePath(gameId)}/jobs`, { method: 'POST', body: JSON.stringify(input) })
}
/** 查询生图任务。 @param gameId 游戏存档标识 @param id 生图任务标识 */
export function getSceneImageJob(gameId: string, id: string): Promise<ImageJob> {
  return request(`${scenePath(gameId)}/jobs/${encodeURIComponent(id)}`)
}
/** 生成本地预览地址。 @param gameId 游戏存档标识 @param id 完成的生图任务标识 */
export function scenePreviewUrl(gameId: string, id: string): string {
  return `${apiRoot}${scenePath(gameId)}/jobs/${encodeURIComponent(id)}/preview${imageQuery()}`
}
/** 保存或改绑背景。 @param gameId 游戏存档标识 @param id 任务或素材标识 @param binding 玩家输入 @param generated 是否保存生成任务 */
export function saveSceneBinding(gameId: string, id: string, binding: SceneBinding, generated: boolean): Promise<SceneAsset> {
  const encoded = encodeURIComponent(id)
  const path = generated ? `/jobs/${encoded}/asset` : `/assets/${encoded}`
  return request(`${scenePath(gameId)}${path}`, { method: 'PUT', body: JSON.stringify(binding) })
}
export function health(): Promise<{ status: string }> { return request<{ status: string }>('/health') }
export function loadGameCatalog(): Promise<GameCatalog> { return request<GameCatalog>('/games/initialization/catalog') }

/** 预览选中的文件。@param file 原始文件 */
export function previewWorldbook(file: File): Promise<WorldbookPreview> {
  const body = new FormData()
  body.append('file', file)
  return request('/games/initialization/worldbooks/import/preview', { method: 'POST', body })
}

/** 保存玩家确认的世界书。
 * @param file 原始文件
 * @param name 确认的世界名称
 * @param genres 依主次排列的题材标识
 */
export function importWorldbook(file: File, name: string, genres: string[]): Promise<WorldbookResponse> {
  const body = new FormData()
  body.append('file', file)
  body.append('options', new Blob([JSON.stringify({ name, genres })], { type: 'application/json' }))
  return request('/games/initialization/worldbooks/import', { method: 'POST', body })
}

/** 下载已保存的世界书。
 * @param id 世界书稳定标识
 * @param format 导出扩展名
 */
export async function exportWorldbook(id: string, format: WorldbookFormat): Promise<Blob> {
  return (await fetchApi(`/games/initialization/worldbooks/${encodeURIComponent(id)}/export?format=${format}`)).blob()
}
/** 读取单个世界书的完整叙事内容供编辑。
 * @param id 世界书标识
 */
export function getWorldbook(id: string): Promise<WorldbookEdit> {
  return request<WorldbookEdit>(`/games/initialization/worldbooks/${encodeURIComponent(id)}`)
}
/** 覆盖保存一个自定义世界书。
 * @param id 世界书标识
 * @param draft 更新后的世界书叙事内容
 */
export function updateWorldbook(id: string, draft: WorldbookEdit): Promise<WorldbookResponse> {
  return request<WorldbookResponse>(`/games/initialization/worldbooks/${encodeURIComponent(id)}`, { method: 'PUT', body: JSON.stringify(draft) })
}
/** 删除一个自定义世界书。
 * @param id 世界书标识
 */
export function deleteWorldbook(id: string): Promise<void> {
  return request<void>(`/games/initialization/worldbooks/${encodeURIComponent(id)}`, { method: 'DELETE' })
}
export function loadGame(gameId: string): Promise<GameInstanceResponse> { return request<GameInstanceResponse>(gamePath(gameId)) }

/** 为指定存档提供与正式回合隔离的问答请求。@param gameId 存档标识 */
export function gmApi(gameId: string) {
  const base = gamePath(gameId) + '/gm'
  return {
    /** 查询已提交的修订及约定。 */
    overview: () => request<GmOverview>(base + '/corrections'),
    /** 提交独立问题。@param question 问题和有限上下文 */
    ask: (question: GmQuestion) => request<GmReply>(base + '/questions', { method: 'POST', body: JSON.stringify(question) }),
    /** 生成停用卡。@param id 约定标识 @param revision 当前存档版本 */
    disable: (id: string, revision: number) => request<GmChange>(base + '/rules/' + encodeURIComponent(id) + '/disable?expectedRevision=' + revision, { method: 'POST' }),
    /** 撤销预览。@param id 预览标识 */
    cancel: (id: string) => request<void>(base + '/proposals/' + encodeURIComponent(id), { method: 'DELETE' }),
    /** 只提交服务端预览标识和原修订号。@param change 待确认预览 */
    confirm: (change: GmChange) => request<GmChange>(base + '/proposals/' + encodeURIComponent(change.id) + '/confirm?expectedRevision=' + (change.revision - 1), { method: 'POST' }),
  }
}
/** 恢复目标回合前的游戏状态。
 * @param gameId 游戏存档标识
 * @param turnId 可回溯的自由文本回合标识
 * @param expectedRevision 玩家确认时的修订号
 */
export function rewindGame(gameId: string, turnId: string, expectedRevision: number): Promise<RewindResponse> {
  return request(`${gamePath(gameId)}/rewind`, { method: 'POST', body: JSON.stringify({ turnId, expectedRevision }) })
}
export function saveGame(gameId: string, expectedRevision: number): Promise<void> {
  return request<void>(`${gamePath(gameId)}/save`, { method: 'POST', body: JSON.stringify({ expectedRevision }) })
}
/** 永久删除指定游戏的服务端存档。
 * @param gameId 游戏存档标识
 */
export async function deleteGame(gameId: string): Promise<void> {
  await fetchApi(gamePath(gameId), { method: 'DELETE' })
}
/** 按存档标识读取最近上下文。
 * @param gameId 选定的存档标识
 * @param signal 关闭详情时取消请求的信号
 */
export function loadSaveContext(gameId: string, signal: AbortSignal): Promise<SaveContextEntry[]> {
  return request(`${gamePath(gameId)}/context`, { signal })
}
export function loadWorldProjection(gameId: string): Promise<WorldState> { return request<WorldState>(`${gamePath(gameId)}/save`) }
/** 创建服务商标识。 */
export function newProviderId(): Promise<string> {
  return request('/settings/narrative/id', { method: 'POST' })
}
/** 获取当前表单的候选模型。@param provider 服务商配置 */
export function discoverModels(provider: TextProvider): Promise<string[]> {
  return request('/settings/narrative/models', { method: 'POST', body: JSON.stringify(provider) })
}
/** 检测单个模型。@param provider 服务商配置 @param modelId 上游模型标识 */
export function checkModel(provider: TextProvider, modelId: string): Promise<void> {
  return request('/settings/narrative/check', { method: 'POST', body: JSON.stringify({ provider, modelId }) })
}
/** 读取脱敏配置。 */
export function getNarrativeSettings(): Promise<NarrativeSettings> { return request<NarrativeSettings>('/settings/narrative') }
/** 保存完整目录。@param settings 当前页的目录与用途 */
export function saveNarrativeSettings(settings: NarrativeSettings): Promise<NarrativeSettings> { return request<NarrativeSettings>('/settings/narrative', { method: 'PUT', body: JSON.stringify(settings) }) }
export function listGames(): Promise<SaveMetadata[]> { return request<SaveMetadata[]>('/games') }
/** 加载所选世界和规则对应的角色表单。
 * @param selection 本局的世界和可选引擎
 */
export function createInitializationSession(selection: GameSelection): Promise<InitializationSession> {
  return request('/initialization/sessions', { method: 'POST', body: JSON.stringify(selection) })
}
/** 由服务端校验整份角色表单。
 * @param id 表单会话标识
 * @param profile 通用角色字段
 * @param engineConfig 引擎配置字段，纯叙事时为空
 */
export function validateInitialization(id: string, profile: InitializationFormValues, engineConfig: InitializationFormValues): Promise<CheckedInitialization> {
  return request(`/initialization/sessions/${encodeURIComponent(id)}/validate`, { method: 'POST', body: JSON.stringify({ profile, engineConfig }) })
}
/** 确认已通过校验的角色资料并生成开场。
 * @param id 表单会话标识
 * @param version 玩家核对过的校验版本
 * @param onProgress 接收模板尝试和开场阶段
 */
export function finalizeInitialization(id: string, version: number, onProgress: (progress: CreationProgress) => void): Promise<InitializationFinalizeResult> {
  return streamCreation(`/initialization/sessions/${encodeURIComponent(id)}/finalize/stream`, { version }, onProgress)
}
/** 发送或恢复流式叙事回合，按完整 SSE 事件读取 UTF-8 响应。
 * @param turn 本轮不变的请求数据
 * @param onProgress 消费一次失败提示或已结算回执
 */
export async function streamNarration(turn: NarrationTurnRequest, onProgress: (event: NarrationStreamEvent) => void): Promise<NarrativeResponse> {
  const response = await fetchApi(`${gamePath(turn.gameId)}/narration/turns/${encodeURIComponent(turn.id)}`, {
    method: 'POST',
    headers: { Accept: 'text/event-stream' },
    body: JSON.stringify({ expectedRevision: turn.expectedRevision, playerInput: turn.playerInput, choiceId: turn.choiceId, locale: 'zh-CN' }),
  })
  const result = await readStream<NarrativeResponse, NarrationStreamEvent>(response, onProgress, '回合连接已中断，正在等待确认结果。')
  if (result.receiptOnly) lastFailedRequestId.value = result.requestId ?? response.headers.get('X-Request-Id')
  return result
}

/** 发起创建流程并消费独立于最终业务响应的进度。
 * @param path 创建流程的 SSE 路径
 * @param payload 已校验的用户输入或确认版本
 * @param onProgress 处理生成进度和失败提示的回调
 */
async function streamCreation<T>(path: string, payload: object, onProgress: (progress: CreationProgress) => void): Promise<T> {
  const response = await fetchApi(path, {
    method: 'POST', headers: { Accept: 'text/event-stream' }, body: JSON.stringify(payload),
  })
  return readStream<T, { type: 'progress'; progress: CreationProgress }>(response, event => onProgress(event.progress),
    '生成连接已中断，请重试。')
}

/** 读取 SSE 的完整事件并返回成功结果。
 * @param response 已打开的 SSE 响应
 * @param onProgress 处理非终止事件的回调
 * @param disconnectMessage 响应未完成时的界面提示
 */
async function readStream<T, P extends { type: string }>(response: Response, onProgress: (event: P) => void,
  disconnectMessage: string): Promise<T> {
  const requestId = response.headers.get('X-Request-Id') ?? undefined
  const disconnected = () => new ApiError(disconnectMessage, 0, 'RESULT_UNCONFIRMED', requestId)
  if (!response.body || !response.headers.get('Content-Type')?.startsWith('text/event-stream')) throw disconnected()

  const reader = response.body.pipeThrough(new TextDecoderStream()).getReader()
  let buffer = ''
  try {
    for (;;) {
      const { value, done } = await reader.read()
      if (done) throw disconnected()
      buffer += value
      let separator = /\r?\n\r?\n/.exec(buffer)
      while (separator) {
        const data = buffer.slice(0, separator.index).split(/\r?\n/)
          .filter(line => line.startsWith('data:')).map(line => line.slice(5).replace(/^ /, '')).join('\n')
        buffer = buffer.slice(separator.index + separator[0].length)
        if (data) {
          const event = JSON.parse(data) as { type: string; result?: T; code?: string; message?: string }
          if (event.type === 'complete' && event.result !== undefined) return event.result
          if (event.type === 'failed') {
            throw new ApiError(event.message || '操作未完成。', 200, event.code, requestId)
          }
          onProgress(event as P)
        }
        separator = /\r?\n\r?\n/.exec(buffer)
      }
    }
  } catch (cause) {
    if (cause instanceof ApiError) throw cause
    throw disconnected()
  } finally {
    void reader.cancel().catch(() => {})
  }
}

/** 创建世界构建 AI 会话。 */
export function createWorldbuildSession(): Promise<WorldbuildSession> {
  return request('/initialization/worldbuild/sessions', { method: 'POST' })
}
/** 提交世界描述或修改意见。
 * @param id 世界构建会话标识
 * @param answer 玩家自然语言回答
 * @param onProgress 接收草案生成和 Judge 验收进度
 */
export function answerWorldbuild(id: string, answer: string, onProgress: (progress: CreationProgress) => void): Promise<{ done: boolean; turn: WorldbuildTurn }> {
  return streamCreation(`/initialization/worldbuild/sessions/${encodeURIComponent(id)}/answer/stream`, { answer }, onProgress)
}

/** 保存指定的已验收草案版本。
 * @param id 世界构建会话标识
 * @param version 玩家当前看到的草案版本
 */
export function saveWorldbuild(id: string, version: number): Promise<WorldbookResponse> {
  return request(`/initialization/worldbuild/sessions/${encodeURIComponent(id)}/save`, { method: 'POST', body: JSON.stringify({ version }) })
}
