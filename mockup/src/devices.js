// Screen sizes in physical pixels come from published specs. The dp sizes depend on each
// phone's display density, which was not published, so `density` is an ESTIMATE.
// To get the real value, connect the phone and run: adb shell wm size; adb shell wm density
// Then set density to (reported density / 160).
export const DEVICES = [
  {
    id: 'oneplus-15', name: 'OnePlus 15', px: [1272, 2772], inches: 6.78, density: 3, radius: 44, cutout: 'center',
    notes: 'Your phone. Size from press spec sheets. Camera hole position assumed.',
  },
  {
    id: 'redmagic-12-pro', name: 'RedMagic 12 Pro', px: [1216, 2688], inches: 6.85, density: 3, radius: 36, cutout: 'none',
    notes: 'Size from REDMAGIC’s spec page. No camera hole drawn: the page does not say clearly where the front camera is. It has shoulder triggers and a Magic Key.',
  },
  {
    id: 'fold8-cover', name: 'Galaxy Z Fold 8, closed', px: [1248, 1972], inches: 5.5, density: 2.625, radius: 28, cutout: 'center',
    partner: 'fold8-open',
    notes: 'Cover screen. Short and wide for a phone. Camera hole position assumed.',
  },
  {
    id: 'fold8-open', name: 'Galaxy Z Fold 8, open', px: [2448, 1848], inches: 7.6, density: 2.625, radius: 24, cutout: 'none',
    partner: 'fold8-cover', hinge: true,
    notes: 'Inner screen, wider than tall. Vertical crease worked out from the dimensions. Reviews say it has no half-open mode. Camera position unknown, so none is drawn.',
  },
  {
    id: 'reference', name: 'Reference phone', px: [1236, 2676], density: 3, radius: 38, cutout: 'center',
    notes: 'The 412 × 892 size the mockup started with.',
  },
]

const dp = (device, i) => Math.round(device.px[i] / device.density)

// Android window size classes.
const widthClass = (w) => (w < 600 ? 'compact' : w < 840 ? 'medium' : w < 1200 ? 'expanded' : 'large')
const heightClass = (h) => (h < 480 ? 'compact' : h < 900 ? 'medium' : 'expanded')

export function windowFor(id, rotated) {
  const device = DEVICES.find((d) => d.id === id) ?? DEVICES[0]
  const [w, h] = rotated ? [dp(device, 1), dp(device, 0)] : [dp(device, 0), dp(device, 1)]
  // The fold is vertical in the inner screen's natural position and turns with the phone.
  const hinge = device.hinge ? (rotated ? 'horizontal' : 'vertical') : null
  return { device, w, h, rotated, hinge, widthClass: widthClass(w), heightClass: heightClass(h) }
}

// List and detail pages shown side by side on expanded windows.
const PAIRS = {
  home: ['home', 'history'], history: ['home', 'history'],
  search: ['search', 'contact'], contacts: ['contacts', 'contact'], contact: ['contacts', 'contact'],
  portraits: ['portraits', 'callcard'], callcard: ['portraits', 'callcard'],
  inbox: ['inbox', 'message'], message: ['inbox', 'message'],
  recordings: ['recordings', 'recording'],
  settings: ['settings', 'screening-settings'], setup: ['settings', 'setup'],
  blocking: ['settings', 'blocking'], rule: ['blocking', 'rule'],
  'screening-settings': ['settings', 'screening-settings'], greetings: ['settings', 'greetings'],
  'recording-settings': ['settings', 'recording-settings'], offline: ['settings', 'offline'],
  gestures: ['settings', 'gestures'], appearance: ['settings', 'appearance'],
  watch: ['settings', 'watch'], car: ['watch', 'car'],
  sounds: ['settings', 'sounds'], ringtones: ['sounds', 'ringtones'], vibration: ['sounds', 'vibration'],
  'vibration-editor': ['vibration', 'vibration-editor'], 'contact-sound': ['contact', 'contact-sound'],
  places: ['settings', 'places'], place: ['places', 'place'], compliance: ['settings', 'compliance'],
  incall: ['incall', 'transcript'], transcript: ['incall', 'transcript'], ended: ['ended', 'recording'],
}

const CALL_PAGES = ['incoming', 'incoming-card', 'screening', 'incall', 'incall-keypad', 'transcript', 'multi', 'ended', 'notifications']
const TAB_PAGES = ['home', 'keypad', 'inbox', 'recordings']
const TAB_OF = {
  home: 'home', search: 'home', contacts: 'home', contact: 'home', history: 'home', portraits: 'home', callcard: 'home',
  'contact-sound': 'home',
  keypad: 'keypad', inbox: 'inbox', message: 'inbox', recordings: 'inbox', recording: 'inbox',
}

export function layoutFor(id, win) {
  const calling = CALL_PAGES.includes(id)
  const wide = win.widthClass === 'expanded' || win.widthClass === 'large'
  // Android's default: bottom bar when width or height is compact, otherwise a rail.
  const rail = !calling && win.widthClass !== 'compact' && win.heightClass !== 'compact'
  // Call screens need height for two panes; on short windows they use two columns instead.
  const twoPane = wide && PAIRS[id] && !(calling && win.heightClass === 'compact')
  return {
    rail,
    bar: !rail && TAB_PAGES.includes(id),
    tab: TAB_OF[id],
    panes: twoPane ? PAIRS[id] : [id],
  }
}
