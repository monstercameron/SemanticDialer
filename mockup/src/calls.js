// Recorded calls (invented) and what the user changes about them: notes, ticks, highlights, fixes.
import { createContext, useContext } from 'react'

const line = (at, who, text) => ({ at, who, text })

// Invented place and consent details for the sample calls.
const sample = (placeName, outcome, at) =>
  ({ placeName, you: 'US-TX', them: 'US-CA', theirSource: 'number', level: 'all', outcome, at })

export const CALLS = [
  {
    id: 'ada', name: 'Ada Okafor', when: 'Today, 2:14 PM', seconds: 252,
    tags: ['Work'], record: sample('Office', 'Notice given; they stayed on the line', 6),
    summary: ['Thursday meeting moved to 3:30 PM', 'Room is booked until 3:00', 'Ada wants printed copies of the draft'],
    steps: ['Bring printouts on Thursday', 'Ada sends the address tonight', 'Confirm the projector with the front desk'],
    lines: [
      line(2, 'them', 'Hi, it’s Ada. I’m calling about Thursday.'),
      line(9, 'me', 'Sure, what changed?'),
      line(14, 'them', 'The room is booked until three. Can we start at three thirty?'),
      line(27, 'me', 'Three thirty works. Is it still the room on the second floor?'),
      line(36, 'them', 'Same room. The projector was acting up last week, though.'),
      line(48, 'me', 'I’ll ask the front desk to check it before we get there.'),
      line(61, 'them', 'Great. Could you bring printed copies of the draft?'),
      line(70, 'me', 'How many do you need?'),
      line(76, 'them', 'Five should cover it. Two people are joining late.'),
      line(104, 'me', 'I’ll print five and one spare.'),
      line(131, 'them', 'Perfect. Parking is easier on the north side now.'),
      line(158, 'me', 'Good to know. Where exactly is the entrance?'),
      line(179, 'them', 'I’ll send the address tonight with a photo of the door.'),
      line(226, 'me', 'Thanks, Ada. See you Thursday.'),
      line(241, 'them', 'See you then.'),
    ],
  },
  {
    id: 'hana', name: 'Hana Sato', when: 'Fri, 10:20 AM', seconds: 767,
    tags: ['Personal', 'Trip planning'], record: sample('Home', 'Notice given; they stayed on the line', 11),
    summary: ['Trip dates are May 4 to May 11', 'Shared budget of about 1,800 each', 'Train preferred over flying for the middle leg'],
    steps: ['Hana books the first two nights', 'Compare train passes', 'Send passport expiry date'],
    lines: [
      line(4, 'them', 'Did you get a chance to look at the dates?'),
      line(22, 'me', 'May fourth to the eleventh works for me.'),
      line(65, 'them', 'Then I’ll book the first two nights today.'),
      line(140, 'me', 'What budget are we thinking?'),
      line(171, 'them', 'About eighteen hundred each, not counting flights.'),
      line(300, 'me', 'For the middle leg I’d rather take the train.'),
      line(338, 'them', 'Same. Can you compare the passes?'),
      line(520, 'them', 'And send me your passport expiry date.'),
      line(745, 'me', 'Will do. Talk soon.'),
    ],
  },
  {
    id: 'delivery', name: '(707) 555-0190', when: 'Thu, 4:02 PM', seconds: 65,
    tags: ['Personal'], record: sample('Home', 'Notice given; they stayed on the line', 1),
    summary: ['Package left at the side door'],
    steps: ['Bring the package inside'],
    lines: [
      line(1, 'them', 'Hi, I have a delivery for you.'),
      line(8, 'me', 'I’m not home. Can you leave it somewhere safe?'),
      line(19, 'them', 'There’s a side door with a covered step.'),
      line(33, 'me', 'That’s perfect, thank you.'),
      line(52, 'them', 'Done. It’s behind the planter.'),
    ],
  },
]

export const CallsContext = createContext({ edits: {}, change: () => {}, revert: () => {} })

export const clock = (seconds) => `${Math.floor(seconds / 60)}:${String(Math.floor(seconds % 60)).padStart(2, '0')}`

export const callFor = (name) => CALLS.find((c) => c.name === name) ?? CALLS[0]

// A call with the user's changes applied.
export function merged(call, edit = {}) {
  return {
    ...call,
    summary: edit.summary ?? call.summary,
    steps: edit.steps ?? call.steps.map((text) => ({ text, done: false })),
    lines: call.lines.map((l, i) => ({ ...l, text: edit.fixes?.[i] ?? l.text, fixed: edit.fixes?.[i] !== undefined })),
    fixes: edit.fixes ?? {},
    tags: edit.tags ?? call.tags,
    record: edit.record ?? call.record,
    note: edit.note ?? '',
    marks: edit.marks ?? [],
    highlights: edit.highlights ?? [],
  }
}

export function useCall(id) {
  const { edits, change, revert } = useContext(CallsContext)
  const call = CALLS.find((c) => c.id === id) ?? CALLS[0]
  return {
    call: merged(call, edits[call.id]),
    change: (patch) => change(call.id, patch),
    revert: (keys) => revert(call.id, keys),
    edited: ['summary', 'fixes'].some((key) => edits[call.id]?.[key] !== undefined),
  }
}

export const speaker = (call, who) => (who === 'me' ? 'You' : /^[(+\d]/.test(call.name) ? 'Caller' : call.name.split(' ')[0])

export function asText(call) {
  const list = (items) => items.map((t) => `- ${t}`).join('\n')
  return [
    `# Call with ${call.name}`,
    `${call.when}, ${clock(call.seconds)}`,
    `## Summary\n${list(call.summary)}`,
    `## Next steps\n${call.steps.map((s) => `- [${s.done ? 'x' : ' '}] ${s.text}`).join('\n')}`,
    call.note && `## Notes\n${call.note}`,
    call.marks.length && `## Timed notes\n${list(call.marks.map((m) => `${clock(m.at)} ${m.text}`))}`,
    call.record && `## Where and consent\n${list([
      call.record.placeName && `Place: ${call.record.placeName}`,
      call.tags.length && `Tags: ${call.tags.join(', ')}`,
      `Consent: ${call.record.outcome}, at ${clock(call.record.at)}`,
    ].filter(Boolean))}`,
    `## Transcript\n${call.lines.map((l) => `${clock(l.at)} ${speaker(call, l.who)}: ${l.text}`).join('\n')}`,
  ].filter(Boolean).join('\n\n')
}
