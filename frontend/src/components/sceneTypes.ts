/** 场景协议常用类型的中文显示名，键用于背景匹配与素材绑定。 */
const sceneTypeNames = new Map([
  ['town', '小镇'],
  ['tavern_interior', '酒馆室内'],
  ['forest_path', '林间小径'],
  ['cave', '洞穴'],
  ['ruins', '遗迹'],
  ['guild_hall', '公会大厅'],
])

export const commonSceneTypes = [...sceneTypeNames.keys()]

/** 获取场景类型的中文显示名，保留自定义 ID 以区分不同类型。
 * @param id 服务端匹配素材时使用的场景类型 ID
 * @param labels 当前世界已登记的分类名，可省略
 */
export function sceneTypeLabel(id: string, labels?: Record<string, string>): string {
  if (labels && Object.prototype.hasOwnProperty.call(labels, id)) return labels[id]
  return sceneTypeNames.get(id) ?? `自定义场景（${id}）`
}
