// Place and consent pieces that sit inside call, contact and notes screens.
import { useEffect, useState } from 'react'
import { Icon, Row, Section } from './ui.jsx'
import { evaluate, NOTICE, regionName, themFor, usePlaces } from './consent.js'
import { RegionSelect } from './screens/places.jsx'
import { callFor, CALLS, clock, useCall } from './calls.js'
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

// How long the mockup takes to act out the notice.
const NOTICE_PREVIEW_MS = 4000

// What recording may do on this call, and whether the notice has been given. The assistant's
// opening is the notice, even where none would otherwise be needed.
export function useRecording(name, { assistant = false } = {}) {
  const { settings, live, setLive } = usePlaces()
  const { change } = useCall(callFor(name).id)
  const them = themFor(settings, name, numberOf(name))
  const decision = evaluate(settings, them.region)
  // Moving, or learning the other region differs, means the notice has to be given again.
  const key = [name, settings.here, them.region, decision.action].join('|')
  const state = live[key] ?? {}
  // The assistant has to speak to the caller, so it cannot work on a phone that can't.
  const allowed = decision.action !== 'off' && !(assistant && settings.canSpeak === false)
  const needsNotice = assistant || decision.action === 'announce'
  const consented = allowed && (Boolean(state.told) || !needsNotice)
  const recording = consented && !state.stopped
  const telling = allowed && needsNotice && !state.told && !state.stopped
  // Stopping during the notice cancels it; resuming then starts it over.
  const setStopped = (stopped) => setLive(key, { ...state, stopped })
  // Writes what happened to the sample call, if this person has one.
  const note = (outcome, at) => {
    if (!CALLS.some((c) => c.name === name)) return
    change({
      record: {
        placeName: settings.tagging ? decision.here?.name ?? '' : '',
        you: decision.sides[0].region,
        them: decision.sides[1].region,
        theirSource: them.source,
        level: decision.level,
        outcome,
        at,
      },
    })
  }
  // The mockup speaks nothing: a short wait stands in for the notice. Leaving the call cancels it.
  useEffect(() => {
    if (!telling) return undefined
    const timer = setTimeout(() => {
      setLive(key, { ...state, told: true })
      const given = assistant ? 'Notice given while screening' : 'Notice given'
      note(`${given}; they stayed on the line`, assistant ? 6 : 161)
    }, NOTICE_PREVIEW_MS)
    return () => clearTimeout(timer)
  }, [key, telling])
  // Ending forgets the notice and remembers whether anything was recorded.
  const end = () => {
    if (recording && !state.told) note('Recorded with no notice (both ends listed one-party)', 161)
    setLive(key, undefined)
    setLive('ended', { name, recorded: consented })
  }
  return { settings, decision, them, state, allowed, consented, recording, telling, setStopped, end }
}

// What recording is doing on this call. There is nothing to tap: the app gives the notice itself.
export function ConsentCard({ rec, go }) {
  const { decision, state, allowed, consented, recording, telling } = rec
  const rules = (
    <button type="button" className="why" onClick={() => go('compliance')} aria-label="Why? Open recording rules">
      <Icon name="info" size={18} />
    </button>
  )
  if (!allowed) {
    return <div className="consent off" role="status"><Icon name="mic_off" /><span><b>Not recording</b>{decision.why}</span>{rules}</div>
  }
  if (telling) {
    return (
      <div className="consent telling" role="status">
        <Icon name="campaign" />
        <span><b>Telling them</b><em>“{NOTICE}”</em>Not recording yet.</span>{rules}
      </div>
    )
  }
  if (!consented) {
    return <div className="consent off" role="status"><Icon name="mic_off" /><span><b>Not recording</b>Stopped before the notice finished</span>{rules}</div>
  }
  return (
    <div className={recording ? 'consent on' : 'consent off'} role="status">
      {recording ? <i /> : <Icon name="pause_circle" />}
      <span>
        <b>{recording ? 'Recording' : 'Recording stopped'}</b>
        {state.told ? 'notice given; they stayed on the line' : 'no notice set for this call'}
      </span>{rules}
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
      <p className="footnote">A record of what the app did, not proof of consent or legal advice.</p>
    </section>
  )
}
