import type { ConfirmedEvent } from '../api/types'
import type { BattlePlayback } from './statusPresentation'
let gradientId = 0

/** 在角色局部坐标中绘制一层临时矢量动画。
 * @param body 角色剪影容器
 * @param kind 样式类名 @param paths 图形内容，使用 100 单位画布
 * @param frames 动画关键帧 @param ms 持续毫秒 @param lag 延迟毫秒
 * @param style 图层位置和颜色
 */
function layer(
  body: HTMLElement,
  kind: string,
  paths: string,
  frames: Keyframe[],
  ms: number,
  lag = 0,
  style: Partial<CSSStyleDeclaration> = {},
) {
  const node = document.createElement('span')
  node.className = 'art ' + kind
  node.setAttribute('aria-hidden', 'true')
  node.innerHTML =
    '<svg viewBox="0 0 100 100" preserveAspectRatio="none">' +
    paths.replaceAll(/battle-(ice|rise)/g, 'battle-gradient-' + ++gradientId) +
    '</svg>'
  Object.assign(node.style, style)
  body.append(node)
  node.animate(frames, { duration: ms, delay: lag, fill: 'both' }).onfinish = () => node.remove()
}
/** 展开冰蓝盾面，随时间淡出。@param body 防御者剪影容器 */
function guard(body: HTMLElement) {
  const facets = Array.from(
    { length: 12 },
    (_, n) =>
      '<path transform="rotate(' + n * 30 + ' 50 50)" d="M47 9 50 2 53 9 50 7Z" fill="#ffe7a2" stroke="none"/>',
  ).join('')
  layer(
    body,
    'guard',
    `
  <defs><radialGradient id="battle-ice"><stop stop-color="#e4ffff" stop-opacity=".85"/><stop offset=".4" stop-color="#2a93ff" stop-opacity=".3"/><stop offset=".89" stop-color="#1765b7" stop-opacity=".7"/><stop offset="1" stop-color="#c1fcff"/></radialGradient></defs>
  <circle cx="50" cy="50" r="45" fill="url(#battle-ice)" stroke-width=".6"/>
  <circle cx="50" cy="50" r="40" stroke-dasharray="8 2 1 2" stroke-width=".7"/>${facets}
  <path d="M50 12Q62 22 80 23L77 52Q74 72 50 86Q26 72 23 52L20 23Q38 22 50 12Z" fill="#103b72aa" stroke="#fff2bb" stroke-width="2"/>
  <path d="M50 18 74 27 72 51Q70 66 50 79L28 51 26 27Z" fill="#78dbff55"/>
  <path d="M50 19V78L29 51 27 28Z" fill="#a3ecff55" stroke="none"/>
  <path d="M50 24 55 42 73 46 55 51 50 70 45 51 27 46 45 42Z" fill="#fff1b7" stroke="white"/>
  <path d="M50 37 56 46 50 55 44 46Z" fill="#198ed6"/>`,
    [
      { transform: 'scale(.1) rotateY(80deg)', opacity: 0 },
      { transform: 'scale(1.1) rotateY(30deg)', opacity: 1, offset: 0.21 },
      { transform: 'scale(.95) rotateY(35deg)', offset: 0.32 },
      { transform: 'scale(.95) rotateY(35deg)', offset: 0.64 },
      { transform: 'scale(.95) rotateY(35deg)', opacity: 1, offset: 0.82 },
      { transform: 'scale(1.15)', opacity: 0 },
    ],
    1360,
  )
}
/** 在盾面触点放出冲击环和向外飞溅的晶片。@param body 受击者剪影容器 */
function block(body: HTMLElement) {
  const shield = body.querySelector('.guard')
  shield?.animate([{ scale: '1' }, { scale: '.84' }, { scale: '1.06' }, { scale: '1' }], 290)
  layer(
    body,
    'guard',
    '<circle cx="50" cy="50" r="44" stroke="white" stroke-width="3" fill="#aefbff66"/>',
    [{ transform: 'scale(.2)' }, { transform: 'scale(1.5)', opacity: 0 }],
    390,
  )
  for (let i = 0; i < 16; i++) {
    const angle = i * 22.5,
      dir = 'rotate(' + angle + 'deg)'
    layer(
      body,
      'mote',
      '<path d="M50 0 85 65 50 100 20 55Z" fill="currentColor"/>',
      [{ transform: dir }, { transform: dir + ' translateY(-570%) scale(.2)', opacity: 0 }],
      320 + i * 12,
      0,
      { left: body.closest('.hero') ? '1%' : '90%', top: '44%', color: i % 3 ? '#b8fbff' : '#ffdd90' },
    )
  }
}
/** 生命使用叶片与花瓣，行动点使用金色星芒。@param body 恢复者剪影容器 @param healing 是否恢复生命 */
function recover(body: HTMLElement, healing: boolean) {
  const color = healing ? '#7dffb6' : '#ffda7e'
  const petals = Array.from(
    { length: 8 },
    (_, i) =>
      '<path transform="rotate(' +
      i * 45 +
      ' 50 50)" d="M50 50Q27 31 50 10Q73 31 50 50Z" fill="currentColor" fill-opacity=".13"/>',
  ).join('')
  layer(
    body,
    'seal',
    '<g transform-origin="50 50"><animateTransform attributeName="transform" type="rotate" from="0" to="100" dur="1.3s"/><circle cx="50" cy="50" r="48" stroke-width="2"/><circle cx="50" cy="50" r="43" stroke-dasharray="2 4"/>' +
      petals +
      '</g>',
    [
      { transform: 'scale(.2)', opacity: 0 },
      { transform: 'scale(1.25)', opacity: 1, offset: 0.3 },
      { opacity: 1, offset: 0.7 },
      { transform: 'scale(1.45)', opacity: 0 },
    ],
    1220,
    0,
    { color },
  )
  layer(
    body,
    '',
    `<defs><linearGradient id="battle-rise" x2="0" y2="1"><stop stop-color="${color}" stop-opacity="0"/><stop offset="1" stop-color="${color}" stop-opacity=".65"/></linearGradient></defs><path d="M5 0H95L84 92Q50 104 16 92Z" fill="url(#battle-rise)" stroke="none"/>`,
    [{ transform: 'scaleY(.05)', opacity: 0 }, { transform: 'scaleY(1)', opacity: 1, offset: 0.45 }, { opacity: 0 }],
    1050,
    0,
    { transformOrigin: 'bottom' },
  )
  for (let i = 0; i < 22; i++) {
    const leaf = healing && i % 2
    const shape = leaf
      ? '<path fill="currentColor" d="M8 88Q-8 18 95 5Q90 94 8 88Z"/><path stroke="white" stroke-width="5" d="M8 88Q38 48 70 32"/>'
      : '<path fill="currentColor" d="M50 0Q55 45 100 50Q55 55 50 100Q45 55 0 50Q45 45 50 0Z"/>'
    const x = Math.sin(i * 4) * 190
    layer(
      body,
      'mote',
      shape,
      [
        { transform: 'scale(0)', opacity: 0 },
        { transform: 'translate(' + x + '%,-310%) rotate(40deg)', opacity: 1, offset: 0.35 },
        { transform: 'translate(' + -x + '%,-' + (690 + (i % 5) * 95) + '%) rotate(140deg) scale(.35)', opacity: 0 },
      ],
      760 + (i % 4) * 80,
      i * 17,
      { left: 7 + ((i * 37) % 80) + '%', top: '87%', color: i % 3 ? color : '#fffbe0' },
    )
  }
}
/** 先压低重心再向右撤离，风痕和扬尘留在起步位置。@param body 撤退者剪影容器 */
function retreat(body: HTMLElement) {
  const sprite = body.querySelector<HTMLElement>('.figure')!
  for (let i = 0; i < 3; i++) {
    const ghost = sprite.cloneNode() as HTMLElement
    ghost.setAttribute('aria-hidden', 'true')
    Object.assign(ghost.style, {
      position: 'absolute',
      inset: 0,
      animation: 'none',
      filter: 'sepia(1) brightness(2.5)',
    })
    ghost.classList.add('art')
    body.append(ghost)
    ghost.animate(
      [
        { transform: 'translateX(0) scaleX(-1)', opacity: 0 },
        { opacity: 0.46, offset: 0.15 },
        { transform: 'translateX(' + (28 + 26 * i) + '%) scaleX(-1)', opacity: 0 },
      ],
      { delay: 240 + i * 85, duration: 520, fill: 'both' },
    ).onfinish = () => ghost.remove()
  }
  sprite.animate(
    [
      { transform: 'scaleX(-1)', opacity: 1 },
      { transform: 'translateX(-6%) scale(-1,.88)', offset: 0.28 },
      { transform: 'translate(75%,-8%) scaleX(-1)', opacity: 1, offset: 0.62 },
      { transform: 'translateX(165%) scaleX(-1)', opacity: 0 },
    ],
    { duration: 840, fill: 'forwards' },
  )

  layer(
    body,
    'wind',
    '<path d="M-24 72Q4 38 111 46Q14 49-24 72M-38 81Q19 62 98 71Q23 67-38 81M-16 41Q21 20 77 27Q24 26-16 41" fill="currentColor" stroke="none"/>',
    [
      { transform: 'scaleX(.1)', opacity: 0 },
      { transform: 'scaleX(1.2)', opacity: 1, offset: 0.4 },
      { transform: 'translateX(60%) scaleX(1.6)', opacity: 0 },
    ],
    630,
    220,
  )
  for (let i = 0; i < 12; i++) {
    layer(
      body,
      'mote',
      '<circle cx="50" cy="50" r="48" fill="#ffe3af" stroke="none"/>',
      [
        { opacity: 0.6, transform: 'scale(.3)' },
        { opacity: 0, transform: 'translate(-' + (100 + i * 30) + '%,-' + (i % 5) * 70 + '%) scale(2.6)' },
      ],
      580,
      230 + i * 23,
      { left: 20 + i * 5 + '%', top: '89%', filter: 'blur(3px)' },
    )
  }
  body.animate([{ opacity: 1 }, { opacity: 1, offset: 0.68 }, { opacity: 0 }], { duration: 1080, fill: 'forwards' })
}

