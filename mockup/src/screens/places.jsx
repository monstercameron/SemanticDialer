import { useContext, useState } from 'react'
import { Banner, Button, Chip, Icon, Row, Section, SwitchRow, TopBar } from '../ui.jsx'
import {
  actionsFor, evaluate, LEVELS, NOTICE, PLACE_ICONS, regionName, REGIONS, RULES, themFor, usePlaces,
} from '../consent.js'
import { PortraitContext } from '../portraits.jsx'
import { contacts } from '../data.js'

export function RegionSelect({ label, value, onChange, empty = 'Not set' }) {
  const options = Object.values(REGIONS)
  const group = (title, us) => (
    <optgroup label={title}>
      {options.filter((r) => r.code.startsWith('US-') === us).map((r) => <option key={r.code} value={r.code}>{r.name}</option>)}
    </optgroup>
  )
  return (
    <select aria-label={label} value={value} onChange={(e) => onChange(e.target.value)}>
      <option value="">{empty}</option>
      {group('United States', true)}
      {group('Other countries', false)}
    </select>
  )
}

export function Badge({ rule }) {
  return <span className={`badge ${rule}`}><Icon name={RULES[rule].icon} size={14} /> {RULES[rule].label}</span>
}

const NOT_ADVICE = 'Information, not legal advice. Check current law before recording.'

export function Places({ go, setOpt }) {
  const { settings, change } = usePlaces()
  const edit = (id) => { setOpt('placeId', id); go('place') }
  return (
    <>
      <TopBar title="Places and tags" back="settings" go={go} />
      <div className="content">
        <Section>
          <SwitchRow icon="sell" title="Tag calls with the place" sub="Saves the place name, not coordinates" checked={settings.tagging} onChange={(tagging) => change({ tagging })} />
        </Section>
        <h2 className="label">You are here (simulated)</h2>
        <div className="chips wrap">
          {[...settings.places, { id: 'off', name: 'Location unavailable' }].map((p) => (
            <Chip key={p.id} on={settings.here === p.id} onClick={() => change({ here: p.id })}>{p.name}</Chip>
          ))}
        </div>
        <Section title="Saved places">
          {settings.places.map((p) => (
            <Row
              key={p.id}
              icon={p.icon}
              title={p.name}
              sub={[regionName(p.region), p.tag && `tag “${p.tag}”`, p.noRecord && 'never record'].filter(Boolean).join(' · ')}
              trailing={<Icon name="chevron_right" />}
              onClick={() => edit(p.id)}
            />
          ))}
          {settings.places.length === 0 && <Row icon="location_off" title="No saved places" />}
        </Section>
        <div className="stack"><Button icon="add_location_alt" kind="filled" onClick={() => edit('')}>Add a place</Button></div>
        <p className="footnote">Your location is also used for recording rules, even with tagging off. This mockup never reads your real location.</p>
      </div>
    </>
  )
}

export function PlaceEditor({ go, opts }) {
  const { settings, change } = usePlaces()
  const source = settings.places.find((p) => p.id === opts.placeId)
  const [draft, setDraft] = useState(() => source ?? { name: '', icon: 'location_on', region: '', tag: '', radius: 200, noRecord: false })
  const set = (patch) => setDraft((d) => ({ ...d, ...patch }))
  const save = () => {
    const saved = { ...draft, id: source?.id ?? `place-${Date.now()}`, name: draft.name.trim() }
    change({ places: source ? settings.places.map((p) => (p.id === source.id ? saved : p)) : [...settings.places, saved] })
    go('places')
  }
  const remove = () => {
    change({
      places: settings.places.filter((p) => p.id !== source.id),
      here: settings.here === source.id ? 'off' : settings.here,
    })
    go('places')
  }
  return (
    <>
      <TopBar title={source ? 'Edit place' : 'New place'} back="places" go={go} />
      <div className="content">
        <input className="note-input" aria-label="Place name" placeholder="Name, such as Studio" value={draft.name} onChange={(e) => set({ name: e.target.value })} />
        <h2 className="label">Icon</h2>
        <div className="icon-choices">
          {PLACE_ICONS.map((icon) => (
            <button key={icon} type="button" aria-label={icon.replace(/_/g, ' ')} aria-pressed={draft.icon === icon} onClick={() => set({ icon })}><Icon name={icon} /></button>
          ))}
        </div>
        <h2 className="label">State or country</h2>
        <RegionSelect label="State or country" value={draft.region} onChange={(region) => set({ region })} empty="Not known" />
        <h2 className="label">Tag added to calls here</h2>
        <input className="note-input" aria-label="Tag added to calls here" placeholder="Optional, such as Work" value={draft.tag} onChange={(e) => set({ tag: e.target.value })} />
        <h2 className="label">Size</h2>
        <label className="slider">
          <Icon name="radar" />
          <input type="range" min="100" max="1000" step="50" value={draft.radius} aria-label="Radius in metres" onChange={(e) => set({ radius: Number(e.target.value) })} />
          <span>{draft.radius} m</span>
        </label>
        <Section>
          <SwitchRow icon="mic_off" title="Never record calls here" checked={draft.noRecord} onChange={(noRecord) => set({ noRecord })} />
        </Section>
        {draft.name.trim()
          ? <div className="stack"><Button icon="check" kind="filled" onClick={save}>Save place</Button></div>
          : <p className="footnote">Give the place a name to save it.</p>}
        {source && <div className="stack"><Button icon="delete" onClick={remove}>Delete place</Button></div>}
      </div>
    </>
  )
}

