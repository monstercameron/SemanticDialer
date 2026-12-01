import { useContext, useRef, useState } from 'react'
import { Avatar, Banner, Button, ButtonGroup, Icon, PaneContext, Section, SwitchRow, TopBar } from '../ui.jsx'
import { cardFor, Portrait, PortraitContext, PRESETS, seedFrom } from '../portraits.jsx'
import { autoType, LAYOUTS } from '../typography.jsx'
import { SEEDS } from '../theme.js'
import { windowFor } from '../devices.js'
import { contacts } from '../data.js'

const LIMIT_MB = 200
const KIND = { image: 'Photo', gif: 'GIF', video: 'Video', preset: 'Built-in', type: 'Typography' }
const SHAPES = [['oneplus-15', 'Phone'], ['fold8-cover', 'Fold closed'], ['fold8-open', 'Fold open']]

export function Portraits({ go }) {
  const { cards, setPerson } = useContext(PortraitContext)
  const assigned = contacts.filter((c) => ['image', 'gif', 'video'].includes(cards[c.name]?.type)).length
  return (
    <>
      <TopBar title="Portraits" back="contacts" go={go} large />
      <div className="content">
        <p className="lead">{assigned} of {contacts.length} people have a picture. Everyone else gets typography.</p>
        <div className="gallery">
          {contacts.map((c) => (
            <button key={c.name} type="button" className="tile" onClick={() => { setPerson(c.name); go('callcard') }}>
              <Portrait card={cardFor(cards, c.name)} paused />
              <span className="tile-name">
                {c.name}
                <small>{KIND[cardFor(cards, c.name).type]}</small>
              </span>
            </button>
          ))}
        </div>
      </div>
    </>
  )
}

function Name({ card, person }) {
  return (
    <span className={`preview-name font-${card.font} pos-${card.textPos}`}>
      {person.split(' ')[0]}
    </span>
  )
}

