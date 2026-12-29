import catalog from '../../../src/main/resources/scene-types.json'

/** 与后端使用同一个场景目录。 */
export const sceneTypeGroups = catalog.map(({ id, label, types }) => ({
  id, label, types: Object.fromEntries(Object.entries(types).filter((entry): entry is [string, string] => typeof entry[1] === 'string')),
}))
const sceneTypeNames = new Map<string, string>(sceneTypeGroups.flatMap(group => Object.entries(group.types)))

/** 获取场景类型的中文显示名，保留自定义 ID 以区分不同类型。
 * @param id 服务端匹配素材时使用的场景类型 ID
 * @param labels 当前世界已登记的分类名，可省略
 * @param showId 下拉选项附上稳定 ID，以区分同名分类
 */
export function sceneTypeLabel(id: string, labels?: Record<string, string>, showId = false): string {
  const label = labels && Object.prototype.hasOwnProperty.call(labels, id) ? labels[id] : sceneTypeNames.get(id)
  if (!label) return `未分类（${id}）`
  return showId ? `${label} · ${id}` : label
}
