export type Lifecycle = 'INITIALIZED' | 'ACTIVE' | 'PAUSED' | 'COMPLETED'
export type InitializationValue =
  | { type: 'text'; value: string }
  | { type: 'integer'; value: number }
  | { type: 'decimal'; value: number }
  | { type: 'flag'; value: boolean }
  | { type: 'list'; value: JsonValue[] }
  | { type: 'object'; value: { [key: string]: JsonValue } }
export interface GameSelection { worldId: string; engineId: string | null; play: string[] }
export interface GameCatalog {
  worlds: { id: string; version: string; name: string; description: string; editable: boolean; defaultPlay: string[]; genres: string[] }[]
  genreChoices: { id: string; label: string }[]
  maxGenres: number
  maxWorldbookBytes: number
  engines: { id: string; version: string; displayName: string; description: string }[]
  playChoices: { id: string; label: string; hint: string }[]
  maxPlay: number
}
export interface WorldbookResponse { worldbookId: string }
export interface WorldbookPreview { name: string; descriptionHint: string; genres: string[]; version: string }
export type WorldbookFormat = 'md' | 'txt' | 'json'
/** 世界书详情与编辑请求共用的可编辑字段。 */
export interface WorldbookEdit {
  name: string
  descriptionHint: string
}
export interface ConfirmedEvent { domain: string; type: string; subject: string; target: string | null; amount: number; outcome: string; details?: Record<string, InitializationValue> }
/** 直接动作接口返回的引擎确认事件。 */
export interface EngineConfirmedEvent { source: string; type: string; description: string; amount: number; subject: string; target: string; details?: Record<string, InitializationValue> }
/** 展示与叙事模型参考用的对话消息，不代表权威游戏状态。 */
/** 游玩页展示的 GM 描写、文字建议和回执标记。 */
export interface NarrationDisplay { requestId?: string | null; narration: string; options: string[]; receiptOnly: boolean; needsInput?: boolean; confirmedEvents?: ConfirmedEvent[] }
/** 叙事回合：权威实例、叙事文本、候选行动与本次结算确认事件。 */
export interface NarrativeResponse extends NarrationDisplay { game: GameInstanceResponse; confirmedEvents: ConfirmedEvent[] }
/** 叙事回合请求；重连时复用原始标识、版本、输入和上下文。 */
export interface NarrationTurnRequest { id: string; gameId: string; expectedRevision: number; playerInput: string; choiceId?: string }

/** 服务端确认的当前回合历史。 */
export interface HistoryTurn { id: string; text: string; editable: boolean; display: NarrationDisplay; confirmedEvents: EngineConfirmedEvent[] }

/** 当前存档的开场和保留下来的回合。 */
/** 询问窗口的唯一预览标识在提交后继续作为回执标识。 */
export interface GmChange {
  id: string; revision: number; kind: 'OPTION' | 'TEXT' | 'RULE' | 'DISABLE' | 'REPAIR'
  turnId?: string; target?: string; before: string; after: string
}
export interface GmOverview { rules: GmChange[]; changes: GmChange[]; writable: boolean; questionLimit: number; historyLimit: number }
export interface GmReply { answer: string; evidence: string[]; proposal?: GmChange }
export interface GmQuestion {
  expectedRevision: number; turnId?: string; question: string; excerpt: string; replaceRuleId?: string
  conversation: { role: 'player' | 'gm'; text: string }[]
}

export interface PlayHistory { opening: NarrationDisplay | null; turns: HistoryTurn[] }

/** 回溯返回的权威存档及待回填的文本。 */
export interface RewindResponse { game: GameInstanceResponse; playerInput: string }
/** 叙事回合通过同一连接发送的进度和最终结果。 */
export type NarrationStreamEvent =
  | { type: 'started' }
  | { type: 'attempt_failed'; attempt: number; message: string }
  | { type: 'committed' | 'complete'; result: NarrativeResponse }
  | { type: 'failed'; code: string; message: string }