function RegionRow({ region }) {
  const { settings, change } = usePlaces()
  const [open, setOpen] = useState(false)
  const forced = Boolean(settings.strict[region.code])
  const already = region.rule === 'all' || region.rule === 'mixed'
  const toggle = () => {
    const { [region.code]: gone, ...rest } = settings.strict
    change({ strict: forced ? rest : { ...rest, [region.code]: true } })
  }
  return (
    <div className="region">
      <button type="button" className="row" aria-expanded={open} onClick={() => setOpen(!open)}>
        <span className="row-text">
          <span className="row-title">{region.name}</span>
          {forced && <span className="row-sub">You require everyone’s consent</span>}
        </span>
        <Badge rule={forced ? 'all' : region.rule} />
      </button>
      {open && (
        <div className="region-detail">
          <p>{region.note}</p>
          <p className="meta-line">
            <a href={region.source} target="_blank" rel="noreferrer">Source</a> · {region.dated}
          </p>
          {already
            ? <p className="meta-line">Already handled as everyone must consent.</p>
            : <SwitchRow title="Always require everyone’s consent" checked={forced} onChange={toggle} />}
        </div>
      )}
    </div>
  )
}

export function Compliance({ go }) {
  const { settings, change } = usePlaces()
  const { person } = useContext(PortraitContext)
  const [query, setQuery] = useState('')
  const number = contacts.find((c) => c.name === person)?.number ?? person
  const them = themFor(settings, person, number)
  const now = evaluate(settings, them.region)
  const setRule = (key, value) => change({ rules: { ...settings.rules, [key]: value } })
  const found = Object.values(REGIONS).filter((r) => r.name.toLowerCase().includes(query.trim().toLowerCase()))
  return (
    <>
      <TopBar title="Recording rules" back="settings" go={go} />
      <div className="content">
        <Banner icon="gavel" kind="warn">{NOT_ADVICE} Summaries were read on 1 December 2026; many source pages are years old.</Banner>
        <Section title={`A call with ${person.split(' ')[0]} right now`}>
          {now.sides.map((s) => (
            <Row
              key={s.who}
              icon={s.who === 'You' ? 'my_location' : 'person_pin_circle'}
              title={`${s.who}: ${regionName(s.region)}`}
              sub={s.who === 'You' ? now.here?.name ?? 'Location unavailable' : them.source === 'set' ? 'Set by you' : them.source === 'number' ? 'Guess from the number' : 'The number gives no region'}
              trailing={<Badge rule={s.rule} />}
              onClick={() => go(s.who === 'You' ? 'places' : 'contact')}
            />
          ))}
          <Row icon="rule" title={actionsFor(now.level).find(([id]) => id === now.action)[1]} sub={now.why} />
        </Section>
        <Section title="What to do when">
          {LEVELS.map(([level, title]) => (
            <label key={level} className="select-row">
              <span>{title}</span>
              <select
                value={actionsFor(level).some(([id]) => id === settings.rules[level]) ? settings.rules[level] : 'announce'}
                onChange={(e) => setRule(level, e.target.value)}
              >
                {actionsFor(level).map(([id, name]) => <option key={id} value={id}>{name}</option>)}
              </select>
            </label>
          ))}
        </Section>
        <Section title="The notice">
          <Row icon="campaign" title={`“${NOTICE}”`} sub="The app says this. Recording starts after it if they stay on the line." />
          <SwitchRow title="Preview a phone that cannot speak it" checked={settings.canSpeak === false} onChange={(cannot) => change({ canSpeak: !cannot })} />
        </Section>
        <Banner icon="science">Speaking into a call has not been proven on your phones yet, so this preview only acts it out. On a phone that cannot, calls that need the notice are not recorded, and screening and Take a Message pause.</Banner>
        <Section title="Regions">
          <div className="search-bar flat">
            <Icon name="search" />
            <input aria-label="Search states and countries" placeholder="Search states and countries" value={query} onChange={(e) => setQuery(e.target.value)} />
          </div>
          {found.map((r) => <RegionRow key={r.code} region={r} />)}
          {found.length === 0 && <Row icon="search_off" title="Not listed" sub="Handled as unknown" />}
        </Section>
      </div>
    </>
  )
}
