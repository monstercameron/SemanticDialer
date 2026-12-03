import { useContext, useState } from 'react'
import { PortraitContext } from '../portraits.jsx'
import { callFor } from '../calls.js'
import { usePlaces } from '../consent.js'
import { ContactRegion, placeName } from '../whereabouts.jsx'
import { SoundContext, summaryOf } from '../sound.js'
import { Avatar, Banner, Button, ButtonGroup, Chip, Chips, Icon, IconButton, Row, Section, TopBar } from '../ui.jsx'
import { contacts, recents } from '../data.js'

const CALL_ICONS = {
  incoming: 'call_received',
  outgoing: 'call_made',
  missed: 'call_missed',
  screened: 'support_agent',
  blocked: 'block',
}

function SearchBar({ go }) {
  return (
    <div className="search-bar">
      <IconButton icon="menu" label="Contacts and settings" onClick={() => go('contacts')} />
      <button type="button" className="search-field" onClick={() => go('search')}>Search contacts</button>
      <IconButton icon="settings" label="Settings" onClick={() => go('settings')} />
    </div>
  )
}

const numberOf = (name) => contacts.find((c) => c.name === name)?.number ?? name

// Open a page about one person.
function useOpen(go) {
  const { setPerson } = useContext(PortraitContext)
  return (name, page) => { setPerson(name); go(page) }
}

export function Home({ go, opts }) {
  const open = useOpen(go)
  const [favNames, setFavNames] = useState(() => contacts.filter((c) => c.fav).map((c) => c.name))
  const [editingFavs, setEditingFavs] = useState(false)
  const favorites = contacts.filter((c) => favNames.includes(c.name))
  const toggleFav = (name) => setFavNames((list) => (list.includes(name) ? list.filter((n) => n !== name) : [...list, name]))
  const { settings } = usePlaces()
  const [where, setWhere] = useState('')
  const used = settings.places.filter((p) => recents.some((r) => r.place === p.id))
  // A filter for a place that has gone, or with tagging off, shows everything.
  const filter = settings.tagging && used.some((p) => p.id === where) ? where : ''
  const shown = recents.filter((r) => !filter || r.place === filter)
  return (
    <>
      <div className="content">
        <SearchBar go={go} />
        <Banner icon="warning" kind="warn" onClick={() => go('setup')}>
          Assistant paused: Shizuku isn’t running. Tap to fix.
        </Banner>
        <section className="section">
          <div style={{ display: 'flex', alignItems: 'center', justifyContent: 'space-between', paddingRight: 4 }}>
            <h2>Favorites</h2>
            <button type="button" className="chip" style={{ minHeight: 28, padding: '2px 10px', fontSize: 12 }} onClick={() => setEditingFavs(!editingFavs)}>
              <Icon name={editingFavs ? 'check' : 'edit'} size={14} /> {editingFavs ? 'Done' : favorites.length ? 'Edit' : 'Add'}
            </button>
          </div>
          {editingFavs ? (
            <div className="group">
              {contacts.map((c) => {
                const starred = favNames.includes(c.name)
                return (
                  <Row
                    key={c.name}
                    avatar={c.name}
                    title={c.name}
                    sub={c.number}
                    trailing={<Icon name="star" fill={starred} />}
                    onClick={() => toggleFav(c.name)}
                  />
                )
              })}
            </div>
          ) : (
            <div className={opts.favorites === 'grid' ? 'fav-grid' : 'fav-row'}>
              {favorites.map((c) => (
                <button key={c.name} type="button" className="fav" onClick={() => open(c.name, 'incall')}>
                  <Avatar name={c.name} size={opts.favorites === 'grid' ? 76 : 62} />
                  <span>{c.name.split(' ')[0]}</span>
                </button>
              ))}
            </div>
          )}
        </section>
        <Chips options={['All', 'Missed', 'Contacts', 'Screened', 'Spam']} />
        {settings.tagging && used.length > 0 && (
          <div className="chips" role="group" aria-label="Filter by place">
            {[{ id: '', name: 'Anywhere' }, ...used].map((p) => (
              <Chip key={p.id} on={filter === p.id} onClick={() => setWhere(p.id)}>{p.name}</Chip>
            ))}
          </div>
        )}
        {['Today', 'Yesterday', 'Older'].filter((day) => shown.some((r) => r.day === day)).map((day) => (
          <Section key={day} title={day}>
            {shown.filter((r) => r.day === day).map((r) => (
              <div className={`recent ${r.type}`} key={r.name + r.time}>
                <Row
                  avatar={r.name}
                  title={r.count ? `${r.name} (${r.count})` : r.name}
                  sub={<>
                    <Icon name={CALL_ICONS[r.type]} size={16} /> {r.note ?? r.type} · {r.time}
                    {settings.tagging && (placeName(settings, r.place) || r.gps) && (
                      <span className="place-chip">
                        <Icon name="location_on" size={12} />
                        {placeName(settings, r.place) ?? r.gps}
                      </span>
                    )}
                  </>}
                  onClick={() => open(r.name, 'history')}
                />
                <IconButton icon="call" label={`Call ${r.name}`} onClick={() => open(r.name, 'incall')} />
              </div>
            ))}
          </Section>
        ))}
      </div>
    </>
  )
}

