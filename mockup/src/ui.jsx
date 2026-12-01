import { createContext, useContext, useId, useState } from 'react'
import { Portrait, PortraitContext } from './portraits.jsx'

// Where a screen is being shown: alone, or as the list or detail pane, with or without a rail.
export const PaneContext = createContext({ rail: false, role: 'single' })

export function Icon({ name, fill = false, size, className = '' }) {
  return (
    <span
      aria-hidden="true"
      className={`material-symbols-rounded icon ${className}`}
      style={{ fontSize: size, fontVariationSettings: `'FILL' ${fill ? 1 : 0}` }}
    >
      {name}
    </span>
  )
}

export function Avatar({ name, size = 40 }) {
  const card = useContext(PortraitContext).cards[name]
  // Typography portraits keep the ordinary initials as the contact picture.
  if (card?.avatar && card.type !== 'type') {
    return (
      <span className="avatar has-portrait" style={{ width: size, height: size }}>
        <Portrait card={card} paused={card.type === 'video'} />
      </span>
    )
  }
  const unknown = /^[(+\d]/.test(name) || name === 'Likely spam'
  const tone = [...name].reduce((sum, c) => sum + c.charCodeAt(0), 0) % 5
  const initials = name.split(' ').map((w) => w[0]).slice(0, 2).join('')
  return (
    <span
      className={`avatar tone-${name === 'Likely spam' ? 'spam' : tone}`}
      style={{ width: size, height: size, fontSize: size * 0.38 }}
    >
      {name === 'Likely spam' ? <Icon name="report" size={size * 0.55} /> : unknown
        ? <Icon name="person" fill size={size * 0.6} />
        : initials}
    </span>
  )
}

export function IconButton({ icon, label, onClick, fill, className = '' }) {
  return (
    <button type="button" className={`icon-button ${className}`} aria-label={label} title={label} onClick={onClick}>
      <Icon name={icon} fill={fill} />
    </button>
  )
}

export function TopBar({ title, back, go, large, children }) {
  const { rail, role } = useContext(PaneContext)
  // No back arrow when the list is already beside the detail, or the rail covers going home.
  const showBack = back && role !== 'detail' && !(rail && back === 'home')
    && !(role === 'list' && rail)
  return (
    <header className={large ? 'top-bar large' : 'top-bar'}>
      {showBack && <IconButton icon="arrow_back" label="Back" onClick={() => go(back)} />}
      <h1>{title}</h1>
      <div className="top-actions">{children}</div>
    </header>
  )
}

const TABS = [
  ['home', 'home', 'Home'],
  ['keypad', 'dialpad', 'Keypad'],
  ['inbox', 'voicemail', 'Messages'],
]

export function NavBar({ active, go, className = 'nav-bar' }) {
  return (
    <nav className={className}>
      {TABS.map(([id, icon, label]) => (
        <button key={id} type="button" className={active === id ? 'on' : ''} onClick={() => go(id)}>
          <span className="pill"><Icon name={icon} fill={active === id} /></span>
          {label}
        </button>
      ))}
    </nav>
  )
}

export function NavRail(props) {
  return <NavBar {...props} className="nav-rail" />
}

export function Section({ title, children }) {
  return (
    <section className="section">
      {title && <h2>{title}</h2>}
      <div className="group">{children}</div>
    </section>
  )
}

export function Row({ icon, avatar, title, sub, trailing, onClick, danger }) {
  const Tag = onClick ? 'button' : 'div'
  return (
    <Tag className={`row ${danger ? 'danger' : ''}`} {...(onClick ? { type: 'button', onClick } : {})}>
      {avatar && <Avatar name={avatar} />}
      {icon && <span className="row-icon"><Icon name={icon} /></span>}
      <span className="row-text">
        <span className="row-title">{title}</span>
        {sub && <span className="row-sub">{sub}</span>}
      </span>
      {trailing && <span className="row-trailing">{trailing}</span>}
    </Tag>
  )
}

export function SwitchRow({ icon, title, sub, initial = true, checked, onChange }) {
  const [own, setOwn] = useState(initial)
  const on = checked ?? own
  const toggle = () => (onChange ? onChange(!on) : setOwn(!on))
  return (
    <button type="button" role="switch" aria-checked={on} className="row" onClick={toggle}>
      {icon && <span className="row-icon"><Icon name={icon} /></span>}
      <span className="row-text">
        <span className="row-title">{title}</span>
        {sub && <span className="row-sub">{sub}</span>}
      </span>
      <span className={`switch ${on ? 'on' : ''}`}><span>{on && <Icon name="check" size={16} />}</span></span>
    </button>
  )
}

export function Chip({ on, onClick, children }) {
  return (
    <button type="button" aria-pressed={on} className={on ? 'chip on' : 'chip'} onClick={onClick}>
      {on && <Icon name="check" size={18} />}
      {children}
    </button>
  )
}

export function Chips({ options, initial = 0, wrap }) {
  const [selected, setSelected] = useState(initial)
  return (
    <div className={`chips ${wrap ? 'wrap' : ''}`}>
      {options.map((label, i) => (
        <Chip key={label} on={i === selected} onClick={() => setSelected(i)}>{label}</Chip>
      ))}
    </div>
  )
}

// Material 3 Expressive connected button group, for picking one of a few choices.
export function ButtonGroup({ label, choices, value, onChange }) {
  return (
    <div className="button-group" role="group" aria-label={label}>
      {choices.map(([id, text]) => (
        <button key={id} type="button" aria-pressed={value === id} onClick={() => onChange(id)}>{text}</button>
      ))}
    </div>
  )
}

export function Choice({ label, options, initial = 0 }) {
  const [selected, setSelected] = useState(initial)
  return <ButtonGroup label={label} choices={options.map((text, i) => [i, text])} value={selected} onChange={setSelected} />
}

export function Loading({ label }) {
  return <span className="loading" role="status" aria-label={label}><i /></span>
}

export function Button({ icon, children, kind = 'tonal', onClick }) {
  return (
    <button type="button" className={`button ${kind}`} onClick={onClick}>
      {icon && <Icon name={icon} fill />}
      {children}
    </button>
  )
}

export function Banner({ icon, children, kind = 'info', onClick }) {
  const Tag = onClick ? 'button' : 'div'
  return (
    <Tag className={`banner ${kind}`} {...(onClick ? { type: 'button', onClick } : {})}>
      <Icon name={icon} fill />
      <span>{children}</span>
    </Tag>
  )
}

export function Bubbles({ lines }) {
  return (
    <div className="bubbles">
      {lines.map((line, i) => (
        <p key={i} className={`bubble ${line.who}`}>{line.label && <small>{line.label}</small>}{line.text}</p>
      ))}
    </div>
  )
}

// Material 3 Expressive wavy progress: 40dp wavelength, 3dp amplitude, 4dp track.
export function Wavy({ progress, playing }) {
  const id = useId()
  const width = 240
  const end = width * progress
  const wave = `M -40 10 ${'q 10 -6 20 0 t 20 0 '.repeat(width / 40 + 1)}`
  return (
    <svg className={playing ? 'wavy playing' : 'wavy'} viewBox={`0 0 ${width} 20`} preserveAspectRatio="none" aria-hidden="true">
      <clipPath id={id}><rect x="0" y="0" width={end} height="20" /></clipPath>
      <g clipPath={`url(#${id})`}><path className="wave-line" d={wave} /></g>
      <path className="track-line" d={`M ${end + 8} 10 H ${width - 2}`} />
      <circle className="stop" cx={width - 2} cy="10" r="2" />
    </svg>
  )
}

export function Player({ length }) {
  const [playing, setPlaying] = useState(false)
  return (
    <div className="player">
      <button type="button" aria-label={playing ? 'Pause' : 'Play'} onClick={() => setPlaying(!playing)}>
        <Icon name={playing ? 'pause' : 'play_arrow'} fill />
      </button>
      <Wavy playing={playing} progress={0.34} />
      <span>{length}</span>
    </div>
  )
}
