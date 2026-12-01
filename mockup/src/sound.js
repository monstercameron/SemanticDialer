// Ringtones and vibration melodies. Built-in tones are synthesized here; your own audio files
// stay in this browser (IndexedDB). Vibration is imitated with a low buzz and a shaking phone.
import { createContext, useCallback, useEffect, useRef, useState } from 'react'

const R = 0 // rest

// Notes are [MIDI number, beats].
export const TONES = [
  { id: 'chime', name: 'Chime', wave: 'sine', bpm: 112, notes: [[76, 0.5], [79, 0.5], [84, 1], [R, 0.5], [79, 0.5], [84, 1.5], [R, 1.5]] },
  { id: 'marimba', name: 'Marimba', wave: 'triangle', bpm: 128, notes: [[72, 0.25], [76, 0.25], [79, 0.25], [76, 0.25], [84, 0.5], [R, 0.5], [72, 0.25], [76, 0.25], [79, 0.25], [76, 0.25], [86, 0.5], [R, 1.5]] },
  { id: 'bell', name: 'Classic bell', wave: 'square', bpm: 120, notes: [...Array.from({ length: 8 }, (_, i) => [i % 2 ? 77 : 81, 0.125]), [R, 0.5], ...Array.from({ length: 8 }, (_, i) => [i % 2 ? 77 : 81, 0.125]), [R, 2]] },
  { id: 'lullaby', name: 'Lullaby', wave: 'sine', bpm: 84, notes: [[67, 1], [72, 1], [71, 0.5], [69, 0.5], [67, 1.5], [R, 1.5]] },
  { id: 'beacon', name: 'Beacon', wave: 'sawtooth', bpm: 100, notes: [[60, 0.5], [R, 0.25], [60, 0.5], [R, 0.25], [67, 1], [R, 1.5]] },
]

// A pattern is a list of equal steps. 0 is still; 1, 2 and 3 are soft, medium and strong.
const pattern = (id, name, stepMs, text) => ({ id, name, stepMs, steps: [...text].map(Number), builtIn: true })

export const PATTERNS = [
  pattern('pulse', 'Pulse', 125, '3333000033330000'),
  pattern('heartbeat', 'Heartbeat', 110, '3020000030200000'),
  pattern('knock', 'Double knock', 100, '3030000000303000'),
  pattern('waltz', 'Waltz', 140, '333010103330101000000000'),
  pattern('sos', 'SOS', 90, '10101003330333033301010100000000'),
  pattern('rise', 'Rising', 130, '1111222233330000'),
]

export const MODES = [
  ['both', 'Ring and vibrate', 'notifications_active'],
  ['ring', 'Ring only', 'volume_up'],
  ['vibrate', 'Vibrate only', 'vibration'],
  ['silent', 'Silent', 'notifications_off'],
]

export const SOUND_DEFAULTS = {
  defaults: { mode: 'both', ringtone: 'chime', vibration: 'pulse', fade: true },
  people: {},
  patterns: [],
}

export const SoundContext = createContext(null)

export const allPatterns = (settings) => [...PATTERNS, ...settings.patterns]

// What actually happens when this person calls.
export function effective(settings, files, name) {
  const own = settings.people[name] ?? {}
  const base = settings.defaults
  const mode = own.mode || base.mode
  const toneId = own.ringtone || base.ringtone
  const tone = TONES.find((t) => t.id === toneId) ?? files.find((f) => f.id === toneId) ?? TONES[0]
  const patternId = own.vibration || base.vibration
  const vibration = allPatterns(settings).find((p) => p.id === patternId) ?? PATTERNS[0]
  return {
    mode, tone, vibration, fade: base.fade,
    rings: mode === 'both' || mode === 'ring',
    vibrates: mode === 'both' || mode === 'vibrate',
    custom: Boolean(own.mode || own.ringtone || own.vibration),
  }
}

export function summaryOf(settings, files, name) {
  const e = effective(settings, files, name)
  if (e.mode === 'silent') return 'Silent'
  return [e.rings && e.tone.name, e.vibrates && `${e.vibration.name} vibration`].filter(Boolean).join(' · ')
}

let audio
function context() {
  audio ??= new AudioContext()
  audio.resume()
  return audio
}

function note(ac, out, { wave, midi, at, length, level = 0.18 }) {
  const osc = ac.createOscillator()
  const gain = ac.createGain()
  osc.type = wave
  osc.frequency.value = 440 * 2 ** ((midi - 69) / 12)
  const peak = wave === 'square' || wave === 'sawtooth' ? level * 0.4 : level
  gain.gain.setValueAtTime(0.0001, at)
  gain.gain.exponentialRampToValueAtTime(peak, at + 0.012)
  gain.gain.exponentialRampToValueAtTime(0.0001, at + length)
  osc.connect(gain).connect(out)
  osc.start(at)
  osc.stop(at + length + 0.02)
}

// Plays a tone on a loop. Returns a function that stops it.
function startTone(tone, { fade }) {
  if (tone.url) {
    const element = new Audio(tone.url)
    const from = tone.start || 0
    element.currentTime = from
    element.volume = fade ? 0.05 : 1
    element.onended = () => { element.currentTime = from; element.play().catch(() => {}) }
    element.play().catch(() => {})
    const ramp = fade && setInterval(() => { element.volume = Math.min(1, element.volume + 0.05) }, 250)
    return () => { clearInterval(ramp); element.pause() }
  }
  const ac = context()
  const out = ac.createGain()
  out.gain.setValueAtTime(fade ? 0.15 : 1, ac.currentTime)
  out.gain.linearRampToValueAtTime(1, ac.currentTime + (fade ? 5 : 0))
  out.connect(ac.destination)
  const beat = 60 / tone.bpm
  let timer
  const loop = (at) => {
    let t = at
    for (const [midi, beats] of tone.notes) {
      if (midi) note(ac, out, { wave: tone.wave, midi, at: t, length: Math.max(0.09, beats * beat * 0.95) })
      t += beats * beat
    }
    timer = setTimeout(() => loop(t), Math.max(0, (t - ac.currentTime - 0.1) * 1000))
  }
  loop(ac.currentTime + 0.05)
  return () => { clearTimeout(timer); out.disconnect() }
}

