import type { AssetChange, AssetExchange, ConfirmedEvent, JsonValue } from '../api/types'

export type ExchangePhase = 'pending' | 'confirmed' | 'cancelled' | 'expired'

/** 只接收引擎确认的有限展示字段，缺失或非法时保留通用事件回执。
 * @param value 某一侧的通用事件列表值
 */
function readAssets(value: JsonValue | undefined): AssetChange[] | null {
  if (!Array.isArray(value)) return null
  const items: AssetChange[] = []
  for (const raw of value) {
    if (!raw || typeof raw !== 'object' || Array.isArray(raw)) return null
    if (!['itemId', 'name', 'category', 'effectSummary'].every(key => typeof raw[key] === 'string')) return null
    if (!['count', 'beforeCount', 'afterCount'].every(key => typeof raw[key] === 'number' && Number.isSafeInteger(raw[key]) && raw[key] >= 0)) return null
    items.push(raw as unknown as AssetChange)
  }
  return items
}

/** 读取本次交换回执，不读取历史来源事实或计算规则。
 * @param events 当前响应的引擎中立确认事件
 */
export function exchangeReceipt(events: ConfirmedEvent[] | undefined): { exchange: AssetExchange; phase: ExchangePhase } | null {
  for (const event of events ?? []) {
    const details = event.details
    const stage = details?.stage?.value
    const phases: Record<string, ExchangePhase> = { completed: 'confirmed', cancelled: 'cancelled', expired: 'expired' }
    if (typeof stage !== 'string' || !phases[stage] || details?.counterparty?.type !== 'text') continue
    const give = readAssets(details.give?.value)
    const receive = readAssets(details.receive?.value)
    if (give && receive) return { exchange: { counterparty: details.counterparty.value, give, receive }, phase: phases[stage] }
  }
  return null
}
