import { useContext, useState } from 'react'
import { CALLS, CallsContext, clock, merged } from '../calls.js'
import { Found } from './notes.jsx'
import { usePlaces } from '../consent.js'
import { Avatar, Button, Chip, Icon, IconButton, Player, Row, Section, TopBar } from '../ui.jsx'
import { messages } from '../data.js'

const KIND_FILTERS = ['All', 'Voicemail', 'Recordings', 'Taken here', 'Screened']
const BUILTIN_LABELS = ['Urgent', 'Follow-up', 'Appointment', 'Finance', 'Health', 'Delivery', 'Personal', 'Spam', 'FYI']
const MAX_CUSTOM_LABELS = 6

export function Inbox({ go, setOpt }) {
  const { edits } = useContext(CallsContext)
  const { tagging } = usePlaces().settings
  const [query, setQuery] = useState('')
  const [kind, setKind] = useState('All')
  const [label, setLabel] = useState('All labels')
  const [customLabels, setCustomLabels] = useState(['Work', 'VIP'])
  const [addingLabel, setAddingLabel] = useState(false)
  const [newLabel, setNewLabel] = useState('')

  const find = query.trim().toLowerCase()
  const recordings = CALLS.map((c) => merged(c, edits[c.id]))
  const showMessages = kind === 'All' || kind === 'Voicemail' || kind === 'Taken here' || kind === 'Screened'
  const showRecordings = kind === 'All' || kind === 'Recordings'

  const filteredMessages = showMessages
    ? messages.filter((m) => {
        if (kind !== 'All' && m.kind !== kind) return false
        if (label !== 'All labels' && m.label !== label) return false
        if (!find) return true
        return m.name.toLowerCase().includes(find) || m.text.toLowerCase().includes(find) || m.label.toLowerCase().includes(find)
      })
    : []

  const filteredRecordings = showRecordings
    ? recordings.map((call) => {
        const texts = [call.name, ...call.summary, ...call.steps.map((s) => s.text), call.note,
          ...call.marks.map((m) => m.text), ...call.lines.map((l) => l.text),
          ...(tagging ? [...call.tags, call.record?.placeName ?? ''] : [])]
        const hit = find ? texts.find((t) => t.toLowerCase().includes(find)) : null
        return { call, hit, label: call.id === 'ada' ? 'Follow-up' : 'Work' }
      }).filter(({ hit, label: rLabel }) => {
        if (label !== 'All labels' && rLabel !== label) return false
        return !find || hit
      })
    : []

  const addCustomLabel = (e) => {
    e.preventDefault()
    const clean = newLabel.trim()
    if (!clean || customLabels.length >= MAX_CUSTOM_LABELS || customLabels.includes(clean)) return
    setCustomLabels([...customLabels, clean])
    setNewLabel('')
    setAddingLabel(false)
  }

  return (
    <>
      <TopBar title="Voicemail & Calls" go={go} large>
        <IconButton icon="mic" label="Recording settings" onClick={() => go('recording-settings')} />
        <IconButton icon="settings" label="Greetings" onClick={() => go('greetings')} />
      </TopBar>
      <div className="content">
        <div className="search-bar flat">
          <Icon name="search" />
          <input aria-label="Search voicemails, recordings, and notes" placeholder="Search voicemails, recordings, and notes" value={query} onChange={(e) => setQuery(e.target.value)} />
          {query && <IconButton icon="close" label="Clear search" onClick={() => setQuery('')} />}
        </div>
        <div className="chips" role="group" aria-label="Filter by type">
          {KIND_FILTERS.map((k) => (
            <Chip key={k} on={kind === k} onClick={() => setKind(k)}>{k}</Chip>
          ))}
        </div>
        <div className="chips" role="group" aria-label="Filter by triage label">
          {['All labels', ...BUILTIN_LABELS, ...customLabels].map((l) => (
            <Chip key={l} on={label === l} onClick={() => setLabel(l)}>{l}</Chip>
          ))}
          <Chip on={addingLabel} onClick={() => setAddingLabel(!addingLabel)}>+ Labels ({customLabels.length}/{MAX_CUSTOM_LABELS})</Chip>
        </div>
        {addingLabel && (
          <form className="mark-form" onSubmit={addCustomLabel}>
            <input
              aria-label="New custom label"
              placeholder={`Add custom label (${customLabels.length}/${MAX_CUSTOM_LABELS} max)`}
              value={newLabel}
              onChange={(e) => setNewLabel(e.target.value)}
            />
            <button type="submit" aria-label="Add label"><Icon name="check" /></button>
          </form>
        )}
        <Section>
          {filteredMessages.map((m) => (
            <div className={m.unread ? 'message unread' : 'message'} key={m.name}>
              <Row
                avatar={m.name}
                title={m.name}
                sub={`${m.kind} · ${m.label} · ${m.time} · ${m.length}`}
                trailing={m.unread && <i className="dot" />}
                onClick={() => go('message')}
              />
              <p><Found text={m.text} query={query.trim()} /></p>
            </div>
          ))}
          {filteredRecordings.map(({ call, hit, label: rLabel }) => (
            <Row
              key={call.id}
              avatar={call.name}
              title={call.name}
              sub={<>Recording · {rLabel} · {call.when} · {clock(call.seconds)}{tagging && call.record?.placeName ? ` · ${call.record.placeName}` : ''}<br />{hit ? <Found text={hit} query={query.trim()} /> : call.summary[0]}</>}
              onClick={() => { setOpt('call', call.id); go('recording') }}
            />
          ))}
          {filteredMessages.length === 0 && filteredRecordings.length === 0 && <Row icon="inbox" title="No messages match" />}
        </Section>
        <Section title="Carrier voicemail">
          <Row icon="voicemail" title="Call voicemail" sub="Unanswered calls fall back to carrier voicemail" />
        </Section>
        <p className="footnote">Stored only on this phone · Jev-Style-2B + Gemma 4 E2B</p>
      </div>
    </>
  )
}

export function Recordings({ go, setOpt }) {
  return <Inbox go={go} setOpt={setOpt} />
}

export function Message({ go }) {
  const [saved, setSaved] = useState(false)
  return (
    <>
      <TopBar title="Message" back="inbox" go={go}>
        <IconButton icon="download" label="Save to Downloads" onClick={() => setSaved(true)} />
        <IconButton icon="delete" label="Delete" />
      </TopBar>
      <div className="content">
        <div className="hero">
          <Avatar name="Clinic Front Desk" size={84} />
          <h3>Clinic Front Desk</h3>
          <p>Yesterday, 3:05 PM · taken on this phone · Appointment</p>
        </div>
        <Player length="0:38" />
        {saved && <p className="footnote" role="status">Saved to Downloads/SmartDialer/</p>}
        <Section title="Transcript (Parakeet STT)">
          <p className="quote">Calling to confirm your visit on Monday at nine. Please call us back.</p>
        </Section>
        <div className="actions-row">
          <Button icon="call" kind="filled" onClick={() => go('incall')}>Call back</Button>
          <Button icon="download" onClick={() => setSaved(true)}>Save</Button>
          <Button icon="block" onClick={() => go('blocking')}>Block</Button>
        </div>
      </div>
    </>
  )
}
