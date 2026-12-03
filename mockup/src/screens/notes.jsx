import { useEffect, useRef, useState } from 'react'
import { Avatar, Button, Icon, IconButton, Row, Section, TopBar, Wavy } from '../ui.jsx'
import { asText, clock, speaker, useCall } from '../calls.js'
import { WhereAndConsent } from '../whereabouts.jsx'

// Show where the search words appear.
export function Found({ text, query }) {
  if (!query) return text
  const parts = []
  const lower = text.toLowerCase()
  const find = query.toLowerCase()
  let from = 0
  for (let at = lower.indexOf(find); at >= 0; at = lower.indexOf(find, from)) {
    parts.push(text.slice(from, at), <mark key={at}>{text.slice(at, at + find.length)}</mark>)
    from = at + find.length
  }
  parts.push(text.slice(from))
  return parts
}

export function NextSteps({ call, change, editing, query }) {
  const [draft, setDraft] = useState('')
  const [calendar, setCalendar] = useState('')
  const set = (i, patch) => change({ steps: call.steps.map((s, j) => (j === i ? { ...s, ...patch } : s)) })
  const add = (event) => {
    event.preventDefault()
    if (!draft.trim()) return
    change({ steps: [...call.steps, { text: draft.trim(), done: false }] })
    setDraft('')
  }
  const left = call.steps.filter((s) => !s.done).length
  return (
    <section className="section">
      <h2>Next steps · {left ? `${left} to do` : 'all done'}</h2>
      <div className="group">
        {call.steps.map((step, i) => (
          <div key={i} className={step.done ? 'step done' : 'step'}>
            <button type="button" role="checkbox" aria-checked={step.done} aria-label={step.text} onClick={() => set(i, { done: !step.done })}>
              <Icon name={step.done ? 'check_circle' : 'radio_button_unchecked'} fill={step.done} />
            </button>
            {editing
              ? <input aria-label={`Next step ${i + 1}`} value={step.text} onChange={(e) => set(i, { text: e.target.value })} />
              : <span><Found text={step.text} query={query} /></span>}
            {editing
              ? <IconButton icon="close" label="Remove step" onClick={() => change({ steps: call.steps.filter((_, j) => j !== i) })} />
              : <IconButton icon="event" label="Add to calendar" onClick={() => setCalendar(step.text)} />}
          </div>
        ))}
        <form className="step add" onSubmit={add}>
          <Icon name="add" />
          <input aria-label="Add a next step" placeholder="Add a next step" value={draft} onChange={(e) => setDraft(e.target.value)} />
          {draft.trim() && <button type="submit" aria-label="Add step"><Icon name="check" /></button>}
        </form>
      </div>
      {calendar && <p className="footnote" role="status">On the phone, “{calendar}” would open in your calendar.</p>}
    </section>
  )
}

export function Note({ call, change }) {
  return (
    <textarea
      className="note-area"
      aria-label="Your notes"
      placeholder="Your notes. Saved as you type."
      value={call.note}
      onChange={(e) => change({ note: e.target.value })}
    />
  )
}

const SPEEDS = [1, 1.5, 2]

