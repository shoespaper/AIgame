/** 按画面环境组织常用分类，分组名只用于导航，类型 ID 用于素材匹配。 */
export const sceneTypeGroups: { id: string; label: string; types: Record<string, string> }[] = [
  { id: 'settlement', label: '聚落与街景', types: {
    town: '城镇', village: '村庄', street: '街道', square: '广场', market: '集市', yard: '庭院', port: '港口',
  } },
  { id: 'interior', label: '建筑内部', types: {
    hall: '大厅', room: '房间', corridor: '走廊', shop: '店铺', workshop: '工坊',
  } },
  { id: 'landscape', label: '野外与地貌', types: {
    road: '道路', forest: '森林', grassland: '草原', mountain: '山地', desert: '沙漠', snowfield: '雪原', swamp: '沼泽',
  } },
  { id: 'water', label: '水域与岸边', types: {
    river: '河流', lakeside: '湖畔', coast: '海岸', sea: '海面',
  } },
  { id: 'exploration', label: '探索地点', types: {
    camp: '营地', ruins: '遗迹', cave: '洞穴', mine: '矿井', tunnel: '隧道',
  } },
]

const sceneTypeNames = new Map<string, string>(sceneTypeGroups.flatMap(group => Object.entries(group.types)))

/** 获取场景类型的中文显示名，保留自定义 ID 以区分不同类型。
 * @param id 服务端匹配素材时使用的场景类型 ID
 * @param labels 当前世界已登记的分类名，可省略
 * @param showId 下拉选项附上稳定 ID，以区分同名分类
 */
export function sceneTypeLabel(id: string, labels?: Record<string, string>, showId = false): string {
  const label = labels && Object.prototype.hasOwnProperty.call(labels, id) ? labels[id] : sceneTypeNames.get(id)
  if (!label) return `自定义场景（${id}）`
  return showId ? `${label} · ${id}` : label
}
