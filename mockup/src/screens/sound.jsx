import { useContext, useEffect, useRef, useState } from 'react'
import { Avatar, Banner, Button, ButtonGroup, Icon, IconButton, Row, Section, SwitchRow, TopBar } from '../ui.jsx'
import { allPatterns, buzz, effective, MODES, patternFromTone, SoundContext, summaryOf, TONES } from '../sound.js'
import { PortraitContext } from '../portraits.jsx'
import { contacts } from '../data.js'

const firstName = (name) => name.split(' ')[0]

// Stop any preview when the screen is left.
function useStopOnLeave(stop) {
  useEffect(() => stop, [stop])
}

function Dots({ melody, step = -1 }) {
  return (
    <span className="dots" aria-hidden="true">
      {melody.steps.map((level, i) => <i key={i} className={i === step ? 'now' : ''} style={{ height: 3 + level * 5 }} />)}
    </span>
  )
}

function Pick({ selected, title, sub, onPick, onPlay, playing, extra }) {
  return (
    <div className="pick">
      <button type="button" role="radio" aria-checked={selected} className="row" onClick={onPick}>
        <span className="row-icon"><Icon name={selected ? 'radio_button_checked' : 'radio_button_unchecked'} fill={selected} /></span>
        <span className="row-text">
          <span className="row-title">{title}</span>
          {sub && <span className="row-sub">{sub}</span>}
        </span>
      </button>
      {extra}
      {onPlay && <IconButton icon={playing ? 'stop' : 'play_arrow'} label={playing ? `Stop ${title}` : `Play ${title}`} onClick={onPlay} />}
    </div>
  )
}

export function Sounds({ go, setOpt }) {
  const { settings, setDefaults, files, player } = useContext(SoundContext)
  const { setPerson } = useContext(PortraitContext)
  const base = settings.defaults
  const now = effective(settings, files, '')
  const choose = (page) => { setOpt('soundFor', ''); go(page) }
  const custom = contacts.filter((c) => effective(settings, files, c.name).custom).length
  useStopOnLeave(player.stop)
  return (
    <>
      <TopBar title="Sounds and vibration" back="settings" go={go} />
      <div className="content">
        <h2 className="label">When someone calls</h2>
        <ButtonGroup label="Ring mode" choices={[['both', 'Both'], ['ring', 'Ring'], ['vibrate', 'Vibrate'], ['silent', 'Silent']]} value={base.mode} onChange={(mode) => setDefaults({ mode })} />
        <Section title="For everyone">
          <Row icon="music_note" title="Ringtone" sub={now.tone.name} trailing={<Icon name="chevron_right" />} onClick={() => choose('ringtones')} />
          <Row icon="vibration" title="Vibration" sub={now.vibration.name} trailing={<Icon name="chevron_right" />} onClick={() => choose('vibration')} />
          <SwitchRow icon="trending_up" title="Start quiet, get louder" checked={base.fade} onChange={(fade) => setDefaults({ fade })} />
        </Section>
        <Section title={`Per person · ${custom} changed`}>
          {contacts.map((c) => (
            <Row
              key={c.name}
              avatar={c.name}
              title={c.name}
              sub={effective(settings, files, c.name).custom ? summaryOf(settings, files, c.name) : 'Same as everyone'}
              onClick={() => { setPerson(c.name); go('contact-sound') }}
            />
          ))}
        </Section>
        <p className="footnote">Your phone’s silent and Do Not Disturb settings should always come first.</p>
      </div>
    </>
  )
}