export function CallNotes({ go, opts }) {
  const { call, change, revert, edited } = useCall(opts.call)
  const [at, setAt] = useState(0)
  const [playing, setPlaying] = useState(false)
  const [speed, setSpeed] = useState(1)
  const [query, setQuery] = useState('')
  const [editing, setEditing] = useState(false)
  const [mark, setMark] = useState(null)
  const [shared, setShared] = useState('')
  const scroller = useRef(null)
  const jump = useRef(null)

  useEffect(() => {
    setAt(0)
    setPlaying(false)
    setQuery('')
    setShared('')
  }, [call.id])

  useEffect(() => {
    if (!playing) return undefined
    const timer = setInterval(() => setAt((t) => Math.min(call.seconds, t + 0.25 * speed)), 250)
    return () => clearInterval(timer)
  }, [playing, speed, call.seconds])

  useEffect(() => {
    if (at >= call.seconds) setPlaying(false)
  }, [at, call.seconds])

  const current = call.lines.reduce((found, l, i) => (l.at <= at ? i : found), -1)
  const find = query.trim().toLowerCase()
  const has = (text) => text.toLowerCase().includes(find)
  const lines = call.lines.map((l, i) => ({ ...l, i })).filter((l) => !find || has(l.text))
  const elsewhere = find
    ? [...call.summary, ...call.steps.map((s) => s.text), call.note, ...call.marks.map((m) => m.text)].filter(has).length
    : 0

  // Scroll only the page inside the phone, never the workbench around it.
  const reveal = (selector) => {
    const box = scroller.current
    const target = box?.querySelector(selector)
    if (!target) return
    const scale = box.getBoundingClientRect().height / box.offsetHeight
    const header = box.querySelector('.notes-bar')?.offsetHeight ?? 0
    box.scrollTop += (target.getBoundingClientRect().top - box.getBoundingClientRect().top) / scale - header - 12
  }
  useEffect(() => {
    if (jump.current !== null && !find) {
      reveal(`[data-line="${jump.current}"]`)
      jump.current = null
    }
  })

  // Choosing a line plays from there; from search results it also returns to the full transcript.
  const playFrom = (l) => {
    setAt(l.at)
    setPlaying(true)
    if (find) {
      jump.current = l.i
      setQuery('')
    }
  }
  const toggleHighlight = (i) => change({
    highlights: call.highlights.includes(i) ? call.highlights.filter((n) => n !== i) : [...call.highlights, i].sort((a, b) => a - b),
  })
  const saveMark = (event) => {
    event.preventDefault()
    if (mark.text.trim()) change({ marks: [...call.marks, { at: mark.at, text: mark.text.trim() }].sort((a, b) => a.at - b.at) })
    setMark(null)
  }
  const share = async () => {
    try {
      await navigator.clipboard.writeText(asText(call))
      setShared('Copied the notes and transcript.')
    } catch {
      setShared('Copy was blocked. Select the text below.')
    }
  }

  return (
    <>
      <TopBar title="Call notes" back="recordings" go={go}>
        <IconButton icon="download" label="Save recording to Downloads" onClick={() => setShared('Saved to Downloads/SmartDialer/')} />
        <IconButton icon={editing ? 'check' : 'edit'} label={editing ? 'Finish editing' : 'Edit'} onClick={() => setEditing(!editing)} />
        <IconButton icon="ios_share" label="Copy notes and transcript" onClick={share} />
      </TopBar>
      <div className="content call-notes" ref={scroller}>
        <div className="notes-bar">
          <div className="player">
            <button type="button" aria-label={playing ? 'Pause' : 'Play'} onClick={() => { if (at >= call.seconds) setAt(0); setPlaying(!playing) }}>
              <Icon name={playing ? 'pause' : 'play_arrow'} fill />
            </button>
            <div className="seek">
              <Wavy playing={playing} progress={at / call.seconds} />
              {call.marks.map((m) => <i key={`${m.at}-${m.text}`} style={{ left: `${(m.at / call.seconds) * 100}%` }} />)}
              <input type="range" min="0" max={call.seconds} value={Math.round(at)} aria-label="Position in the recording" onChange={(e) => setAt(Number(e.target.value))} />
              <span>{clock(at)}</span><span>{clock(call.seconds)}</span>
            </div>
          </div>
          <div className="player-tools">
            <IconButton icon="replay_10" label="Back 10 seconds" onClick={() => setAt(Math.max(0, at - 10))} />
            <IconButton icon="forward_10" label="Forward 10 seconds" onClick={() => setAt(Math.min(call.seconds, at + 10))} />
            <button type="button" className="chip" aria-label="Playback speed" onClick={() => setSpeed(SPEEDS[(SPEEDS.indexOf(speed) + 1) % SPEEDS.length])}>{speed}×</button>
            <button type="button" className="chip" onClick={() => setMark({ at: Math.round(at), text: '' })}>
              <Icon name="add_comment" size={18} /> Note at {clock(at)}
            </button>
          </div>
          {mark && (
            <form className="mark-form" onSubmit={saveMark}>
              <input autoFocus aria-label={`Note at ${clock(mark.at)}`} placeholder={`Note at ${clock(mark.at)}`} value={mark.text} onChange={(e) => setMark({ ...mark, text: e.target.value })} />
              <button type="submit" aria-label="Save note"><Icon name="check" /></button>
            </form>
          )}
          <div className="search-bar flat">
            <Icon name="search" />
            <input aria-label="Search this call" placeholder="Search this call" value={query} onChange={(e) => setQuery(e.target.value)} />
            {query && <IconButton icon="close" label="Clear search" onClick={() => setQuery('')} />}
          </div>
          {find && <p className="matches-count" role="status">{lines.length} in the transcript · {elsewhere} in notes</p>}
        </div>

        <div className="notes-columns">
          <div>
            <Section>
              <Row avatar={call.name} title={call.name} sub={`${call.when} · ${clock(call.seconds)} · both sides`} onClick={() => go('contact')} />
            </Section>

            <section className="section">
              <h2>Summary</h2>
              <ul className="summary">
                {call.summary.map((text, i) => (
                  <li key={i}>
                    {editing
                      ? <input aria-label={`Summary point ${i + 1}`} value={text} onChange={(e) => change({ summary: call.summary.map((t, j) => (j === i ? e.target.value : t)) })} />
                      : <span><Found text={text} query={find && query.trim()} /></span>}
                    {editing && <IconButton icon="close" label="Remove point" onClick={() => change({ summary: call.summary.filter((_, j) => j !== i) })} />}
                  </li>
                ))}
              </ul>
              {editing && <button type="button" className="chip" onClick={() => change({ summary: [...call.summary, ''] })}><Icon name="add" size={18} /> Add point</button>}
              <p className="made"><Icon name="auto_awesome" size={16} /> Written offline by Gemma 4 E2B · triaged by Jev-Style-2B.</p>
            </section>

            <NextSteps call={call} change={change} editing={editing} query={find && query.trim()} />

            <section className="section">
              <h2>Your notes</h2>
              <Note call={call} change={change} />
              {call.marks.length + call.highlights.length > 0 && (
                <div className="group moments">
                  {call.marks.map((m, i) => (
                    <div key={`m${i}`} className="moment">
                      <button type="button" onClick={() => { setAt(m.at); setPlaying(true) }}>
                        <time>{clock(m.at)}</time><span><Found text={m.text} query={find && query.trim()} /></span>
                      </button>
                      <IconButton icon="close" label="Delete note" onClick={() => change({ marks: call.marks.filter((_, j) => j !== i) })} />
                    </div>
                  ))}
                  {call.highlights.map((i) => (
                    <div key={`h${i}`} className="moment quote-line">
                      <button type="button" onClick={() => { playFrom({ ...call.lines[i], i }); if (!find) reveal(`[data-line="${i}"]`) }}>
                        <time>{clock(call.lines[i].at)}</time><span>“{call.lines[i].text}”</span>
                      </button>
                      <IconButton icon="star" fill label="Remove highlight" onClick={() => toggleHighlight(i)} />
                    </div>
                  ))}
                </div>
              )}
            </section>
            <WhereAndConsent call={call} change={change} />
          </div>

          <section className="section transcript">
            <h2>Transcript{edited ? ' · edited' : ''}</h2>
            <ol>
              {lines.map((l) => (
                <li key={l.i} data-line={l.i} className={`${l.who}${l.i === current ? ' now' : ''}${call.highlights.includes(l.i) ? ' marked' : ''}`}>
                  <button type="button" className="when" aria-label={`Play from ${clock(l.at)}`} onClick={() => playFrom(l)}>{clock(l.at)}</button>
                  <div>
                    <b>{speaker(call, l.who)}{l.fixed ? ' · corrected' : ''}</b>
                    {editing
                      ? <textarea aria-label={`Line at ${clock(l.at)}`} value={l.text} onChange={(e) => change({ fixes: { ...call.fixes, [l.i]: e.target.value } })} />
                      : <button type="button" className="said" onClick={() => playFrom(l)}><Found text={l.text} query={find && query.trim()} /></button>}
                  </div>
                  <IconButton icon="star" fill={call.highlights.includes(l.i)} label={call.highlights.includes(l.i) ? 'Remove highlight' : 'Highlight line'} onClick={() => toggleHighlight(l.i)} />
                </li>
              ))}
            </ol>
            {find && lines.length === 0 && <p className="footnote">Nothing in the transcript matches.</p>}
          </section>
        </div>

        {editing && edited && <div className="stack"><Button icon="undo" onClick={() => revert(['summary', 'fixes'])}>Restore the original summary and transcript</Button></div>}
        {shared && <p className="footnote" role="status">{shared}</p>}
        {shared.startsWith('Copy was') && <textarea className="note-area" readOnly value={asText(call)} />}
      </div>
    </>
  )
}