export function CallCard({ go }) {
  const { cards, save, remove, person, error } = useContext(PortraitContext)
  const { win, live } = useContext(PaneContext)
  const [problem, setProblem] = useState('')
  const input = useRef(null)
  const drag = useRef(null)
  const card = cardFor(cards, person)
  const typo = card.type === 'type'
  const media = card.type === 'image' || card.type === 'gif' || card.type === 'video'
  const set = (patch) => save(person, patch)
  const ratio = win ? win.w / win.h : 0.46

  const choose = async (event) => {
    const file = event.target.files[0]
    event.target.value = ''
    if (!file) return
    const type = file.type === 'image/gif' ? 'gif'
      : file.type.startsWith('video/') ? 'video'
        : file.type.startsWith('image/') ? 'image' : null
    if (!type) return setProblem('Choose a photo, GIF or video.')
    if (file.size > LIMIT_MB * 1024 * 1024) return setProblem(`That file is over ${LIMIT_MB} MB. Trim it first.`)
    setProblem('')
    save(person, { type, fileName: file.name, x: 50, y: 40, zoom: 1, fit: 'cover' }, file)
    try {
      save(person, { seed: await seedFrom(file) })
    } catch {
      setProblem('Saved, but colors could not be read from this file.')
    }
  }

  // Drag the picture to choose which part stays in view.
  const move = (event) => {
    if (!drag.current) return
    const box = event.currentTarget.getBoundingClientRect()
    const clamp = (v) => Math.round(Math.max(0, Math.min(100, v)))
    set({
      x: clamp(drag.current.x - ((event.clientX - drag.current.px) / box.width) * 100),
      y: clamp(drag.current.y - ((event.clientY - drag.current.py) / box.height) * 100),
    })
  }

  return (
    <>
      <TopBar title={`${person.split(' ')[0]}’s portrait`} back="portraits" go={go} />
      <div className="content">
        <div
          className={media ? 'preview draggable' : 'preview'}
          style={{ aspectRatio: ratio, width: `min(100%, ${Math.round(340 * ratio)}px)` }}
          onPointerDown={(e) => {
            if (!media) return
            drag.current = { px: e.clientX, py: e.clientY, x: card.x, y: card.y }
            e.currentTarget.setPointerCapture(e.pointerId)
          }}
          onPointerMove={move}
          onPointerUp={() => { drag.current = null }}
          onPointerCancel={() => { drag.current = null }}
        >
          <Portrait card={card} paused={!live} />
          {!typo && <Name card={card} person={person} />}
        </div>

        <h2 className="label">How it crops</h2>
        <div className="shapes">
          {SHAPES.map(([id, title]) => {
            const shape = windowFor(id, false)
            return (
              <figure key={id}>
                <div style={{ aspectRatio: shape.w / shape.h }}><Portrait card={card} paused /></div>
                <figcaption>{title}</figcaption>
              </figure>
            )
          })}
        </div>

        <input ref={input} type="file" accept="image/*,video/*" hidden onChange={choose} />
        <div className="stack">
          <Button icon="add_photo_alternate" kind="filled" onClick={() => input.current.click()}>Choose photo, GIF or video</Button>
        </div>
        {(problem || error) && <Banner icon="error" kind="warn">{problem || error}</Banner>}
        {media && <p className="footnote">{KIND[card.type]} · {card.fileName} · stays on this device</p>}

        <h2 className="label">{typo ? 'Typography' : 'Or typography, no picture needed'}</h2>
        <div className="type-choices">
          {LAYOUTS.map(([layout, title]) => (
            <button
              key={layout}
              type="button"
              aria-label={title}
              title={title}
              aria-pressed={typo && card.layout === layout}
              onClick={() => save(person, { type: 'type', layout, seed: typo ? card.seed : autoType(person).seed }, null)}
            >
              <Portrait card={{ ...card, type: 'type', layout, seed: typo ? card.seed : autoType(person).seed, name: person }} paused />
            </button>
          ))}
        </div>
        {typo && (
          <div className="seeds" role="group" aria-label="Typography color">
            {SEEDS.map(([hex, name]) => (
              <button key={hex} type="button" aria-label={name} aria-pressed={card.seed === hex} style={{ '--seed': hex }} onClick={() => set({ seed: hex })}>
                {card.seed === hex && <Icon name="check" />}
              </button>
            ))}
          </div>
        )}

        <h2 className="label">Or a built-in background</h2>
        <div className="swatches">
          {PRESETS.map((preset, i) => (
            <button
              key={preset.name}
              type="button"
              aria-label={preset.name}
              aria-pressed={!media && card.preset === i}
              className={`${preset.className} ${!media && card.preset === i ? 'on' : ''}`}
              onClick={() => save(person, { type: 'preset', preset: i, seed: preset.seed }, null)}
            />
          ))}
        </div>

        {media && (
          <>
            <h2 className="label">Framing</h2>
            <ButtonGroup label="Framing" choices={[['cover', 'Fill screen'], ['contain', 'Show all']]} value={card.fit} onChange={(fit) => set({ fit })} />
            <label className="slider">
              <Icon name="zoom_in" />
              <input type="range" min="1" max="3" step="0.05" value={card.zoom} aria-label="Zoom" onChange={(e) => set({ zoom: Number(e.target.value) })} />
              <span>{card.zoom.toFixed(1)}×</span>
            </label>
            <p className="footnote">Drag the picture to move it.</p>
          </>
        )}

        <h2 className="label">{typo ? 'Letter style' : 'Name'}</h2>
        <ButtonGroup label="Name style" choices={[[0, 'Wide'], [1, 'Bold'], [2, 'Light']]} value={card.font} onChange={(font) => set({ font })} />
        {!typo && <ButtonGroup label="Name position" choices={[['top', 'Top'], ['bottom', 'Bottom']]} value={card.textPos} onChange={(textPos) => set({ textPos })} />}

        <Section title="When they call">
          {card.type === 'video' && (
            <SwitchRow icon="volume_up" title="Play the video’s sound" sub="Instead of the ringtone" checked={card.sound} onChange={(sound) => set({ sound })} />
          )}
          <SwitchRow icon="fullscreen" title="Full screen while using the phone" sub="Otherwise a banner appears" checked={card.fullScreen} onChange={(fullScreen) => set({ fullScreen })} />
          <SwitchRow icon="palette" title="Match call colors to the portrait" checked={card.themed} onChange={(themed) => set({ themed })} />
          <SwitchRow icon="call" title="Keep it behind the call" checked={card.during} onChange={(during) => set({ during })} />
          {!typo && <SwitchRow icon="account_circle" title="Use as their contact picture" checked={card.avatar} onChange={(avatar) => set({ avatar })} />}
        </Section>

        <div className="actions-row">
          <Button icon="visibility" onClick={() => go('incoming-card')}>Preview call</Button>
          <Button icon="person" onClick={() => go('contact')}>Contact</Button>
          {cards[person] && <Button icon="restart_alt" onClick={() => remove(person)}>Reset</Button>}
        </div>
        <div className="avatar-preview"><Avatar name={person} size={56} /><span>Contact picture</span></div>
      </div>
    </>
  )
}