export function ContactSound({ go, setOpt }) {
  const { settings, setPersonSound, resetPerson, files, player } = useContext(SoundContext)
  const { person, cards } = useContext(PortraitContext)
  const own = settings.people[person] ?? {}
  const now = effective(settings, files, person)
  const card = cards[person]
  const key = `person:${person}`
  const playing = player.playing?.key === key
  const choose = (page) => { setOpt('soundFor', person); go(page) }
  useStopOnLeave(player.stop)
  return (
    <>
      <TopBar title={`${firstName(person)}’s sound`} back="contact" go={go} />
      <div className="content">
        <div className="hero">
          <Avatar name={person} size={84} />
          <p>{summaryOf(settings, files, person)}</p>
        </div>
        <Section title="When they call">
          <Pick selected={!own.mode} title="Same as everyone" sub={MODES.find(([id]) => id === settings.defaults.mode)[1]} onPick={() => setPersonSound(person, { mode: '' })} />
          {MODES.map(([id, title, icon]) => (
            <Pick key={id} selected={own.mode === id} title={title} extra={<Icon name={icon} className="mode-icon" />} onPick={() => setPersonSound(person, { mode: id })} />
          ))}
        </Section>
        <Section>
          <Row icon="music_note" title="Ringtone" sub={`${own.ringtone ? '' : 'Same as everyone · '}${now.tone.name}`} trailing={<Icon name="chevron_right" />} onClick={() => choose('ringtones')} />
          <Row icon="vibration" title="Vibration" sub={`${own.vibration ? '' : 'Same as everyone · '}${now.vibration.name}`} trailing={<Icon name="chevron_right" />} onClick={() => choose('vibration')} />
        </Section>
        {card?.type === 'video' && card.sound && <Banner icon="movie">Their video’s sound plays instead of the ringtone.</Banner>}
        <div className="actions-row">
          <Button
            icon={playing ? 'stop' : 'play_arrow'}
            kind="filled"
            onClick={() => (playing ? player.stop() : player.play(key, { tone: now.rings && now.tone, melody: now.vibrates && now.vibration, fade: now.fade }))}
          >
            {playing ? 'Stop' : now.mode === 'silent' ? 'Silent' : 'Try it'}
          </Button>
          {now.custom && <Button icon="restart_alt" onClick={() => { player.stop(); resetPerson(person) }}>Reset</Button>}
        </div>
      </div>
    </>
  )
}

export function Ringtones({ go, opts }) {
  const { settings, setDefaults, setPersonSound, files, addFile, changeFile, removeFile, fileError, player } = useContext(SoundContext)
  const target = opts.soundFor
  const own = target ? settings.people[target]?.ringtone || '' : settings.defaults.ringtone
  const pick = (ringtone) => (target ? setPersonSound(target, { ringtone }) : setDefaults({ ringtone }))
  const input = useRef(null)
  const [problem, setProblem] = useState('')
  const chosen = files.find((f) => f.id === own)
  const toggle = (tone) => (player.playing?.key === tone.id ? player.stop() : player.play(tone.id, { tone }))
  useStopOnLeave(player.stop)

  const choose = (event) => {
    const file = event.target.files[0]
    event.target.value = ''
    if (!file) return
    if (!file.type.startsWith('audio/')) return setProblem('Choose an audio file.')
    if (file.size > 30 * 1024 * 1024) return setProblem('That file is over 30 MB.')
    setProblem('')
    pick(addFile(file))
  }

  const remove = (id) => {
    player.stop()
    removeFile(id)
    if (own === id) pick(target ? '' : TONES[0].id)
  }

  return (
    <>
      <TopBar title={target ? `Ringtone for ${firstName(target)}` : 'Ringtone'} back={target ? 'contact-sound' : 'sounds'} go={go} />
      <div className="content">
        {target && (
          <Section>
            <Pick selected={!own} title="Same as everyone" onPick={() => pick('')} />
          </Section>
        )}
        <Section title="Your sounds">
          {files.map((f) => (
            <Pick key={f.id} selected={own === f.id} title={f.name} sub="Stays on this device" onPick={() => pick(f.id)} playing={player.playing?.key === f.id} onPlay={() => toggle(f)} extra={<IconButton icon="delete" label={`Delete ${f.name}`} onClick={() => remove(f.id)} />} />
          ))}
          <Row icon="library_music" title="Add a sound file" sub="Song or recording from your device" onClick={() => input.current.click()} />
        </Section>
        <input ref={input} type="file" accept="audio/*" hidden onChange={choose} />
        {(problem || fileError) && <Banner icon="error" kind="warn">{problem || fileError}</Banner>}
        {chosen && (
          <label className="slider">
            <Icon name="line_start" />
            <input type="range" min="0" max="180" step="1" value={chosen.start} aria-label="Start the song at (seconds)" onChange={(e) => { player.stop(); changeFile(chosen.id, { start: Number(e.target.value) }) }} />
            <span>{Math.floor(chosen.start / 60)}:{String(chosen.start % 60).padStart(2, '0')}</span>
          </label>
        )}
        <Section title="Built in">
          {TONES.map((t) => (
            <Pick key={t.id} selected={own === t.id} title={t.name} onPick={() => pick(t.id)} playing={player.playing?.key === t.id} onPlay={() => toggle(t)} />
          ))}
        </Section>
      </div>
    </>
  )
}

