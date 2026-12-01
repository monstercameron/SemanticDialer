import { useContext, useState } from 'react'
import { CALLS, CallsContext, clock, merged } from '../calls.js'
import { Found } from './notes.jsx'
import { usePlaces } from '../consent.js'
import { Avatar, Button, Chips, Icon, IconButton, Player, Row, Section, TopBar } from '../ui.jsx'
import { messages } from '../data.js'

function Tabs({ active, go }) {
  return (
    <div className="tabs">
      <button type="button" className={active === 'inbox' ? 'on' : ''} onClick={() => go('inbox')}>Messages</button>
      <button type="button" className={active === 'recordings' ? 'on' : ''} onClick={() => go('recordings')}>Recordings</button>
    </div>
  )
}

export function Inbox({ go }) {
  return (
    <>
      <TopBar title="Messages" go={go} large>
        <IconButton icon="settings" label="Greetings" onClick={() => go('greetings')} />
      </TopBar>
      <div className="content">
        <Tabs active="inbox" go={go} />
        <Chips options={['All', 'Taken here', 'Screened', 'Voicemail']} />
        <Section>
          {messages.map((m) => (
            <div className={m.unread ? 'message unread' : 'message'} key={m.name}>
              <Row avatar={m.name} title={m.name} sub={`${m.time} · ${m.length}`} trailing={m.unread && <i className="dot" />} onClick={() => go('message')} />
              <p>{m.text}</p>
            </div>
          ))}
        </Section>
        <Section title="Carrier voicemail">
          <Row icon="voicemail" title="Call voicemail" sub="Visual voicemail not yet confirmed" />
        </Section>
      </div>
    </>
  )
}

export function Recordings({ go, setOpt }) {
  const { edits } = useContext(CallsContext)
  const { tagging } = usePlaces().settings
  const [query, setQuery] = useState('')
  const find = query.trim().toLowerCase()
  const results = CALLS.map((c) => merged(c, edits[c.id])).map((call) => {
    const texts = [call.name, ...call.summary, ...call.steps.map((s) => s.text), call.note,
      ...call.marks.map((m) => m.text), ...call.lines.map((l) => l.text),
      ...(tagging ? [...call.tags, call.record?.placeName ?? ''] : [])]
    return { call, hit: find ? texts.find((t) => t.toLowerCase().includes(find)) : null }
  }).filter((r) => !find || r.hit)
  return (
    <>
      <TopBar title="Recordings" go={go} large>
        <IconButton icon="settings" label="Recording settings" onClick={() => go('recording-settings')} />
      </TopBar>
      <div className="content">
        <Tabs active="recordings" go={go} />
        <div className="search-bar flat">
          <Icon name="search" />
          <input aria-label="Search calls, notes and transcripts" placeholder="Search notes and transcripts" value={query} onChange={(e) => setQuery(e.target.value)} />
          {query && <IconButton icon="close" label="Clear search" onClick={() => setQuery('')} />}
        </div>
        <Section>
          {results.map(({ call, hit }) => (
            <Row
              key={call.id}
              avatar={call.name}
              title={call.name}
              sub={<>{call.when} · {clock(call.seconds)}{tagging && call.record?.placeName ? ` · ${call.record.placeName}` : ''}<br />{hit ? <Found text={hit} query={query.trim()} /> : call.summary[0]}</>}
              onClick={() => { setOpt('call', call.id); go('recording') }}
            />
          ))}
          {results.length === 0 && <Row icon="search_off" title="No calls match" />}
        </Section>
        <p className="footnote">Stored only on this phone</p>
      </div>
    </>
  )
}

export function Message({ go }) {
  return (
    <>
      <TopBar title="Message" back="inbox" go={go}>
        <IconButton icon="delete" label="Delete" />
      </TopBar>
      <div className="content">
        <div className="hero">
          <Avatar name="Clinic Front Desk" size={84} />
          <h3>Clinic Front Desk</h3>
          <p>Yesterday, 3:05 PM · taken on this phone</p>
        </div>
        <Player length="0:38" />
        <Section title="Transcript">
          <p className="quote">Calling to confirm your visit on Monday at nine. Please call us back.</p>
        </Section>
        <div className="actions-row">
          <Button icon="call" kind="filled" onClick={() => go('incall')}>Call back</Button>
          <Button icon="chat">Text</Button>
          <Button icon="block" onClick={() => go('blocking')}>Block</Button>
        </div>
      </div>
    </>
  )
}