export function buzz(level, ms) {
  const ac = context()
  const now = ac.currentTime
  note(ac, ac.destination, { wave: 'sawtooth', midi: 38, at: now, length: ms / 1000, level: 0.12 * level })
}

// Runs a vibration melody on a loop, reporting each step.
function startPattern(melody, { audible, onStep }) {
  let step = 0
  const tick = () => {
    const level = melody.steps[step]
    onStep(step, level)
    if (level) {
      if (audible) buzz(level, melody.stepMs)
      // Real motors on phones: only on or off here, because web pages cannot set strength.
      navigator.vibrate?.(Math.round(melody.stepMs * (0.4 + level * 0.2)))
    }
    step = (step + 1) % melody.steps.length
  }
  tick()
  const timer = setInterval(tick, melody.stepMs)
  return () => { clearInterval(timer); navigator.vibrate?.(0) }
}

// One thing plays at a time.
export function usePlayer() {
  const [playing, setPlaying] = useState(null)
  const stops = useRef([])
  const stop = useCallback(() => {
    stops.current.forEach((end) => end())
    stops.current = []
    setPlaying(null)
  }, [])
  const play = useCallback((key, { tone, melody, fade = false, audibleBuzz = true }) => {
    stop()
    setPlaying({ key, step: -1, level: 0 })
    if (tone) stops.current.push(startTone(tone, { fade }))
    if (melody) {
      stops.current.push(startPattern(melody, {
        audible: audibleBuzz,
        onStep: (step, level) => setPlaying({ key, step, level }),
      }))
    }
  }, [stop])
  useEffect(() => stop, [stop])
  return { playing, play, stop }
}

const open = () => new Promise((resolve, reject) => {
  const request = indexedDB.open('smart-dialer-sound', 1)
  request.onupgradeneeded = () => request.result.createObjectStore('files', { keyPath: 'id' })
  request.onsuccess = () => resolve(request.result)
  request.onerror = () => reject(request.error)
})

async function store(mode, work) {
  const db = await open()
  const result = await new Promise((resolve, reject) => {
    const tx = db.transaction('files', mode)
    const request = work(tx.objectStore('files'))
    tx.oncomplete = () => resolve(request?.result)
    tx.onerror = tx.onabort = () => reject(tx.error)
  })
  db.close()
  return result
}

export function useRingtoneFiles() {
  const [files, setFiles] = useState([])
  const [error, setError] = useState('')
  const latest = useRef(files)
  const update = (next) => { latest.current = next; setFiles(next) }
  const failed = () => setError('This browser would not save the sound. It will be lost on reload.')

  useEffect(() => {
    store('readonly', (s) => s.getAll())
      .then((saved) => {
        const known = new Set(latest.current.map((f) => f.id))
        update([...saved.filter((f) => !known.has(f.id)).map((f) => ({ ...f, url: URL.createObjectURL(f.blob) })), ...latest.current])
      })
      .catch(failed)
  }, [])

  const put = useCallback(({ url, ...file }) => {
    store('readwrite', (s) => s.put(file)).then(() => setError('')).catch(failed)
  }, [])

  const addFile = useCallback((blob) => {
    const file = { id: `file-${Date.now()}`, name: blob.name.replace(/\.[^.]+$/, ''), blob, start: 0 }
    update([...latest.current, { ...file, url: URL.createObjectURL(blob) }])
    put(file)
    return file.id
  }, [put])

  const changeFile = useCallback((id, patch) => {
    update(latest.current.map((f) => (f.id === id ? { ...f, ...patch } : f)))
    put(latest.current.find((f) => f.id === id))
  }, [put])

  const removeFile = useCallback((id) => {
    const gone = latest.current.find((f) => f.id === id)
    if (gone) URL.revokeObjectURL(gone.url)
    update(latest.current.filter((f) => f.id !== id))
    store('readwrite', (s) => s.delete(id)).catch(failed)
  }, [])

  return { files, addFile, changeFile, removeFile, fileError: error }
}

// Turn a ringtone into a vibration melody that follows it.
export async function patternFromTone(tone, stepMs = 125, length = 32) {
  const steps = Array(length).fill(0)
  if (!tone.url) {
    const beat = 60000 / tone.bpm
    let at = 0
    for (const [midi, beats] of tone.notes) {
      const first = Math.round(at / stepMs)
      const last = Math.round((at + beats * beat) / stepMs)
      for (let i = first; midi && i < Math.max(last, first + 1) && i < length; i += 1) steps[i] = i === first ? 3 : 1
      at += beats * beat
    }
    return steps
  }
  const data = await (await fetch(tone.url)).arrayBuffer()
  const decoded = await context().decodeAudioData(data)
  const samples = decoded.getChannelData(0)
  const size = Math.round((decoded.sampleRate * stepMs) / 1000)
  const start = Math.round((tone.start || 0) * decoded.sampleRate)
  const loud = steps.map((_, i) => {
    const part = samples.subarray(start + i * size, start + (i + 1) * size)
    return part.length ? Math.sqrt(part.reduce((sum, v) => sum + v * v, 0) / part.length) : 0
  })
  const top = Math.max(...loud)
  return loud.map((v) => (!top || v < top * 0.25 ? 0 : v < top * 0.45 ? 1 : v < top * 0.7 ? 2 : 3))
}