export function Vibration({ go, opts, setOpt }) {
  const { settings, setDefaults, setPersonSound, player } = useContext(SoundContext)
  const target = opts.soundFor
  const own = target ? settings.people[target]?.vibration || '' : settings.defaults.vibration
  const pick = (vibration) => (target ? setPersonSound(target, { vibration }) : setDefaults({ vibration }))
  const edit = (id) => { setOpt('pattern', id); go('vibration-editor') }
  useStopOnLeave(player.stop)
  const row = (p) => (
    <Pick
      key={p.id}
      selected={own === p.id}
      title={p.name}
      sub={<Dots melody={p} step={player.playing?.key === p.id ? player.playing.step : -1} />}
      onPick={() => pick(p.id)}
      playing={player.playing?.key === p.id}
      onPlay={() => (player.playing?.key === p.id ? player.stop() : player.play(p.id, { melody: p }))}
      extra={<IconButton icon={p.builtIn ? 'content_copy' : 'edit'} label={p.builtIn ? `Copy ${p.name}` : `Edit ${p.name}`} onClick={() => edit(p.id)} />}
    />
  )
  return (
    <>
      <TopBar title={target ? `Vibration for ${firstName(target)}` : 'Vibration'} back={target ? 'contact-sound' : 'sounds'} go={go} />
      <div className="content">
        {target && (
          <Section>
            <Pick selected={!own} title="Same as everyone" onPick={() => pick('')} />
          </Section>
        )}
        <div className="stack"><Button icon="add" kind="filled" onClick={() => edit('')}>Make a vibration melody</Button></div>
        {settings.patterns.length > 0 && <Section title="Yours">{settings.patterns.map(row)}</Section>}
        <Section title="Built in">{allPatterns({ patterns: [] }).map(row)}</Section>
        <p className="footnote">On a computer you hear a buzz and see the phone shake.</p>
      </div>
    </>
  )
}

const SPEEDS = [[180, 'Slow'], [125, 'Medium'], [85, 'Fast']]
const blank = (length) => Array(length).fill(0)

