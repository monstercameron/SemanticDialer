// Where a call happens: saved places, call tags, and which recording rule applies.
import { createContext, useContext } from 'react'
import { REGIONS } from './regions.js'

export { REGIONS }

export const RULES = {
  one: { label: 'One-party', icon: 'person', text: 'Listed as needing one participant’s consent' },
  all: { label: 'Everyone', icon: 'groups', text: 'Listed as needing everyone’s consent' },
  mixed: { label: 'Disputed', icon: 'balance', text: 'Disputed, so treated as everyone' },
  unknown: { label: 'Unknown', icon: 'help', text: 'Not confirmed, so handled cautiously' },
}

export const LEVELS = [
  ['one', 'Both ends listed one-party'],
  ['all', 'Either end needs everyone'],
  ['unknown', 'Either end unknown'],
]

const ACTION_NAMES = {
  quiet: 'Record, no notice',
  announce: 'Give a notice, then record',
  off: 'Do not record',
}

// What the app says before recording. Staying on the line afterwards is not a spoken yes.
export const NOTICE = 'This call is about to be recorded. If you don’t agree, please hang up now.'
const CANNOT_SPEAK = 'This phone cannot speak the recording notice into a call'
const RECORDING_OFF_REGIONS = ['AU']


// Recording without telling anyone is only ever offered when both ends are listed one-party.
export const actionsFor = (level) =>
  (level === 'one' ? ['quiet', 'announce', 'off'] : ['announce', 'off'])
    .map((id) => [id, ACTION_NAMES[id]])

const place = (id, name, icon, region, tag, extra) =>
  ({ id, name, icon, region, tag, radius: 200, noRecord: false, ...extra })

// Invented sample places.
export const PLACES_DEFAULTS = {
  tagging: true,
  here: 'office',
  places: [
    place('home', 'Home', 'home', 'US-TX', 'Personal'),
    place('office', 'Office', 'work', 'US-TX', 'Work'),
    place('gym', 'Gym', 'fitness_center', 'US-TX', '', { noRecord: true }),
    place('seattle', 'Seattle trip', 'flight', 'US-WA', 'Travel'),
    place('berlin', 'Berlin', 'travel_explore', 'DE', 'Travel'),
  ],
  rules: { one: 'quiet', all: 'announce', unknown: 'announce' },
  // What the phone can do, not a choice. Unproven on real phones; the mockup acts as if it can.
  canSpeak: true,
  strict: {},
  contactRegion: {},
}

export const PLACE_ICONS = ['home', 'work', 'fitness_center', 'school', 'local_hospital', 'flight', 'travel_explore', 'location_on']

// A few area codes for the sample numbers. The real app needs the full numbering plan.
const AREA = {
  206: 'US-WA', 212: 'US-NY', 303: 'US-CO', 305: 'US-FL', 312: 'US-IL', 408: 'US-CA', 415: 'US-CA',
  503: 'US-OR', 510: 'US-CA', 512: 'US-TX', 617: 'US-MA', 628: 'US-CA', 650: 'US-CA', 702: 'US-NV',
  707: 'US-CA',
}
const COUNTRY = {
  33: 'FR', 34: 'ES', 39: 'IT', 44: 'GB', 49: 'DE', 52: 'MX', 61: 'AU', 65: 'SG', 81: 'JP', 91: 'IN', 353: 'IE',
}

export function regionOfNumber(number = '') {
  const digits = number.replace(/\D/g, '')
  if (number.trim().startsWith('+') && !digits.startsWith('1')) {
    return COUNTRY[digits.slice(0, 3)] ?? COUNTRY[digits.slice(0, 2)] ?? null
  }
  const national = digits.length === 11 && digits.startsWith('1') ? digits.slice(1) : digits
  return national.length === 10 ? AREA[national.slice(0, 3)] ?? null : null
}

export const regionName = (code) => REGIONS[code]?.name ?? 'Unknown region'

// The other person's region: what you set for them, otherwise a guess from the number.
export function themFor(settings, name, number) {
  const guess = regionOfNumber(number)
  const set = settings.contactRegion[name]
  if (set) return { region: set, source: 'set', guess }
  return { region: guess, source: guess ? 'number' : 'none', guess }
}

// The rule one region contributes. A user can only make a region stricter.
export function ruleOf(code, strict) {
  if (strict[code]) return 'all'
  return REGIONS[code]?.rule ?? 'unknown'
}

// Combine both ends of the call and apply the strictest rule.
export function evaluate(settings, themRegion) {
  const here = settings.places.find((p) => p.id === settings.here)
  const you = here?.region || null
  const sides = [['You', you], ['Them', themRegion || null]].map(([who, region]) =>
    ({ who, region, rule: ruleOf(region, settings.strict) }))
  const needsAll = sides.some((s) => s.rule === 'all' || s.rule === 'mixed')
  const level = needsAll ? 'all' : sides.some((s) => s.rule === 'unknown') ? 'unknown' : 'one'
  if (here?.noRecord) return { level, sides, here, action: 'off', why: `Recording is off at ${here.name}` }
  // The owner's choice: never record where the region note says calls may not be recorded.
  const barred = sides.find((s) => RECORDING_OFF_REGIONS.includes(s.region))
  if (barred) {
    return { level, sides, here, action: 'off', why: `Recording is off for calls involving ${regionName(barred.region)}` }
  }
  const chosen = settings.rules[level]
  const action = actionsFor(level).some(([id]) => id === chosen) ? chosen : 'announce'
  // A notice that cannot be spoken cannot be given, so recording that needs it stays off.
  if (action === 'announce' && settings.canSpeak === false) {
    return { level, sides, here, action: 'off', why: CANNOT_SPEAK }
  }
  const why = {
    one: 'Both ends are listed as one-party',
    all: 'At least one end is treated as needing everyone’s consent',
    unknown: 'The rule for at least one end is not known',
  }[level]
  return { level, sides, here, action, why }
}

export const PlacesContext = createContext({
  settings: PLACES_DEFAULTS, change: () => {}, live: {}, setLive: () => {},
})

export const usePlaces = () => useContext(PlacesContext)