/** 在角色旁显示确认数值或动作提示，所有文字均作为纯文本插入。
 * @param body 角色剪影容器
 * @param text 结算提示
 * @param color 飘字颜色
 */
function floatText(body: HTMLElement, text: string, color: string) {
  const tag = document.createElement('span')
  tag.className = 'art result-number'
  tag.textContent = text
  tag.style.color = color
  body.append(tag)
  tag.animate(
    [
      { transform: 'scale(.45)', opacity: 0 },
      { transform: 'translateY(-22%) scale(1.12)', opacity: 1, offset: 0.25 },
      { transform: 'translateY(-48%)', opacity: 0 },
    ],
    790,
  ).onfinish = () => tag.remove()
}

/** 将冲刺终点对齐目标朝向一侧，使用实际布局距离适配窄屏。
 * @param from 行动者剪影容器
 * @param to 目标剪影容器
 */
function strike(from: HTMLElement, to: HTMLElement) {
  const a = from.getBoundingClientRect()
  const b = to.getBoundingClientRect()
  const dx = b.left + b.width / 2 - a.left - a.width / 2
  const x = Math.sign(dx) * Math.max(0, Math.abs(dx) - (a.width + b.width) * 0.3)
  const y = (b.top + b.height / 2 - a.top - a.height / 2) * 0.85
  const contact = x + 'px ' + y + 'px'
  from.animate(
    [
      { translate: '0' },
      { translate: -x * 0.08 + 'px 0', offset: 0.22 },
      { translate: contact, offset: 0.44 },
      { translate: contact, offset: 0.59 },
      { translate: '0' },
    ],
    540,
  )
}