export function VibrationEditor({ go, opts, setOpt }) {
  const { settings, savePattern, removePattern, setDefaults, setPersonSound, files, player } = useContext(SoundContext)
  const source = allPatterns(settings).find((p) => p.id === opts.pattern)
  const mine = source && !source.builtIn
  const [draft, setDraft] = useState(() => ({
    name: source ? (mine ? source.name : `${source.name} copy`) : `Melody ${settings.patterns.length + 1}`,
    stepMs: source?.stepMs ?? 125,
    steps: source ? [...source.steps] : blank(16),
  }))
  const [brush, setBrush] = useState(3)
  const [recording, setRecording] = useState(false)
  const [message, setMessage] = useState('')
  const painting = useRef(null)
  const take = useRef(null)
  const playing = player.playing?.key === 'draft'
  useStopOnLeave(player.stop)
  useEffect(() => () => clearTimeout(take.current?.timer), [])

  const change = (patch) => { player.stop(); setDraft((d) => ({ ...d, ...patch })) }
  const paint = (i, level) => setDraft((d) => ({ ...d, steps: d.steps.map((v, j) => (j === i ? level : v)) }))
  const resize = (length) => change({ steps: blank(length).map((_, i) => draft.steps[i] ?? 0) })

  // Tap and hold the pad to play the rhythm; presses become strong steps.
  const press = () => {
    if (!take.current) {
      player.stop()
      const length = draft.steps.length
      take.current = { start: performance.now(), spans: [], down: null }
      take.current.timer = setTimeout(() => {
        const { start, spans, down } = take.current
        const all = down === null ? spans : [...spans, [down, performance.now() - start]]
        const steps = blank(length).map((_, i) => {
          const from = i * draft.stepMs
          const covered = all.reduce((sum, [a, b]) => sum + Math.max(0, Math.min(b, from + draft.stepMs) - Math.max(a, from)), 0)
          return covered > draft.stepMs * 0.25 ? brush || 3 : 0
        })
        take.current = null
        setRecording(false)
        setDraft((d) => ({ ...d, steps }))
      }, length * draft.stepMs)
      setRecording(true)
    }
    take.current.down = performance.now() - take.current.start
    buzz(brush || 3, 160)
    navigator.vibrate?.(2000)
  }
  const lift = () => {
    navigator.vibrate?.(0)
    const t = take.current
    if (!t || t.down === null) return
    const end = performance.now() - t.start
    // A quick tap still counts as one step.
    t.spans.push([t.down, Math.max(end, t.down + draft.stepMs * 0.6)])
    t.down = null
  }

  const follow = async () => {
    const tone = effective(settings, files, opts.soundFor).tone
    try {
      change({ steps: await patternFromTone(tone, draft.stepMs, 32) })
      setMessage(`Made from “${tone.name}”.`)
    } catch {
      setMessage('That sound could not be read.')
    }
  }

  const save = () => {
    player.stop()
    const id = savePattern({ ...draft, name: draft.name.trim() || 'My melody', id: mine ? source.id : undefined })
    if (opts.soundFor) setPersonSound(opts.soundFor, { vibration: id })
    else setDefaults({ vibration: id })
    setOpt('pattern', id)
    go('vibration')
  }

  return (
    <>
      <TopBar title="Vibration melody" back="vibration" go={go} />
      <div className="content">
        <input className="note-input" aria-label="Melody name" value={draft.name} onChange={(e) => setDraft({ ...draft, name: e.target.value })} />
        <div
          className="steps"
          onPointerUp={() => { painting.current = null }}
          onPointerLeave={() => { painting.current = null }}
          onPointerMove={(e) => {
            if (painting.current === null) return
            const cell = document.elementFromPoint(e.clientX, e.clientY)?.closest('[data-step]')
            if (cell && e.currentTarget.contains(cell)) paint(Number(cell.dataset.step), painting.current)
          }}
        >
          {draft.steps.map((level, i) => (
            <button
              key={i}
              type="button"
              data-step={i}
              aria-label={`Step ${i + 1}, strength ${level} of 3`}
              className={`level-${level}${playing && player.playing.step === i ? ' now' : ''}`}
              onPointerDown={(e) => {
                // Touch captures the pointer by default; release it so dragging reaches other steps.
                if (e.currentTarget.hasPointerCapture(e.pointerId)) e.currentTarget.releasePointerCapture(e.pointerId)
                painting.current = level === brush ? 0 : brush
                paint(i, painting.current)
              }}
              onClick={(e) => e.detail === 0 && paint(i, (level + 1) % 4)}
            >
              <i />
            </button>
          ))}
        </div>
        <h2 className="label">Strength to draw with</h2>
        <ButtonGroup label="Strength" choices={[[1, 'Soft'], [2, 'Medium'], [3, 'Strong']]} value={brush} onChange={setBrush} />
        <button
          type="button"
          className={recording ? 'tap-pad recording' : 'tap-pad'}
          onPointerDown={(e) => { e.currentTarget.setPointerCapture(e.pointerId); press() }}
          onPointerUp={lift}
          onPointerCancel={lift}
          onKeyDown={(e) => { if (e.key === ' ' && !e.repeat) press() }}
          onKeyUp={(e) => { if (e.key === ' ') lift() }}
        >
          <Icon name="touch_app" size={32} />
          {recording ? 'Recording… keep tapping' : 'Tap your rhythm here'}
        </button>
        <h2 className="label">Speed</h2>
        <ButtonGroup label="Speed" choices={SPEEDS} value={draft.stepMs} onChange={(stepMs) => change({ stepMs })} />
        <h2 className="label">Length</h2>
        <ButtonGroup label="Length" choices={[[16, 'Short'], [32, 'Long']]} value={draft.steps.length} onChange={resize} />
        <div className="actions-row">
          <Button icon="graphic_eq" onClick={follow}>Follow ringtone</Button>
          <Button icon="backspace" onClick={() => change({ steps: blank(draft.steps.length) })}>Clear</Button>
        </div>
        {message && <p className="footnote" role="status">{message}</p>}
        <div className="actions-row">
          <Button icon={playing ? 'stop' : 'play_arrow'} onClick={() => (playing ? player.stop() : player.play('draft', { melody: draft }))}>{playing ? 'Stop' : 'Play'}</Button>
          <Button icon="check" kind="filled" onClick={save}>Save and use</Button>
        </div>
        {mine && <div className="stack"><Button icon="delete" onClick={() => { player.stop(); removePattern(source.id); go('vibration') }}>Delete melody</Button></div>}
      </div>
    </>
  )
}
