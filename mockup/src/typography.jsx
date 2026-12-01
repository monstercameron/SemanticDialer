// Typography portraits: when someone has no picture, their name becomes the artwork.
import { argbFromHex, Hct, hexFromArgb, TonalPalette } from '../vendor/material-color-utilities/index.ts'
import { SEEDS } from './theme.js'

export const LAYOUTS = [
  ['initials', 'Initials'],
  ['stack', 'Stack'],
  ['poster', 'Poster'],
  ['vertical', 'Vertical'],
  ['flow', 'Flow (moving)'],
]

const hash = (text) => [...text].reduce((sum, c) => (sum * 31 + c.charCodeAt(0)) >>> 0, 7)

// Each name gets its own starting layout and color, and keeps them.
export const autoType = (name) => ({
  layout: LAYOUTS[hash(name) % LAYOUTS.length][0],
  seed: SEEDS[hash(`${name} color`) % SEEDS.length][0],
})

function inks(seed) {
  const source = Hct.fromInt(argbFromHex(seed))
  const main = TonalPalette.fromHueAndChroma(source.hue, Math.max(source.chroma, 48))
  const accent = TonalPalette.fromHueAndChroma((source.hue + 70) % 360, 48)
  return {
    '--ink-ground': hexFromArgb(main.tone(14)),
    '--ink-deep': hexFromArgb(main.tone(28)),
    '--ink-main': hexFromArgb(main.tone(80)),
    '--ink-accent': hexFromArgb(accent.tone(72)),
  }
}

// One word stretched to the full width, whatever the screen shape.
function Line({ text, className }) {
  const letters = [...text].length
  // Short words are not stretched as far, so their letters keep a natural shape.
  const span = Math.min(96, letters * 22)
  return (
    <svg viewBox="0 0 100 27" className={className}>
      <text x="50" y="23.5" textAnchor="middle" textLength={span} lengthAdjust="spacingAndGlyphs">{text}</text>
    </svg>
  )
}

export function TypeArt({ name, layout, seed, font = 0, paused, className = '' }) {
  const auto = autoType(name)
  const kind = layout ?? auto.layout
  const words = name.toUpperCase().split(' ').filter(Boolean)
  const first = words[0] ?? '?'
  const initials = words.slice(0, 2).map((w) => [...w][0])
  return (
    <div
      className={`portrait type-art type-${kind} weight-${font} ${paused ? 'paused' : ''} ${className}`}
      style={inks(seed ?? auto.seed)}
      aria-hidden="true"
    >
      {kind === 'initials' && initials.map((letter, i) => <span key={i}>{letter}</span>)}
      {kind === 'stack' && Array.from({ length: 14 }, (_, i) => <Line key={i} text={first} className={`ink-${i % 3}`} />)}
      {kind === 'poster' && words.slice(0, 4).map((word, i) => <Line key={i} text={word} className={`ink-${i % 2 ? 2 : 0}`} />)}
      {kind === 'vertical' && <span style={{ '--letters': [...first].length }}>{first}</span>}
      {kind === 'flow' && Array.from({ length: 12 }, (_, i) => <span key={i} style={{ animationDelay: `${i * -0.35}s` }}>{first}</span>)}
    </div>
  )
}
