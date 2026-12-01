import { useContext, useRef, useState } from 'react'
import { cardFor, Portrait, PortraitContext } from '../portraits.jsx'
import { effective, SoundContext, summaryOf } from '../sound.js'
import { Avatar, Banner, Bubbles, Button, Icon, IconButton, Loading, Row, Section } from '../ui.jsx'
import { callFor, CALLS, clock, speaker, useCall } from '../calls.js'
import { usePlaces } from '../consent.js'
import { CallerPlace, ConsentCard, useRecording } from '../whereabouts.jsx'
import { NextSteps, Note } from './notes.jsx'

function Swipe({ go }) {
  const [x, setX] = useState(0)
  const start = useRef(null)
  const limit = 118
  const release = () => {
    start.current = null
    if (x > limit * 0.7) go('incall')
    else if (x < -limit * 0.7) go('ended')
    setX(0)
  }
  return (
    <div className="swipe">
      <span className="swipe-hint decline"><Icon name="call_end" fill /> Decline</span>
      <button
        type="button"
        className="knob"
        aria-label="Swipe right to answer, left to decline. Enter answers."
        style={{ transform: `translateX(${x}px)` }}
        onPointerDown={(e) => {
          start.current = e.clientX - x
          e.currentTarget.setPointerCapture(e.pointerId)
        }}
        onPointerMove={(e) => {
          if (start.current === null) return
          // The phone may be drawn scaled down, so convert screen pixels back.
          const box = e.currentTarget.parentElement
          const scale = box.getBoundingClientRect().width / box.offsetWidth
          setX(Math.max(-limit, Math.min(limit, (e.clientX - start.current) / scale)))
        }}
        onPointerUp={release}
        onPointerCancel={release}
        onClick={(e) => e.detail === 0 && go('incall')}
      >
        <Icon name="call" fill />
      </button>
      <span className="swipe-hint answer">Answer <Icon name="call" fill /></span>
    </div>
  )
}

// Browsers only play sound after a click, so the mockup rings on request.
function RingPreview({ name }) {
  const { settings, files, player } = useContext(SoundContext)
  const { cards } = useContext(PortraitContext)
  const now = effective(settings, files, name)
  const videoSound = cards[name]?.type === 'video' && cards[name].sound
  const key = `ring:${name}`
  const playing = player.playing?.key === key
  const ring = () => player.play(key, { tone: now.rings && !videoSound && now.tone, melody: now.vibrates && now.vibration, fade: now.fade })
  return (
    <div className="ring-chip">
      <button type="button" onClick={() => (playing ? player.stop() : ring())}>
        <Icon name={playing ? 'stop' : now.mode === 'silent' ? 'notifications_off' : 'play_arrow'} fill />
        {playing ? 'Stop' : summaryOf(settings, files, name)}
      </button>
    </div>
  )
}

function AnswerControls({ go, style, name }) {
  return (
    <div className="answer-area">
      <RingPreview name={name} />
      <div className="actions-row">
        <Button icon="support_agent" onClick={() => go('screening')}>Screen</Button>
        <Button icon="voicemail" onClick={() => go('message')}>Take message</Button>
        <Button icon="chat" onClick={() => go('ended')}>Reply</Button>
      </div>
      {style === 'tap' ? (
        <div className="tap-answer">
          <Button icon="call_end" kind="end" onClick={() => go('ended')}>Decline</Button>
          <Button icon="call" kind="call" onClick={() => go('incall')}>Answer</Button>
        </div>
      ) : <Swipe go={go} />}
    </div>
  )
}

export function Incoming({ go, opts }) {
  return (
    <div className="call-screen">
      <div className="caller">
        <p>Incoming call · SIM 1</p>
        <h3>(707) 555-0190</h3>
        <p>Not in your contacts · Caller verified by carrier</p>
        <CallerPlace name="(707) 555-0190" />
        <Avatar name="(707) 555-0190" size={168} />
      </div>
      <AnswerControls go={go} style={opts.answer} name="(707) 555-0190" />
    </div>
  )
}