/** 仅对实际伤害表现斩击、火花和震动。
 * @param body 受击剪影容器
 * @param skill 是否显示双重剑光
 */
function impact(body: HTMLElement, skill: boolean) {
  const color = skill ? '#8df5ff' : '#ffdc88'
  body.animate(
    [
      { filter: 'brightness(3)', translate: '-6px' },
      { translate: '7px' },
      { translate: '-3px' },
      { translate: '0', filter: 'brightness(1)' },
    ],
    240,
  )
  for (const angle of skill ? [-38, 38] : [-38]) {
    const tilt = 'rotate(' + angle + 'deg)'
    layer(
      body,
      'slash',
      '<path d="M-20 50 55 48 120 50 55 52Z" fill="white" stroke="none"/>',
      [
        { transform: tilt + ' scaleX(0)' },
        { transform: tilt, offset: 0.3 },
        { transform: tilt + ' scaleX(1.3)', opacity: 0 },
      ],
      320,
      0,
      { color },
    )
  }
  for (let n = 0; n < 12; n++) {
    const rot = 'rotate(' + n * 137 + 'deg)'
    layer(
      body,
      'mote',
      '<path d="M50 0 62 60 50 100 38 60Z" fill="currentColor"/>',
      [{ transform: rot }, { transform: rot + ' translateY(-520%)', opacity: 0 }],
      300 + n * 14,
      0,
      { left: '46%', top: '46%', color },
    )
  }
}