const KEYS = [
  ['1', ''], ['2', 'ABC'], ['3', 'DEF'],
  ['4', 'GHI'], ['5', 'JKL'], ['6', 'MNO'],
  ['7', 'PQRS'], ['8', 'TUV'], ['9', 'WXYZ'],
  ['*', ''], ['0', '+'], ['#', ''],
]

const toDigits = (text) =>
  [...text.toUpperCase()].map((c) => KEYS.find(([, letters]) => letters.includes(c) && c !== '+')?.[0] ?? (c === ' ' ? '' : c)).join('')

export function Keypad({ go }) {
  const open = useOpen(go)
  const [typed, setTyped] = useState('')
  const matches = typed
    ? contacts.filter((c) =>
        c.name.split(' ').some((word) => toDigits(word).startsWith(typed)) ||
        c.number.replace(/\D/g, '').includes(typed))
    : []
  const lastOut = recents.find((r) => r.type === 'outgoing')
  const recentIn = recents.filter((r) => r.type === 'incoming' || r.type === 'missed' || r.type === 'screened').slice(0, 2)
  const quickCalls = [
    ...(lastOut ? [{ ...lastOut, label: 'Last outgoing', icon: 'call_made' }] : []),
    ...recentIn.map((r) => ({ ...r, label: r.type === 'missed' ? 'Missed call' : 'Recent incoming', icon: r.type === 'missed' ? 'call_missed' : 'call_received' })),
  ]
  return (
    <>
      <div className="content keypad-screen">
        <div className="matches">
          {!typed ? (
            <Section title="Quick calls">
              {quickCalls.map((q) => (
                <Row
                  key={q.name + q.time}
                  icon={q.icon}
                  title={q.name}
                  sub={`${q.label} · ${q.time}`}
                  trailing={<IconButton icon="call" label={`Call ${q.name}`} onClick={() => open(q.name, 'incall')} />}
                  onClick={() => open(q.name, 'incall')}
                />
              ))}
            </Section>
          ) : (
            <>
              {matches.slice(0, 3).map((c) => (
                <Row key={c.name} avatar={c.name} title={c.name} sub={c.number} onClick={() => open(c.name, 'contact')} />
              ))}
              {matches.length === 0 && <Row icon="person_add" title="Add to contacts" onClick={() => go('contact')} />}
            </>
          )}
        </div>
        <div className="dialed">
          <span>{typed || ' '}</span>
          {typed && <IconButton icon="backspace" label="Delete digit" onClick={() => setTyped(typed.slice(0, -1))} />}
        </div>
        <div className="keys">
          {KEYS.map(([digit, letters]) => (
            <button key={digit} type="button" onClick={() => setTyped(typed + digit)}>
              <b>{digit}</b>
              <small>{digit === '1' ? <Icon name="voicemail" size={14} /> : letters || ' '}</small>
            </button>
          ))}
        </div>
        <div className="dial-actions">
          <Button icon="call" kind="call wide" onClick={() => go('incall')}>Call</Button>
        </div>
      </div>
    </>
  )
}

export function Search({ go }) {
  const open = useOpen(go)
  const [query, setQuery] = useState('a')
  const found = contacts.filter((c) => c.name.toLowerCase().includes(query.toLowerCase()))
  return (
    <div className="content">
      <div className="search-bar">
        <IconButton icon="arrow_back" label="Back" onClick={() => go('home')} />
        <input aria-label="Search contacts" value={query} onChange={(e) => setQuery(e.target.value)} />
        <IconButton icon="close" label="Clear" onClick={() => setQuery('')} />
      </div>
      <Section title={`${found.length} contacts`}>
        {found.map((c) => <Row key={c.name} avatar={c.name} title={c.name} sub={c.number} onClick={() => open(c.name, 'contact')} />)}
        {found.length === 0 && <Row icon="search_off" title="No contacts found" />}
      </Section>
    </div>
  )
}