/** 由服务端当前权威状态生成的可执行按钮。 */
export interface EngineActionChoice {
  id: string
  label: string
  confirmation?: EngineConfirmation | null
  presentation?: { secondary: boolean; unavailableReason: string | null } | null
}
/** 由引擎提供的确认内容和对应取消选项。 */
export interface EngineConfirmation { title: string; details: { label: string; value: string }[]; cancelChoiceId: string; exchange?: AssetExchange | null }
/** 引擎已确定的一条交付及整笔交易前后数量，前端不重新计算。 */
export interface AssetChange { itemId: string; name: string; category: string; effectSummary: string; count: number; beforeCount: number; afterCount: number }
/** 引擎中立的资产交换展示，供确认卡和本次回执复用。 */
export interface AssetExchange { counterparty: string; give: AssetChange[]; receive: AssetChange[] }
/** 世界期限事件及其已确认的结果。 */
export interface TimedWorldEvent { id: string; kind: string; description: string; answer: string; consequence: string; registeredDay: number; deadlineDay: number; daysRemaining: number; status: 'ACTIVE' | 'RESOLVED' | 'EXPIRED'; materialId: string; outcome: string; resolvedDay: number }
/** 已发生的世界事件事实。 */
export interface WorldEvent { id: string; day: number; type: 'DEADLINE'; description: string; materialId: string }
/** 按分类应用的价格倍率。 */
export interface WorldPriceModifier { category: string; percent: number; source: string; expiresDay: number }
/** 引擎中立的权威世界状态。 */
export interface WorldState { worldId: string; contentVersion: string; revision: number; setting: string | null; settingDescription: string | null; location: string | null; currentRegion: string | null; mainQuest: string | null; day: number; time: string | null; period: 'morning' | 'afternoon' | 'evening' | null; flags: Record<string, boolean>; originScene: string; deadlineEvents: TimedWorldEvent[]; worldEvents: WorldEvent[]; activePriceModifiers: Record<string, WorldPriceModifier> }
export type JsonValue = string | number | boolean | null | JsonValue[] | { [key: string]: JsonValue }
export interface CharacterProfile { name: string; age: number; gender: string; background: string }
export interface GameInstanceResponse { gameId: string; worldId: string; contentVersion: string; rulesetId: string | null; rulesetVersion: string | null; lifecycle: Lifecycle; revision: number; world: WorldState; character: CharacterProfile; rulesetState: { [key: string]: JsonValue } | null; confirmedEvents: EngineConfirmedEvent[]; actionChoices: EngineActionChoice[]; history?: PlayHistory }
/** 后端错误响应的提示、稳定错误码和可选请求 ID。 */
export interface ApiErrorPayload { error?: string; code?: string; requestId?: string }
/** 文字模型的上游参数。 */
export interface TextModel {
  id: string
  maxTokens: number
  tokenField: 'max_tokens' | 'max_completion_tokens'
  jsonObject: boolean
}
/** 服务商目录，密钥只在编辑时传入。 */
export interface TextProvider {
  id: string
  name: string
  protocol: 'OPENAI_CHAT' | 'ANTHROPIC'
  baseUrl: string
  models: TextModel[]
  keyConfigured: boolean
  apiKey?: string
  clearKey: boolean
}
/** 按服务商和上游标识定位具体模型。 */
export interface ModelBinding { providerId: string; modelId: string }
export interface NarrativeSettings {
  enabled: boolean
  providers: TextProvider[]
  defaultBinding: ModelBinding | null
  judgeBinding: ModelBinding | null
  revision: string | null
  requiresSetup: boolean
}

