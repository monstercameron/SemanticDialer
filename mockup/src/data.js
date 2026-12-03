// Invented sample data. Numbers use the fictional 555-01xx range.
export const contacts = [
  { name: 'Ada Okafor', number: '(415) 555-0112', fav: true },
  { name: 'Ben Alvarez', number: '(415) 555-0134', fav: true },
  { name: 'Clinic Front Desk', number: '(628) 555-0150', fav: false },
  { name: 'Dana Whitfield', number: '(510) 555-0121', fav: true },
  { name: 'Eli Brandt', number: '(510) 555-0166', fav: false },
  { name: 'Farah Nasser', number: '(408) 555-0178', fav: true },
  { name: 'Gus Lindqvist', number: '(408) 555-0143', fav: false },
  { name: 'Hana Sato', number: '(650) 555-0189', fav: true },
  { name: 'Mom', number: '(503) 555-0107', fav: true },
]

export const recents = [
  { day: 'Today', name: 'Ada Okafor', place: 'office', gps: '37.7897, -122.4014', type: 'incoming', time: '2:14 PM', note: 'Recorded' },
  { day: 'Today', name: '(707) 555-0190', place: 'home', gps: '37.7749, -122.4194', type: 'screened', time: '11:02 AM', note: 'Screened: delivery driver' },
  { day: 'Today', name: 'Likely spam', place: 'seattle', gps: '47.6062, -122.3321', type: 'blocked', time: '9:40 AM', note: 'Blocked (212) 555-0199' },
  { day: 'Yesterday', name: 'Mom', place: 'home', gps: '37.7749, -122.4194', type: 'outgoing', time: '6:31 PM', count: 2 },
  { day: 'Yesterday', name: 'Clinic Front Desk', place: 'office', gps: '37.7897, -122.4014', type: 'missed', time: '3:05 PM', note: 'Left a message' },
  { day: 'Older', name: 'Ben Alvarez', place: 'gym', gps: '37.7694, -122.4262', type: 'outgoing', time: 'Sat' },
  { day: 'Older', name: 'Hana Sato', place: 'home', gps: '37.7749, -122.4194', type: 'incoming', time: 'Fri', note: 'Recorded' },
]

export const messages = [
  { id: 'clinic', name: 'Clinic Front Desk', time: 'Yesterday', length: '0:38', kind: 'Taken here', label: 'Appointment', text: 'Calling to confirm your visit on Monday at nine. Please call us back.', unread: true },
  { id: 'delivery', name: '(707) 555-0190', time: 'Today', length: '0:14', kind: 'Screened', label: 'Delivery', text: 'I’m outside with a delivery, where should I leave it?', unread: true },
  { id: 'gus', name: 'Gus Lindqvist', time: 'Tue', length: '0:22', kind: 'Voicemail', label: 'Personal', text: 'No rush. Ring me when you get a minute.', unread: false },
]
