import { useEffect, useMemo, useRef, useState } from 'react'
import { SOUND_DEFAULTS, SoundContext, usePlayer, useRingtoneFiles } from './sound.js'
import { groups, pages } from './pages.js'
import { Icon } from './ui.jsx'
import { colorVars, SEEDS, STYLES } from './theme.js'
import { DEVICES, layoutFor, windowFor } from './devices.js'
import { BEZEL, Phone } from './Phone.jsx'
import { PortraitContext, usePortraitStore } from './portraits.jsx'
import { CallsContext } from './calls.js'
import { PLACES_DEFAULTS, PlacesContext } from './consent.js'

const NEW_CALL_PAGES = ['home', 'keypad', 'history', 'incoming', 'incoming-card', 'screening']

const DEFAULTS = {
  theme: 'dark', seed: SEEDS[0][0], seed2: SEEDS[3][0], style: 'tonal', answer: 'tap', favorites: 'row', incall: 'four',
  device: DEVICES[0].id, rotated: false, hinge: true, person: 'Ada Okafor', soundFor: '', pattern: '', call: 'ada', placeId: '',
}

function useStored(key, initial) {
  const [value, setValue] = useState(() => {
    try {
      return { ...initial, ...JSON.parse(localStorage.getItem(key)) }
    } catch {
      return initial
    }
  })
  useEffect(() => {
    try {
      localStorage.setItem(key, JSON.stringify(value))
    } catch {
      // Storage can be blocked; the mockup still works without saving.
    }
  }, [key, value])
  return [value, setValue]
}

// Scale a phone of the given size to fit the stage.
function useFit(width, height, mode) {
  const ref = useRef(null)
  const [box, setBox] = useState(null)
  useEffect(() => {
    const node = ref.current
    if (!node) return undefined
    const observer = new ResizeObserver(([entry]) => setBox(entry.contentRect))
    observer.observe(node)
    return () => observer.disconnect()
  }, [mode])
  const scale = box ? Math.min(1, box.width / (width + 24), box.height / (height + 24)) : 0.6
  return [ref, Math.max(0.2, scale)]
}

function Scaled({ scale, win, children }) {
  const width = win.w + BEZEL * 2
  const height = win.h + BEZEL * 2
  return (
    <div style={{ width: width * scale, height: height * scale, flex: 'none' }}>
      <div style={{ width, transform: `scale(${scale})`, transformOrigin: 'top left' }}>{children}</div>
    </div>
  )
}

// #home shows one page, #overview every page, #compare/home one page on every device.
function readHash() {
  const [first, second] = window.location.hash.slice(1).split('/')
  if (first === 'overview') return { mode: 'overview', id: 'home' }
  if (first === 'compare') return { mode: 'compare', id: second || 'home' }
  return { mode: 'single', id: first || 'home' }
}

