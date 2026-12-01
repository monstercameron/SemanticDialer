// Colors come from Google's material-color-utilities source (see ../vendor/README.md).
// CMF uses the 2026 color spec; the other styles use 2025.
// Motion and shapes follow the values in AndroidX Compose Material 3 tokens.
import {
  argbFromHex, Blend, Hct, hexFromArgb, MaterialDynamicColors,
  SchemeCmf, SchemeExpressive, SchemeNeutral, SchemeTonalSpot, SchemeVibrant, TonalPalette,
} from '../vendor/material-color-utilities/index.ts'

export const SEEDS = [
  ['#4285f4', 'Blue'],
  ['#34a853', 'Green'],
  ['#8e5bd9', 'Violet'],
  ['#e8710a', 'Orange'],
  ['#d93a6a', 'Rose'],
]

export const STYLES = [
  ['tonal', 'Tonal spot', SchemeTonalSpot],
  ['expressive', 'Expressive', SchemeExpressive],
  ['vibrant', 'Vibrant', SchemeVibrant],
  ['neutral', 'Neutral', SchemeNeutral],
  ['cmf', 'CMF', SchemeCmf],
]

const dynamic = new MaterialDynamicColors()
const kebab = (name) => name.replace(/_/g, '-')

export function colorVars({ seed, seed2, style, theme }) {
  const dark = theme === 'dark'
  const source = argbFromHex(seed)
  const Scheme = (STYLES.find(([id]) => id === style) ?? STYLES[0])[2]
  const hct = (hex) => Hct.fromInt(argbFromHex(hex))
  // CMF takes up to two source colors. Picking the same color twice acts as one.
  const cmf = Scheme === SchemeCmf
  const scheme = new Scheme(cmf ? [hct(seed), hct(seed2)] : hct(seed), dark, 0, cmf ? '2026' : '2025', 'phone')
  const vars = {}
  for (const color of dynamic.allColors) {
    if (color) vars[`--md-${kebab(color.name)}`] = hexFromArgb(color.getArgb(scheme))
  }
  // Answer green and warning amber are custom colors, shifted toward the seed.
  for (const [name, hex] of [['call', '#188038'], ['warn', '#f9ab00']]) {
    const palette = TonalPalette.fromInt(Blend.harmonize(argbFromHex(hex), source))
    const tone = (t) => hexFromArgb(palette.tone(t))
    vars[`--md-${name}`] = tone(dark ? 80 : 40)
    vars[`--md-on-${name}`] = tone(dark ? 20 : 100)
    vars[`--md-${name}-container`] = tone(dark ? 30 : 90)
    vars[`--md-on-${name}-container`] = tone(dark ? 90 : 10)
  }
  return vars
}

// A damped spring sampled into a CSS linear() easing, with its settle time.
function spring(damping, stiffness) {
  const w = Math.sqrt(stiffness)
  const duration = Math.log(1000) / (damping * w) * (damping < 1 ? 1 : 1.3)
  const at = (t) => {
    if (damping >= 1) return 1 - Math.exp(-w * t) * (1 + w * t)
    const wd = w * Math.sqrt(1 - damping ** 2)
    return 1 - Math.exp(-damping * w * t) * (Math.cos(wd * t) + (damping * w / wd) * Math.sin(wd * t))
  }
  const steps = 40
  const points = Array.from({ length: steps + 1 }, (_, i) =>
    i === steps ? 1 : Number(at((duration * i) / steps).toFixed(4)))
  return { ease: `linear(${points.join(', ')})`, ms: `${Math.round(duration * 1000)}ms` }
}

// A rounded shape with n soft lobes. Every shape has the same point count so CSS can morph them.
function lobes(n, depth, turn = 0) {
  const points = Array.from({ length: 96 }, (_, i) => {
    const a = (i / 96) * Math.PI * 2
    const r = 50 * (1 - depth + depth * Math.cos(n * (a + turn)))
    return `${(50 + r * Math.cos(a)).toFixed(2)}% ${(50 + r * Math.sin(a)).toFixed(2)}%`
  })
  return `polygon(${points.join(', ')})`
}

const motion = Object.entries({
  'fast-spatial': spring(0.6, 800),
  spatial: spring(0.8, 380),
  'slow-spatial': spring(0.8, 200),
  'fast-effects': spring(1, 3800),
  effects: spring(1, 1600),
}).flatMap(([name, s]) => [[`--ease-${name}`, s.ease], [`--time-${name}`, s.ms]])

export const staticVars = {
  ...Object.fromEntries(motion),
  '--shape-cookie': lobes(9, 0.06),
  '--shape-sunny': lobes(8, 0.1),
  '--shape-clover': lobes(4, 0.14),
  '--shape-pentagon': lobes(5, 0.08),
  '--shape-oval': lobes(2, 0.12, -Math.PI / 4),
}
