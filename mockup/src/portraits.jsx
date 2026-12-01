// Portraits: a photo, GIF or video assigned to a person. Files stay in this browser (IndexedDB).
import { createContext, useCallback, useEffect, useRef, useState } from 'react'
import { hexFromArgb, QuantizerCelebi, Score } from '../vendor/material-color-utilities/index.ts'
import { autoType, TypeArt } from './typography.jsx'

export const PRESETS = [
  { name: 'Dusk', className: 'art-0', seed: '#6c2e7d' },
  { name: 'Lagoon', className: 'art-1', seed: '#2d6a62' },
  { name: 'Plum', className: 'art-2', seed: '#7b1e3a' },
  { name: 'Slate', className: 'art-3', seed: '#4a5d70' },
  { name: 'Aurora (moving)', className: 'art-aurora', seed: '#1fa88a' },
]

const NEW_CARD = {
  type: 'type', preset: 0, fit: 'cover', x: 50, y: 40, zoom: 1, font: 0, textPos: 'top',
  sound: false, themed: true, during: true, avatar: true, fullScreen: true,
}

// Without a saved portrait, a person gets a typography portrait made from their name.
export const defaultCard = (name) => ({ ...NEW_CARD, ...autoType(name), name })
export const cardFor = (cards, name) => cards[name] ?? defaultCard(name)

export const PortraitContext = createContext({
  cards: {}, save: () => {}, remove: () => {}, person: 'Ada Okafor', setPerson: () => {}, error: '',
})

const DB = 'smart-dialer-mockup'

function database() {
  return new Promise((resolve, reject) => {
    const open = indexedDB.open(DB, 1)
    open.onupgradeneeded = () => {
      open.result.createObjectStore('cards')
      open.result.createObjectStore('media')
    }
    open.onsuccess = () => resolve(open.result)
    open.onerror = () => reject(open.error)
  })
}

async function write(work) {
  const db = await database()
  await new Promise((resolve, reject) => {
    const tx = db.transaction(['cards', 'media'], 'readwrite')
    work(tx.objectStore('cards'), tx.objectStore('media'))
    tx.oncomplete = resolve
    tx.onerror = tx.onabort = () => reject(tx.error)
  })
  db.close()
}

async function readAll() {
  const db = await database()
  const all = (store, method) => new Promise((resolve, reject) => {
    const request = db.transaction(store).objectStore(store)[method]()
    request.onsuccess = () => resolve(request.result)
    request.onerror = () => reject(request.error)
  })
  const [names, cards, mediaNames, blobs] = await Promise.all([
    all('cards', 'getAllKeys'), all('cards', 'getAll'), all('media', 'getAllKeys'), all('media', 'getAll'),
  ])
  db.close()
  const media = Object.fromEntries(mediaNames.map((name, i) => [name, blobs[i]]))
  return Object.fromEntries(names.map((name, i) => {
    const blob = media[name]
    return [name, blob ? { ...cards[i], url: URL.createObjectURL(blob) } : cards[i]]
  }))
}

const NOT_SAVED = 'This browser would not save the portrait. It will be lost on reload.'

export function usePortraitStore() {
  const [cards, setCards] = useState({})
  const [error, setError] = useState('')
  const latest = useRef(cards)
  const update = (next) => { latest.current = next; setCards(next) }

  useEffect(() => {
    // Anything assigned while loading wins over what was stored.
    readAll()
      .then((stored) => update({ ...stored, ...latest.current }))
      .catch(() => setError(NOT_SAVED))
  }, [])

  const save = useCallback((name, patch, blob) => {
    const previous = latest.current[name]
    const card = { ...defaultCard(name), ...previous, ...patch, name }
    if (blob !== undefined) {
      if (previous?.url) URL.revokeObjectURL(previous.url)
      if (blob) card.url = URL.createObjectURL(blob)
      else delete card.url
    }
    update({ ...latest.current, [name]: card })
    const { url, ...settings } = card
    write((cardStore, mediaStore) => {
      cardStore.put(settings, name)
      if (blob) mediaStore.put(blob, name)
      if (blob === null) mediaStore.delete(name)
    }).then(() => setError('')).catch(() => setError(NOT_SAVED))
  }, [])

  const remove = useCallback((name) => {
    const { [name]: gone, ...rest } = latest.current
    if (gone?.url) URL.revokeObjectURL(gone.url)
    update(rest)
    write((cardStore, mediaStore) => {
      cardStore.delete(name)
      mediaStore.delete(name)
    }).catch(() => setError(NOT_SAVED))
  }, [])

  return { cards, save, remove, error }
}