/** 玩家可选的生图服务协议。 */
export type ImageProtocol = 'OPENAI' | 'VOLCENGINE_ARK'
/** 生图请求的高级参数，服务未支持的字段为空。 */
export interface ImageAdvancedSettings {
  outputFormat: string | null
  background: string | null
  responseFormat: string | null
  watermark: boolean | null
  promptOptimization: string | null
  aspectRatio: string | null
  referenceImages: string[]
  quality: string | null
  outputCompression: number | null
}
/** 当前模型的高级参数范围及推荐值。 */
export interface ImageParameterProfile {
  defaultSize: string
  sizes: string[]
  outputFormats: string[]
  backgrounds: string[]
  responseFormats: string[]
  promptOptimizations: string[]
  aspectRatios: string[]
  maxReferenceImages: number
  qualities: string[]
  defaults: ImageAdvancedSettings
}
/** 生图设置的公开字段。 */
export interface ImageSettings {
  protocol: ImageProtocol
  baseUrl: string
  model: string
  size: string
  keyConfigured: boolean
  advanced: ImageAdvancedSettings
}
/** 保存配置时可替换或清除现有密钥。 */
export type ImageSettingsChange = Omit<ImageSettings, 'keyConfigured'> & { apiKey: string; clearKey: boolean }
/** 已保存的场景背景。 */
export type ScenePeriod = 'BASE' | 'DAWN' | 'DAY' | 'DUSK' | 'NIGHT'
/** 天空使用原图的透明通道，或按原图的点选位置重建。 */
export type SkyMask = { mode: 'ALPHA' } | { mode: 'COLOR'; tolerance: number; seeds: number[] }
/** 素材记录，旧素材没有时段或遮罩时按通用图展示。 */
export interface SceneAsset {
  placeId: string
  id: string; sceneType: string; name: string; mediaType: string; width: number; height: number
  location?: string | null; region?: string | null; period?: ScenePeriod | null; skyMask?: SkyMask | null
}
/** 独立于游戏进度的已保存图片，所属世界书可能已移除。 */
export interface ImageLibrary {
  id: string
  worldName: string | null
  typeLabels: Record<string, string>
  assets: (SceneAsset & { createdAt: string })[]
}
/** 当前场景与同世界书的素材。 */
export interface SceneBackground {
  placeId: string
  libraryId: string
  backgroundLibraryId: string
  manualSelection: boolean
  skyVisible: boolean
  sceneContextId: string
  sceneType: string | null
  prompt: string
  background: SceneAsset | null
  assets: SceneAsset[]
  defaults: Record<string, string>
  typeLabels: Record<string, string>
  period: ScenePeriod
  imageModelConfigured: boolean
}
/** 生图任务状态。 */
export interface ImageJob {
  id: string
  requestSky: boolean
  transparentPixels: number
  width: number
  height: number
  sceneContextId: string
  sceneType: string | null
  location: string | null
  period: ScenePeriod | null
  prompt: string
  state: 'GENERATING' | 'READY' | 'FAILED' | 'SAVED'
  error: string | null
}
/** 提交生成请求前确认的绘图描述和标识。 */
export interface SceneGeneration { requestId: string; sceneContextId: string; prompt: string; period: ScenePeriod; requestSky: boolean }
/** 玩家发起的场景匹配选择。 */
/** 手选素材的来源库和库内图片标识。 */
export interface AssetRef { libraryId: string; assetId: string }
export interface SceneSelection { sceneContextId: string; sceneType?: string; manual?: AssetRef }
/** 背景名称、类型和默认项设置。 */
export interface SceneBinding { name: string; sceneType: string; makeDefault: boolean; period: ScenePeriod; skyMask: SkyMask | null }
/** 只读的存档上下文，开场没有回合标识和玩家输入。 */
export interface SaveContextEntry {
  turnId: string | null
  text: string | null
  narration: string
  receiptOnly: boolean
}
/** 存档列表摘要。无法加载时仅展示可辨认的世界、存档标识与时间。 */
export interface SaveMetadata {
  gameId: string
  worldId: string | null
  engineId: string | null
  day: number | null
  revision: number | null
  updatedAt: string
  loadable: boolean
}
/** 由服务端提供的通用角色字段或引擎配置字段。 */
export interface InitializationField {
  id: string
  label: string
  type: 'TEXT' | 'INTEGER' | 'DECIMAL' | 'BOOLEAN'
  required: boolean
  options: string[]
  optionLabels: Record<string, string>
  minimum: number | null
  maximum: number | null
  prompt: string
}
export interface InitializationSession { id: string; profileFields: InitializationField[]; engineFields: InitializationField[] }
export type InitializationFormValues = Record<string, string | number | boolean>
export interface CheckedInitialization {
  version: number | null
  setup: { character: CharacterProfile; engineConfig: Record<string, InitializationValue> } | null
  profileErrors: Record<string, string>
  engineErrors: Record<string, string>
}
/** 模板通过校验并且开场已存档后返回的结果。 */
export interface InitializationFinalizeResult { game: GameInstanceResponse; opening: NarrativeResponse }
/** 世界草案和开局生成时可显示在当前页的阶段进度。 */
export interface CreationProgress { phase: string; attempt: number | null; limit: number | null; failed: boolean; message: string }

/** 世界构建回合，包含后端已验收的 Markdown 草案及版本。 */
export interface WorldbuildTurn {
  reply: string
  draft: string
  version: number
  done: boolean
}
export interface WorldbuildSession { id: string; turn: WorldbuildTurn }
