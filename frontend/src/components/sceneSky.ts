import type { ScenePeriod } from '../api/types'

export const skyWidth = 720
export const skyHeight = 405
export const maxSkySeeds = 128
export const periodLabels: Record<ScenePeriod, string> = {
  BASE: '通用底图', DAWN: '清晨', DAY: '白天', DUSK: '黄昏', NIGHT: '夜晚',
}

/** 加载同源的场景图片，供展示或读取像素。
 * @param src 素材或已完成任务的图片 URL
 */
export function loadSceneArt(src: string): Promise<HTMLImageElement> {
  return new Promise((resolve, reject) => {
    const image = new Image()
    image.onload = () => resolve(image)
    image.onerror = () => reject(new Error('无法读取场景原图。'))
    image.src = src
  })
}

/** 将图片绘制到点选协议使用的等比例坐标网格。
 * @param context 已准备好的 720 × 405 画布上下文
 * @param image 完整的场景原图
 */
export function drawSkySource(context: CanvasRenderingContext2D, image: HTMLImageElement) {
  context.clearRect(0, 0, skyWidth, skyHeight)
  context.drawImage(image, 0, 0, skyWidth, skyHeight)
}

/** 按种子颜色查找相连的像素，多个种子的结果合并。
 * @param image 取色网格对应的原图像素
 * @param seeds 以行优先排列的像素索引
 * @param tolerance 颜色距离的容差，取值为 0–100
 */
export function findConnectedColors(image: ImageData, seeds: readonly number[], tolerance: number): Uint8Array {
  const { width, height, data } = image
  const size = width * height
  const selection = new Uint8Array(size)
  const seen = new Uint8Array(size)
  const queue = new Uint32Array(size)
  const limit = 3 * (tolerance * 2.55) ** 2
  for (const seed of seeds) {
    if (seed < 0 || seed >= size) continue
    seen.fill(0)
    const sample = seed * 4
    const red = data[sample]
    const green = data[sample + 1]
    const blue = data[sample + 2]
    let tail = 0

    /** 将相邻且接近种子颜色的像素加入待处理队列。 @param pixel 像素索引 */
    function visit(pixel: number) {
      if (seen[pixel]) return
      seen[pixel] = 1
      const offset = pixel * 4
      const distance = (data[offset] - red) ** 2 + (data[offset + 1] - green) ** 2 + (data[offset + 2] - blue) ** 2
      if (!data[offset + 3] || distance > limit) return
      queue[tail++] = pixel
      selection[pixel] = 1
    }

    visit(seed)
    for (let head = 0; head < tail; head++) {
      const pixel = queue[head]
      const x = pixel % width
      if (x > 0) visit(pixel - 1)
      if (x < width - 1) visit(pixel + 1)
      if (pixel >= width) visit(pixel - width)
      if (pixel < size - width) visit(pixel + width)
    }
  }
  return selection
}

/** 把选区绘制为青色遮罩，返回选中像素数量。
 * @param context 遮罩画布的上下文
 * @param selection 行优先排列的像素选中标志
 */
export function paintSkySelection(context: CanvasRenderingContext2D, selection: Uint8Array): number {
  const overlay = context.createImageData(skyWidth, skyHeight)
  let count = 0
  for (let index = 0; index < selection.length; index++) {
    if (!selection[index]) continue
    const offset = 4 * index
    overlay.data[offset] = 63
    overlay.data[offset + 1] = 234
    overlay.data[offset + 2] = 212
    overlay.data[offset + 3] = 255
    count++
  }
  context.putImageData(overlay, 0, 0)
  return count
}

/** 生成透明前景用于合成，保留原图文件。
 * @param src 同源素材 URL
 * @param tolerance 点选容差
 * @param seeds 已确认的像素索引
 */
export async function createSkyForeground(src: string, tolerance: number, seeds: readonly number[]): Promise<Blob> {
  const image = await loadSceneArt(src)
  const sample = document.createElement('canvas')
  sample.width = skyWidth
  sample.height = skyHeight
  const pixels = sample.getContext('2d', { willReadFrequently: true })
  if (!pixels) throw new Error('浏览器无法处理天空遮罩。')
  drawSkySource(pixels, image)
  const selection = findConnectedColors(pixels.getImageData(0, 0, skyWidth, skyHeight), seeds, tolerance)
  paintSkySelection(pixels, selection)
  const output = document.createElement('canvas')
  output.width = image.naturalWidth
  output.height = image.naturalHeight
  const context = output.getContext('2d')
  if (!context) throw new Error('浏览器无法生成透明前景。')
  context.drawImage(image, 0, 0)
  context.globalCompositeOperation = 'destination-out'
  context.drawImage(sample, 0, 0, output.width, output.height)
  return new Promise((resolve, reject) => {
    output.toBlob(blob => blob ? resolve(blob) : reject(new Error('无法生成透明前景。')), 'image/png')
  })
}