export function IncomingCard({ go, opts }) {
  const { person, cards } = useContext(PortraitContext)
  const card = cardFor(cards, person)
  const typo = card.type === 'type'
  // The portrait itself is drawn full screen by the phone frame.
  return (
    <div className={`call-screen card font-${card.font} pos-${card.textPos}${typo ? ' typo' : ''}`}>
      <div className="caller">
        <h3>{typo ? person : person.split(' ')[0]}</h3>
        <p>Mobile · Incoming call</p>
        <CallerPlace name={person} />
      </div>
      <AnswerControls go={go} style={opts.answer} name={person} />
    </div>
  )
}

const SCREEN_REPLIES = ['Who is this?', 'Is it urgent?', 'I’ll call you back', 'Please leave a message']

export function Screening({ go }) {
  const [lines, setLines] = useState([
    { who: 'me', text: 'Hi, this call is being screened and transcribed. Who’s calling, and why?' },
    { who: 'them', text: 'I’m outside with a delivery, where should I leave it?' },
  ])
  return (
    <div className="call-screen">
      <header className="screen-head">
        <Avatar name="(707) 555-0190" />
        <div>
          <b>(707) 555-0190</b>
          <span><Icon name="support_agent" size={16} /> Screening · 0:14</span>
        </div>
      </header>
      <div className="content">
        <Bubbles lines={lines} />
        <Loading label="Listening" />
      </div>
      <div className="chips wrap">
        {SCREEN_REPLIES.map((reply) => (
          <button key={reply} type="button" className="chip" onClick={() => setLines([...lines, { who: 'me', text: reply }])}>{reply}</button>
        ))}
        <button type="button" className="chip" onClick={() => go('blocking')}>Report spam</button>
      </div>
      <div className="tap-answer">
        <Button icon="call_end" kind="end" onClick={() => go('ended')}>Hang up</Button>
        <Button icon="call" kind="call" onClick={() => go('incall')}>Answer</Button>
      </div>
    </div>
  )
}

function Toggle({ icon, label, on, onClick, disabled }) {
  return (
    <button type="button" aria-pressed={on} aria-disabled={disabled || undefined} className={`control ${on ? 'on' : ''}`} onClick={disabled ? undefined : onClick}>
      <span><Icon name={icon} fill={on} /></span>
      {label}
    </button>
  )
}

function CallHeader({ name, status }) {
  return (
    <div className="caller">
      <p>{status}</p>
      <h3>{name}</h3>
      <Avatar name={name} size={140} />
    </div>
  )
}

export function InCall({ go, opts }) {
  const { person, cards } = useContext(PortraitContext)
  const notes = useCall(callFor(person).id)
  const card = cardFor(cards, person)
  const [on, setOn] = useState({})
  const flip = (key) => setOn({ ...on, [key]: !on[key] })
  const rec = useRecording(person)
  const hasNotes = CALLS.some((c) => c.name === person)
  const onRecord = (record) => { if (hasNotes) notes.change({ record }) }
  const blocked = rec.decision.action === 'off' || !rec.consented
  const asking = !rec.consented && rec.decision.action !== 'off' && rec.state.answer !== 'declined'
  const end = () => {
    if (rec.decision.action === 'quiet' && rec.recording) onRecord(rec.snapshot('Recorded with no notice (both ends listed one-party)'))
    rec.end()
    go('ended')
  }
  return (
    <>
    {card.during && <Portrait card={card} className="backdrop" />}
    <div className={asking ? 'call-screen asking' : 'call-screen'}>
      <CallHeader name={person} status="02:41 · SIM 1" />
      <ConsentCard rec={rec} onRecord={onRecord} go={go} />
      {rec.recording && (
        <button type="button" className="live-peek" onClick={() => go('transcript')}>
          <Icon name="notes" />
          <span>“Can we start at three thirty?”</span>
          <Icon name="chevron_right" />
        </button>
      )}
      <div className={`controls ${opts.incall}`}>
        <Toggle icon="dialpad" label="Keypad" onClick={() => go('incall-keypad')} />
        <Toggle icon={on.mute ? 'mic_off' : 'mic'} label="Mute" on={on.mute} onClick={() => flip('mute')} />
        <Toggle icon="volume_up" label="Speaker" on={on.speaker} onClick={() => flip('speaker')} />
        <Toggle icon="radio_button_checked" label="Record" on={rec.recording} disabled={blocked} onClick={() => rec.update({ stopped: rec.recording })} />
        <Toggle icon="pause" label="Hold" on={on.hold} onClick={() => flip('hold')} />
        <Toggle icon="add_call" label="Add call" onClick={() => go('multi')} />
        <Toggle icon="keyboard" label="Type to speak" onClick={() => go('transcript')} />
        <Toggle icon="sticky_note_2" label="Note" on={on.note} onClick={() => flip('note')} />
      </div>
      {on.note && <input className="note-input" aria-label="Call note" placeholder="Type a note about this call" value={notes.call.note} onChange={(e) => notes.change({ note: e.target.value })} />}
      <Button icon="call_end" kind="end wide" onClick={end}>End call</Button>
    </div>
    </>
  )
}