// Pick a theme color from the picture, the way Android derives colors from a wallpaper.
export async function seedFrom(file) {
  let source
  let url
  if (file.type.startsWith('video/')) {
    url = URL.createObjectURL(file)
    source = document.createElement('video')
    source.muted = true
    source.preload = 'auto'
    await new Promise((resolve, reject) => {
      // The very first frame is often blank, so read one a little way in.
      source.onloadeddata = () => {
        source.currentTime = Number.isFinite(source.duration) ? Math.min(0.5, source.duration / 2) : 0.5
      }
      source.onseeked = resolve
      source.onerror = reject
      setTimeout(reject, 8000)
      source.src = url
    })
  } else {
    source = await createImageBitmap(file)
  }
  const canvas = document.createElement('canvas')
  canvas.width = canvas.height = 96
  const context = canvas.getContext('2d', { willReadFrequently: true })
  context.drawImage(source, 0, 0, 96, 96)
  if (url) URL.revokeObjectURL(url)
  const { data } = context.getImageData(0, 0, 96, 96)
  const pixels = []
  for (let i = 0; i < data.length; i += 4) {
    if (data[i + 3] === 255) pixels.push(((255 << 24) | (data[i] << 16) | (data[i + 1] << 8) | data[i + 2]) >>> 0)
  }
  return hexFromArgb(Score.score(QuantizerCelebi.quantize(pixels, 128))[0])
}

const still = () => window.matchMedia('(prefers-reduced-motion: reduce)').matches

function Video({ card, style, paused, sound, onError }) {
  const ref = useRef(null)
  const hold = paused || still()
  useEffect(() => {
    const video = ref.current
    video.muted = !sound
    const start = () => video.play().catch(() => {
      // Browsers block sound until the page has been clicked.
      video.muted = true
      video.play().catch(() => {})
    })
    if (hold) {
      video.pause()
      return undefined
    }
    start()
    // Browsers pause video in hidden tabs; resume when the tab is shown again.
    const resume = () => { if (!document.hidden) start() }
    document.addEventListener('visibilitychange', resume)
    return () => document.removeEventListener('visibilitychange', resume)
  }, [hold, sound, card.url])
  return <video ref={ref} src={hold ? `${card.url}#t=0.1` : card.url} style={style} loop muted playsInline preload="metadata" onError={onError} />
}

export function Portrait({ card, paused, sound = false, className = '' }) {
  const [failed, setFailed] = useState(null)
  if (card.type === 'type') {
    return <TypeArt name={card.name} layout={card.layout} seed={card.seed} font={card.font} paused={paused} className={className} />
  }
  if (card.type === 'preset') {
    return <div className={`portrait ${PRESETS[card.preset].className} ${className}`} />
  }
  const style = {
    objectFit: card.fit,
    objectPosition: `${card.x}% ${card.y}%`,
    transform: `scale(${card.zoom})`,
    transformOrigin: `${card.x}% ${card.y}%`,
  }
  const onError = () => setFailed(card.url)
  return (
    <div className={`portrait ${className}`}>
      {failed === card.url && <p className="portrait-error">This file can’t be played here.</p>}
      {failed !== card.url && (card.type === 'video'
        ? <Video card={card} style={style} paused={paused} sound={sound} onError={onError} />
        : <img src={card.url} alt="" draggable="false" style={style} onError={onError} />)}
    </div>
  )
}
