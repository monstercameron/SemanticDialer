// Place and consent pieces that sit inside call, contact and notes screens.
import { useState } from 'react'
import { Button, Icon, Row, Section } from './ui.jsx'
import { evaluate, regionName, themFor, usePlaces } from './consent.js'
import { RegionSelect } from './screens/places.jsx'
import { clock } from './calls.js'
import { contacts } from './data.js'

const numberOf = (name) => contacts.find((c) => c.name === name)?.number ?? name

export function placeName(settings, id) {
  return settings.places.find((p) => p.id === id)?.name
}

// Shown while ringing. The caller's region is only ever a guess unless you set it.
export function CallerPlace({ name }) {
  const { settings } = usePlaces()
  const them = themFor(settings, name, numberOf(name))
  const here = settings.places.find((p) => p.id === settings.here)
  const theirs = them.source === 'set' ? regionName(them.region)
    : them.region ? `Number suggests ${regionName(them.region)}` : 'Region unknown'
  return (
    <p className="caller-place">
      <Icon name="location_on" size={16} />
      <span>{theirs}{settings.tagging && here ? ` · you’re at ${here.name}` : ''}</span>
    </p>
  )
}

// What recording is allowed to do on this call, and the buttons that record consent.
export function useRecording(name) {
  const { settings, live, setLive } = usePlaces()
  const them = themFor(settings, name, numberOf(name))
  const decision = evaluate(settings, them.region)
  // Moving, or learning the other region differs, means consent has to be sought again.
  const key = [name, settings.here, them.region, decision.action].join('|')
  const state = live[key] ?? {}
  const consented = decision.action === 'quiet' || state.answer === 'agreed' || state.answer === 'told'
  const recording = decision.action !== 'off' && consented && !state.stopped
  const update = (patch) => setLive(key, { ...state, ...patch })
  // Ending clears consent and remembers whether anything was recorded.
  const end = () => {
    setLive(key, undefined)
    setLive('ended', { name, recorded: decision.action !== 'off' && consented })
  }
  const snapshot = (outcome) => ({
    placeName: settings.tagging ? decision.here?.name ?? '' : '',
    you: decision.sides[0].region,
    them: decision.sides[1].region,
    theirSource: them.source,
    level: decision.level,
    outcome,
    at: 161,
  })
  return { settings, decision, them, state, consented, recording, update, snapshot, end }
}

const SCRIPTS = {
  ask: 'I’d like to record this call. Is that okay?',
  announce: 'Just so you know, I’m recording this call.',
}

export function ConsentCard({ rec, onRecord, go }) {
  const { decision, state, consented, recording, update, settings } = rec
  const { action, why } = decision
  const answer = (value, outcome) => {
    update({ answer: value, stopped: false })
    onRecord(rec.snapshot(outcome))
  }
  const rules = (
    <button type="button" className="why" onClick={() => go('compliance')} aria-label="Why? Open recording rules">
      <Icon name="info" size={18} />
    </button>
  )
  if (action === 'off') {
    return <div className="consent off"><Icon name="mic_off" /><span><b>Not recording</b>{why}</span>{rules}</div>
  }
  if (state.answer === 'declined') {
    return (
      <div className="consent off">
        <Icon name="mic_off" /><span><b>They declined</b>Not recording</span>
        <button type="button" className="chip" onClick={() => update({ answer: undefined })}>Ask again</button>
      </div>
    )
  }
  if (consented) {
    const detail = action === 'quiet' ? 'no notice set for this call'
      : state.answer === 'agreed' ? 'they agreed' : 'notice given'
    return (
      <div className={recording ? 'consent on' : 'consent off'}>
        {recording ? <i /> : <Icon name="pause_circle" />}
        <span><b>{recording ? 'Recording' : 'Recording stopped'}</b>{detail}</span>{rules}
      </div>
    )
  }
  const byPhone = settings.rules.speaker === 'phone'
  return (
    <div className="consent ask" role="group" aria-label="Recording consent">
      <div>
        <Icon name="campaign" />
        <span><b>{byPhone ? 'The phone would say' : 'Say this first'}</b>“{SCRIPTS[action]}”</span>{rules}
      </div>
      <p>{why}. Not recording yet.</p>
      <div className="actions-row">
        {action === 'ask' ? (
          <>
            <Button icon="close" onClick={() => update({ answer: 'declined' })}>They declined</Button>
            <Button icon="check" kind="filled" onClick={() => answer('agreed', byPhone ? 'Asked by the phone; they agreed' : 'Asked; they agreed')}>They agreed</Button>
          </>
        ) : (
          <Button icon="check" kind="filled" onClick={() => answer('told', byPhone ? 'Notice played by the phone' : 'Notice given')}>
            {byPhone ? 'Play notice and record' : 'I told them'}
          </Button>
        )}
      </div>
    </div>
  )
}

// On a contact: where this person is, if you know better than their number does.
export function ContactRegion({ name }) {
  const { settings, change } = usePlaces()
  const them = themFor(settings, name, numberOf(name))
  const set = (code) => {
    const { [name]: gone, ...rest } = settings.contactRegion
    change({ contactRegion: code ? { ...rest, [name]: code } : rest })
  }
  return (
    <label className="select-row">
      <span>Where they are<small>Used for recording rules. Numbers can move.</small></span>
      <RegionSelect
        label={`Where ${name} is`}
        value={settings.contactRegion[name] ?? ''}
        onChange={set}
        empty={them.guess ? `Guess: ${regionName(them.guess)}` : 'Guess: unknown'}
      />
    </label>
  )
}

// In call notes: the place, tags and how consent was handled.
export function WhereAndConsent({ call, change }) {
  const { settings } = usePlaces()
  const [draft, setDraft] = useState('')
  const record = call.record
  const add = (event) => {
    event.preventDefault()
    const tag = draft.trim()
    if (tag && !call.tags.includes(tag)) change({ tags: [...call.tags, tag] })
    setDraft('')
  }
  return (
    <section className="section where">
      <h2>Where and consent</h2>
      {settings.tagging && (
        <>
          <div className="chips wrap">
            {call.tags.map((tag) => (
              <button key={tag} type="button" className="chip" aria-label={`Remove tag ${tag}`} onClick={() => change({ tags: call.tags.filter((t) => t !== tag) })}>
                {tag} <Icon name="close" size={16} />
              </button>
            ))}
          </div>
          <form className="tag-form" onSubmit={add}>
            <input aria-label="Add a tag" placeholder="Add a tag" value={draft} onChange={(e) => setDraft(e.target.value)} />
            {draft.trim() && <button type="submit" aria-label="Save tag"><Icon name="check" /></button>}
          </form>
        </>
      )}
      <Section>
        {settings.tagging
          ? <Row icon="location_on" title={record?.placeName || 'No saved place'} sub="Where you were" />
          : <Row icon="location_off" title="Place tagging is off" />}
        {record ? (
          <>
            <Row icon="map" title={`You: ${regionName(record.you)}`} sub={`Them: ${regionName(record.them)}${record.theirSource === 'number' ? ' (guess from number)' : record.theirSource === 'set' ? ' (set by you)' : ''}`} />
            <Row icon="verified_user" title={record.outcome} sub={`At ${clock(record.at)} in the call`} />
          </>
        ) : <Row icon="help" title="No consent record" />}
      </Section>
      <p className="footnote">A record of what you tapped, not proof of consent or legal advice.</p>
    </section>
  )
}