export function InCallKeypad({ go }) {
  const [tones, setTones] = useState('')
  const rec = useRecording(useContext(PortraitContext).person)
  const end = () => { rec.end(); go('ended') }
  return (
    <div className="call-screen">
      <div className="caller compact">
        <p>02:58</p>
        <h3>{tones || 'Ada Okafor'}</h3>
      </div>
      <div className="keys tonal">
        {['1', '2', '3', '4', '5', '6', '7', '8', '9', '*', '0', '#'].map((k) => (
          <button key={k} type="button" onClick={() => setTones(tones + k)}><b>{k}</b></button>
        ))}
      </div>
      <div className="sheet">
        <h2>Audio output</h2>
        <Row icon="phone_in_talk" title="Phone" trailing={<Icon name="check" />} />
        <Row icon="volume_up" title="Speaker" />
        <Row icon="bluetooth" title="Car audio" sub="Bluetooth" />
      </div>
      <div className="tap-answer">
        <Button icon="expand_more" onClick={() => go('incall')}>Hide</Button>
        <Button icon="call_end" kind="end" onClick={end}>End call</Button>
      </div>
    </div>
  )
}

export function Transcript({ go }) {
  const { person } = useContext(PortraitContext)
  const { call } = useCall(callFor(person).id)
  const [added, setAdded] = useState([])
  const [draft, setDraft] = useState('')
  const rec = useRecording(person)
  const end = () => { rec.end(); go('ended') }
  const speak = (e) => {
    e.preventDefault()
    if (!draft.trim()) return
    setAdded([...added, { who: 'me', at: 200 + added.length * 6, text: draft.trim() }])
    setDraft('')
  }
  const lines = [...call.lines.filter((l) => l.at < 200), ...added]
  return (
    <div className="call-screen">
      <header className="screen-head">
        <IconButton icon="arrow_back" label="Back to call" onClick={() => go('incall')} />
        <div>
          <b>{call.name}</b>
          <span>{rec.recording ? <><i className="dot" /> Recording · 03:20</> : 'Not recording'}</span>
        </div>
        <IconButton icon="call_end" label="End call" className="end" onClick={end} />
      </header>
      <div className="content">
        {rec.recording
          ? <Bubbles lines={lines.map((l) => ({ ...l, label: `${speaker(call, l.who)} · ${clock(l.at)}` }))} />
          : (
            <>
              <Banner icon="mic_off">No transcript while recording is off.</Banner>
              <Button icon="arrow_back" onClick={() => go('incall')}>Check recording on the call screen</Button>
              <Bubbles lines={added} />
            </>
          )}
      </div>
      <form className="speak-bar" onSubmit={speak}>
        <input aria-label="Type to speak" placeholder="Type to speak into the call" value={draft} onChange={(e) => setDraft(e.target.value)} />
        <button type="submit" aria-label="Speak"><Icon name="record_voice_over" fill /></button>
      </form>
    </div>
  )
}