export default function App() {
  const [route, setRoute] = useState(readHash)
  const [opts, setOpts] = useStored('mockup-options', DEFAULTS)
  const [notes, setNotes] = useStored('mockup-notes', {})
  const [copied, setCopied] = useState('')
  const portraits = usePortraitStore()
  const [sound, setSound] = useStored('mockup-sound', SOUND_DEFAULTS)
  const [callEdits, setCallEdits] = useStored('mockup-calls', {})
  const [places, setPlaces] = useStored('mockup-places', PLACES_DEFAULTS)
  // Whether the notice was given on the current call. It is never saved between sessions.
  const [live, setLiveState] = useState({})
  const ringtones = useRingtoneFiles()
  const player = usePlayer()
  const win = windowFor(opts.device, opts.rotated)
  const [stageRef, scale] = useFit(win.w, win.h, route.mode)
  const { seed, seed2, style, theme } = opts
  const colors = useMemo(() => colorVars({ seed, seed2, style, theme }), [seed, seed2, style, theme])

  useEffect(() => {
    const onHash = () => setRoute(readHash())
    window.addEventListener('hashchange', onHash)
    return () => window.removeEventListener('hashchange', onHash)
  }, [])

  const { mode } = route
  const overview = mode === 'overview'
  const page = pages.find((p) => p.id === route.id) ?? pages[0]
  const index = pages.indexOf(page)
  const href = (id) => (mode === 'compare' ? `#compare/${id}` : `#${id}`)
  const go = (id) => { window.location.hash = href(id) }
  const { stop } = player
  // A new call has to give the notice again.
  useEffect(() => {
    if (NEW_CALL_PAGES.includes(route.id)) setLiveState((state) => ({ ended: state.ended }))
  }, [route.id])
  // Nothing keeps ringing after you move to another page.
  useEffect(() => stop, [route.id, mode, stop])
  const setOpt = (key, value) => setOpts((current) => ({ ...current, [key]: value }))
  const noted = pages.filter((p) => notes[p.id]?.trim())
  const feedback = noted.map((p) => `## ${p.title} (${p.id})\n${notes[p.id].trim()}`).join('\n\n')
  const layout = layoutFor(page.id, win)
  const shared = { opts, setOpt, colors, showHinge: opts.hinge }

  const copy = async () => {
    try {
      await navigator.clipboard.writeText(feedback)
      setCopied('Copied. Paste it into the chat.')
    } catch {
      setCopied('Copy was blocked. Select the text below.')
    }
  }

  const select = (key, label, choices) => (
    <label>
      {label}
      <select value={opts[key]} onChange={(e) => setOpt(key, e.target.value)}>
        {choices.map(([id, text]) => <option key={id} value={id}>{text}</option>)}
      </select>
    </label>
  )

  // Overview thumbnails keep a similar area whatever the device shape.
  const thumb = Math.min(380 / (win.h + BEZEL * 2), 340 / (win.w + BEZEL * 2))

  const people = { ...portraits, person: opts.person, setPerson: (name) => setOpt('person', name) }

  const sounds = {
    ...ringtones,
    player,
    settings: sound,
    setDefaults: (patch) => setSound((s) => ({ ...s, defaults: { ...s.defaults, ...patch } })),
    setPersonSound: (name, patch) => setSound((s) => ({ ...s, people: { ...s.people, [name]: { ...s.people[name], ...patch } } })),
    resetPerson: (name) => setSound((s) => {
      const { [name]: gone, ...rest } = s.people
      return { ...s, people: rest }
    }),
    savePattern: ({ id = `melody-${Date.now()}`, name, stepMs, steps }) => {
      const saved = { id, name, stepMs, steps }
      setSound((s) => ({ ...s, patterns: [...s.patterns.filter((p) => p.id !== id), saved] }))
      return id
    },
    // Anyone using a deleted melody goes back to the shared choice.
    removePattern: (id) => setSound((s) => ({
      patterns: s.patterns.filter((p) => p.id !== id),
      defaults: s.defaults.vibration === id ? { ...s.defaults, vibration: SOUND_DEFAULTS.defaults.vibration } : s.defaults,
      people: Object.fromEntries(Object.entries(s.people).map(([name, own]) => [name, own.vibration === id ? { ...own, vibration: '' } : own])),
    })),
  }

  const calls = {
    edits: callEdits,
    change: (id, patch) => setCallEdits((all) => ({ ...all, [id]: { ...all[id], ...patch } })),
    revert: (id, keys) => setCallEdits((all) => ({
      ...all, [id]: Object.fromEntries(Object.entries(all[id] ?? {}).filter(([key]) => !keys.includes(key))),
    })),
  }

  const whereabouts = {
    settings: places,
    change: (patch) => setPlaces((p) => ({ ...p, ...patch })),
    live,
    setLive: (key, value) => setLiveState((state) => ({ ...state, [key]: value })),
  }

  return (
    <PlacesContext.Provider value={whereabouts}>
    <CallsContext.Provider value={calls}>
    <SoundContext.Provider value={sounds}>
    <PortraitContext.Provider value={people}>
    <div className="workbench">
      <aside className="pages">
        <h1>SemanticDialer <small>interactive mockup · {pages.length} pages</small></h1>
        <a href="#overview" className={overview ? 'on' : ''}><Icon name="grid_view" size={18} /> All pages</a>
        <a href={mode === 'compare' ? `#${page.id}` : `#compare/${page.id}`} className={mode === 'compare' ? 'on' : ''}>
          <Icon name="devices" size={18} /> All devices
        </a>
        {groups.map((group) => (
          <nav key={group.name} aria-label={group.name}>
            <h2>{group.name}</h2>
            {group.pages.map((p) => (
              <a key={p.id} href={href(p.id)} className={!overview && p.id === page.id ? 'on' : ''}>
                <span className="number">{pages.indexOf(p) + 1}</span>
                {p.title}
                {notes[p.id]?.trim() && <Icon name="comment" fill size={14} />}
              </a>
            ))}
          </nav>
        ))}
      </aside>

      <main>
        <div className="toolbar">
          {mode !== 'compare' && (
            <>
              {select('device', 'Device', DEVICES.map((d) => [d.id, d.name]))}
              <button type="button" aria-pressed={opts.rotated} onClick={() => setOpt('rotated', !opts.rotated)}>
                <Icon name="screen_rotation" size={16} /> Rotate
              </button>
              {win.device.partner && (
                <button type="button" onClick={() => setOpts((o) => ({ ...o, device: win.device.partner, rotated: false }))}>
                  <Icon name="devices_fold" size={16} /> {win.device.hinge ? 'Close' : 'Open'}
                </button>
              )}
            </>
          )}
          <label>
            <input type="checkbox" checked={opts.hinge} onChange={(e) => setOpt('hinge', e.target.checked)} /> Show fold
          </label>
          <label>
            You are at
            <select value={places.here} onChange={(e) => whereabouts.change({ here: e.target.value })}>
              {places.places.map((p) => <option key={p.id} value={p.id}>{p.name}</option>)}
              <option value="off">Location unavailable</option>
            </select>
          </label>
          {select('theme', 'Theme', [['dark', 'Dark'], ['light', 'Light']])}
          <label>
            Seed color
            <input type="color" value={opts.seed} onChange={(e) => setOpt('seed', e.target.value)} />
          </label>
          {select('style', 'Color style', STYLES.map(([id, name]) => [id, name]))}
          {opts.style === 'cmf' && (
            <label>
              Second color
              <input type="color" value={opts.seed2} onChange={(e) => setOpt('seed2', e.target.value)} />
            </label>
          )}
          {select('answer', 'Answer', [['swipe', 'Swipe'], ['tap', 'Single tap']])}
          {select('favorites', 'Favorites', [['row', 'Row'], ['grid', 'Grid']])}
          {select('incall', 'In-call', [['four', 'Four across'], ['two', 'Large pills']])}
        </div>
        {mode === 'overview' && (
          <div className="overview">
            {pages.map((p, i) => (
              <figure key={p.id}>
                <div className="thumb">
                  <div inert={true}>
                    <Scaled scale={thumb} win={win}><Phone page={p} win={win} go={() => {}} {...shared} /></Scaled>
                  </div>
                  <a href={`#${p.id}`} aria-label={`Open ${p.title}`} />
                </div>
                <figcaption>{i + 1}. {p.title}</figcaption>
              </figure>
            ))}
          </div>
        )}
        {mode === 'compare' && (
          <div className="compare">
            {DEVICES.map((d) => {
              const each = windowFor(d.id, false)
              return (
                <figure key={d.id}>
                  {/* One shared scale keeps the devices in proportion to each other in dp. */}
                  <Scaled scale={0.45} win={each}><Phone page={page} win={each} go={go} {...shared} /></Scaled>
                  <figcaption>{d.name}<small>{each.w} × {each.h} dp</small></figcaption>
                </figure>
              )
            })}
          </div>
        )}
        {mode === 'single' && (
          <div className="stage" ref={stageRef}>
            <Scaled scale={scale} win={win}><Phone page={page} win={win} go={go} {...shared} live /></Scaled>
          </div>
        )}
      </main>

      <aside className="notes">
        {!overview && (
          <>
            <div className="stepper">
              <button type="button" disabled={index === 0} onClick={() => go(pages[index - 1].id)}>Previous</button>
              <span>{index + 1} / {pages.length}</span>
              <button type="button" disabled={index === pages.length - 1} onClick={() => go(pages[index + 1].id)}>Next</button>
            </div>
            <h2>{page.title}</h2>
            <p>{page.purpose}</p>
            <p className="meta">Phase {page.phase} · {page.features}</p>
            <h3>To decide</h3>
            <p>{page.question}</p>
            <h3><label htmlFor="note">Your notes</label></h3>
            <textarea
              id="note"
              value={notes[page.id] ?? ''}
              placeholder="What should change on this page?"
              onChange={(e) => { setCopied(''); setNotes({ ...notes, [page.id]: e.target.value }) }}
            />
          </>
        )}
        <button type="button" className="copy" disabled={!noted.length} onClick={copy}>
          Copy all notes ({noted.length})
        </button>
        {copied && <p role="status">{copied}</p>}
        {copied.startsWith('Copy was') && <textarea readOnly value={feedback} />}
        {mode !== 'compare' && (
          <>
            <h3>This screen</h3>
            <p>{win.w} × {win.h} dp (estimated) · width {win.widthClass}, height {win.heightClass}</p>
            <p>
              {overview ? 'Layout varies by page.' : `${layout.panes.length > 1 ? 'Two panes' : 'One pane'} · ${layout.rail ? 'side rail' : layout.bar ? 'bottom bar' : 'no navigation'}`}
            </p>
            <p className="meta">{win.device.notes}</p>
          </>
        )}
      </aside>
    </div>
    </PortraitContext.Provider>
    </SoundContext.Provider>
    </CallsContext.Provider>
    </PlacesContext.Provider>
  )
}