export function Contacts({ go }) {
  const open = useOpen(go)
  const letters = [...new Set(contacts.map((c) => c.name[0]))]
  return (
    <>
      <TopBar title="Contacts" back="home" go={go} large>
        <IconButton icon="photo_library" label="Portraits" onClick={() => go('portraits')} />
        <IconButton icon="search" label="Search" onClick={() => go('search')} />
        <IconButton icon="person_add" label="New contact" />
      </TopBar>
      <div className="content">
        {letters.map((letter) => (
          <Section key={letter} title={letter}>
            {contacts.filter((c) => c.name[0] === letter).map((c) => (
              <Row key={c.name} avatar={c.name} title={c.name} trailing={c.fav && <Icon name="star" fill />} onClick={() => open(c.name, 'contact')} />
            ))}
          </Section>
        ))}
      </div>
    </>
  )
}

export function Contact({ go }) {
  const { person, cards } = useContext(PortraitContext)
  const { settings, files } = useContext(SoundContext)
  const card = cards[person]
  return (
    <>
      <TopBar title="" back="contacts" go={go}>
        <IconButton icon="star" label="Favorite" fill />
        <IconButton icon="edit" label="Edit" />
      </TopBar>
      <div className="content">
        <div className="hero">
          <Avatar name={person} size={128} />
          <h3>{person}</h3>
        </div>
        <div className="actions-row">
          <Button icon="call" kind="filled" onClick={() => go('incall')}>Call</Button>
          <Button icon="chat">Message</Button>
          <Button icon="videocam">Video</Button>
        </div>
        <Section>
          <Row icon="call" title={numberOf(person)} sub="Mobile · uses SIM 1" />
          <Row icon="mail" title={`${person.split(' ')[0].toLowerCase()}@example.com`} sub="Email" />
        </Section>
        <Section title="For this contact">
          <Row icon="art_track" title="Portrait" sub={card ? 'Shown when they call' : 'Add a photo, GIF or video'} trailing={<Icon name="chevron_right" />} onClick={() => go('callcard')} />
          <Row icon="music_note" title="Sound and vibration" sub={summaryOf(settings, files, person)} trailing={<Icon name="chevron_right" />} onClick={() => go('contact-sound')} />
          <ContactRegion name={person} />
          <Row icon="radio_button_checked" title="Always record" sub="Off" onClick={() => go('recording-settings')} />
          <Row icon="support_agent" title="Screening" sub="Never screen contacts" onClick={() => go('screening-settings')} />
        </Section>
        <Section title="Notes">
          <Row icon="sticky_note_2" title="Prefers afternoons" sub="Added after the call on Friday" trailing={<Icon name="edit" />} />
        </Section>
        <Section>
          <Row icon="block" title="Block number" danger onClick={() => go('blocking')} />
        </Section>
      </div>
    </>
  )
}

export function History({ go, setOpt }) {
  const { person } = useContext(PortraitContext)
  const { settings } = usePlaces()
  const seen = recents.find((r) => r.name === person)?.place
  const at = (id) => settings.tagging && placeName(settings, id)
    && <span className="place-chip"><Icon name="location_on" size={12} />{placeName(settings, id)}</span>
  return (
    <>
      <TopBar title="Call history" back="home" go={go}>
        <IconButton icon="more_vert" label="More" />
      </TopBar>
      <div className="content">
        <div className="hero">
          <Avatar name={person} size={92} />
          <h3>{person}</h3>
          <p>{numberOf(person)}</p>
        </div>
        <div className="actions-row">
          <Button icon="call" kind="filled" onClick={() => go('incall')}>Call</Button>
          <Button icon="chat">Message</Button>
          <Button icon="person" onClick={() => go('contact')}>Contact</Button>
        </div>
        <Section title="Today">
          <Row icon="call_received" title="Incoming · 2:14 PM" sub={<>4 min 12 s · recording and summary{at(seen)}</>} trailing={<Icon name="chevron_right" />} onClick={() => { setOpt('call', callFor(person).id); go('recording') }} />
        </Section>
        <Section title="Earlier">
          <Row icon="call_made" title="Outgoing · Nov 27" sub={<>1 min 03 s{at('home')}</>} />
          <Row icon="call_missed" title="Missed · Nov 24" sub={<>Left a message{at('office')}</>} onClick={() => go('message')} />
        </Section>
        <Section>
          <Row icon="delete" title="Delete history" danger />
        </Section>
      </div>
    </>
  )
}