export function Multi({ go }) {
  const [merged, setMerged] = useState(false)
  return (
    <div className="call-screen">
      <CallHeader name={merged ? 'Conference call' : 'Ben Alvarez'} status={merged ? '00:12' : <><Loading label="Calling" /> Calling…</>} />
      <Section title={merged ? 'In this call' : 'On hold'}>
        <Row avatar="Ada Okafor" title="Ada Okafor" sub={merged ? 'Connected' : 'On hold · 03:41'} />
        {merged && <Row avatar="Ben Alvarez" title="Ben Alvarez" sub="Connected" />}
      </Section>
      <div className="actions-row">
        <Button icon="swap_calls">Swap</Button>
        <Button icon="call_merge" kind="filled" onClick={() => setMerged(!merged)}>{merged ? 'Split' : 'Merge'}</Button>
        <Button icon="dialpad" onClick={() => go('incall-keypad')}>Keypad</Button>
      </div>
      <Button icon="call_end" kind="end wide" onClick={() => go('ended')}>End call</Button>
    </div>
  )
}

export function Ended({ go, setOpt }) {
  const { person } = useContext(PortraitContext)
  const { call, change } = useCall(callFor(person).id)
  const open = () => { setOpt('call', call.id); go('recording') }
  const { live } = usePlaces()
  if (live.ended?.name === person && !live.ended.recorded) {
    return (
      <div className="content">
        <div className="hero">
          <Avatar name={person} size={84} />
          <h3>Call ended</h3>
          <p>{person}</p>
        </div>
        <Banner icon="mic_off">This call was not recorded, so there is no transcript or summary.</Banner>
        <div className="actions-row">
          <Button icon="gavel" onClick={() => go('compliance')}>Recording rules</Button>
          <Button icon="check" kind="filled" onClick={() => go('home')}>Done</Button>
        </div>
      </div>
    )
  }
  return (
    <div className="content call-notes">
      <div className="hero">
        <Avatar name={call.name} size={84} />
        <h3>Call ended</h3>
        <p>{call.name} · {clock(call.seconds)}</p>
      </div>
      <Banner icon="auto_awesome">Summary made on this phone</Banner>
      <Section title="What was said">
        {call.summary.map((t, i) => <Row key={i} icon="chat_bubble" title={t} />)}
      </Section>
      <NextSteps call={call} change={change} />
      <Section title="Your notes"><Note call={call} change={change} /></Section>
      <div className="actions-row">
        <Button icon="description" onClick={open}>Call notes</Button>
        <Button icon="delete" onClick={() => go('home')}>Discard</Button>
        <Button icon="check" kind="filled" onClick={() => go('home')}>Done</Button>
      </div>
    </div>
  )
}

export function Notifications({ go }) {
  return (
    <div className="shade">
      <p className="clock">2:14</p>
      <div className="notification">
        <Row avatar="Ada Okafor" title="Ada Okafor" sub="Incoming call" onClick={() => go('incoming-card')} />
        <div className="actions-row">
          <Button icon="call_end" kind="end" onClick={() => go('ended')}>Decline</Button>
          <Button icon="support_agent" onClick={() => go('screening')}>Screen</Button>
          <Button icon="call" kind="call" onClick={() => go('incall')}>Answer</Button>
        </div>
      </div>
      <div className="notification">
        <Row icon="support_agent" title="Screening (707) 555-0190" sub="“I’m outside with a delivery…”" onClick={() => go('screening')} />
      </div>
      <div className="notification">
        <Row icon="voicemail" title="New message from Clinic Front Desk" sub="0:38 · “Calling to confirm your visit…”" onClick={() => go('message')} />
      </div>
      <div className="notification">
        <Row icon="block" title="2 spam calls blocked" sub="Today" onClick={() => go('blocking')} />
      </div>
    </div>
  )
}