/** 顺序播放本次追加的行动。显示层只临时累加日志的实际生命变化，结束后直接采用服务端快照。
 * @param field 战场容器
 * @param replay 本次已提交的回合
 * @param events 与回合同时确认的事件，包含休息的实际恢复量
 * @param signal 切换战场、跳过或离开时的取消信号
 * @param show 更新当前行动文字及临时生命条的回调
 */
export async function playBattle(
  field: HTMLElement,
  replay: BattlePlayback,
  events: ConfirmedEvent[],
  signal: AbortSignal,
  show: (text: string, hp: Map<string, number>) => void,
) {
  const { before, after } = replay
  const bodies = new Map(
    Array.from(field.querySelectorAll<HTMLElement>('[data-unit]'), (node) => [node.dataset.unit!, node] as const),
  )
  const hp = new Map(before.units.map((unit) => [unit.id, unit.hp] as const))
  const guards = new Set(before.units.filter((unit) => unit.defending).map((unit) => unit.id))
  /** 暂停至下一动画节点。@param ms 等待毫秒数 */
  const wait = (ms: number) => new Promise<void>((resolve) => window.setTimeout(resolve, ms))
  const poses: Record<string, string> = { CHARGE: '蓄力', INSPECT: '观察', DODGE: '准备闪避', FOCUS: '集中' }
  for (const event of after.feedback) {
    if (signal.aborted) return
    const { action, actorId, targetId, damage, healing, spirit, outcome, text } = event
    const actor = bodies.get(actorId)
    const target = bodies.get(targetId)
    if (!actor || !target) continue
    show(text, hp)
    if (action === 'RETREAT' && outcome === 'ESCAPED' && after.result === 'ESCAPED') {
      retreat(actor)
      await wait(1080)
    } else if (action === 'DEFEND') {
      guards.add(actorId)
      guard(actor)
      await wait(605)
    } else if (action === 'REST' || healing || spirit) {
      const ap =
        action === 'REST'
          ? (events.find((item) => item.domain === 'ap' && item.type === 'battle_rest' && item.subject === actorId)
              ?.amount ?? 0)
          : 0
      const amounts = [
        healing && '+' + healing + ' HP',
        spirit && '+' + spirit + ' SP',
        ap && '+' + ap + ' AP',
      ].filter(Boolean)
      if (amounts.length) recover(actor, !!healing)
      await wait(320)
      if (signal.aborted) return
      hp.set(actorId, (hp.get(actorId) ?? 0) + healing)
      show(text, hp)
      floatText(actor, amounts.join(' · ') || '休息', healing ? '#8affbf' : '#ffdf8f')
      await wait(600)
    } else if (damage || outcome === 'DODGE' || outcome === 'FAILURE') {
      if (actor !== target) strike(actor, target)
      await wait(240)
      if (signal.aborted) return
      if (event.collective) {
        for (const unit of after.units) {
          const body = bodies.get(unit.id)
          if (!body || unit.player || unit.hp > 0) continue
          impact(body, true)
          hp.set(unit.id, unit.hp)
        }
      } else if (damage > 0) {
        const defended = guards.has(targetId)
        if (defended) block(target)
        else impact(target, ['SKILL', 'SPELL', 'SPECIAL', 'RELEASE'].includes(action))
        const prefix = defended ? '格挡 ' : outcome === 'CRITICAL' ? '暴击 ' : ''
        floatText(target, prefix + '−' + damage, defended ? '#acf5ff' : '#ffe1a2')
        hp.set(targetId, Math.max(0, (hp.get(targetId) ?? 0) - damage))
      } else {
        target.animate([{ translate: '0' }, { translate: '15% -8%' }, { translate: '0' }], 380)
        floatText(target, outcome === 'DODGE' ? '闪避' : '未命中', '#c5f6ff')
      }
      show(text, hp)
      await wait(485)
    } else {
      const focus = action === 'INSPECT' ? target : actor
      if (poses[action]) floatText(focus, poses[action], '#ffdf92')
      focus.animate(
        [
          { filter: 'brightness(1)' },
          { filter: 'brightness(2) drop-shadow(0 0 8px #efc476)' },
          { filter: 'brightness(1)' },
        ],
        480,
      )
      await wait(490)
    }
  }
  if (after.result !== 'ACTIVE' && after.result !== 'ESCAPED' && !signal.aborted) await wait(300)
}
