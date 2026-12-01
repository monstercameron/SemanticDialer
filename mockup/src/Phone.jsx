import { useContext, useMemo } from 'react'
import { pages } from './pages.js'
import { layoutFor } from './devices.js'
import { colorVars, staticVars } from './theme.js'
import { cardFor, Portrait, PortraitContext } from './portraits.jsx'
import { effective, SoundContext } from './sound.js'
import { Icon, NavBar, NavRail, PaneContext } from './ui.jsx'

export const BEZEL = 8

export function Phone({ page, win, go, opts, setOpt, colors, showHinge = true, live = false }) {
  const { w, h, hinge, device, widthClass, heightClass } = win
  const layout = layoutFor(page.id, win)
  const split = layout.panes.length > 1

  const { cards, person } = useContext(PortraitContext)
  const incoming = page.id === 'incoming-card'
  const { settings, files, player } = useContext(SoundContext)
  const buzzing = live ? player.playing?.level : 0
  const rings = effective(settings, files, person).rings
  const card = incoming || page.id === 'incall' ? cardFor(cards, person) : null
  const seed = card?.themed && (incoming || card.during) ? card.seed : null
  // Call screens can take their colors from the portrait. Incoming calls are always dark.
  const own = useMemo(
    () => seed && colorVars({ ...opts, seed, seed2: seed, theme: incoming ? 'dark' : opts.theme }),
    [seed, incoming, opts],
  )
  // With a vertical fold, put the gap between panes (or columns) on the crease.
  const crease = hinge === 'vertical' ? { '--split': `${w / 2 - (layout.rail ? 96 : 0) - 12}px` } : {}

  return (
    <div
      className={buzzing ? `phone buzz-${buzzing}` : 'phone'}
      data-theme={opts.theme}
      data-portrait={incoming || undefined}
      data-w={widthClass}
      data-h={heightClass}
      data-rotated={win.rotated}
      data-hinge={hinge ?? 'none'}
      style={{ ...staticVars, ...(own || colors), ...crease, width: w + BEZEL * 2, height: h + BEZEL * 2, borderRadius: device.radius + BEZEL }}
    >
      {incoming && <Portrait card={card} className="backdrop" paused={!live} sound={live && card.sound && rings} />}
      <div className="status-bar">
        <span>2:14</span>
        <span><Icon name="signal_cellular_alt" size={16} /> <Icon name="battery_5_bar" size={16} /></span>
      </div>
      {device.cutout === 'center' && <i className={win.rotated ? 'cutout side' : 'cutout'} />}
      <div className="body">
        {layout.rail && <NavRail active={layout.tab} go={go} />}
        <div className={split ? 'panes split' : 'panes'}>
          {layout.panes.map((id, i) => {
            const { Screen } = pages.find((p) => p.id === id)
            const role = !split ? 'single' : i === 0 ? 'list' : 'detail'
            return (
              <PaneContext.Provider key={`${role}-${id}`} value={{ rail: layout.rail, role, win, live }}>
                <div className={`pane ${role}`}>
                  <div className="screen">
                    <Screen go={go} opts={opts} setOpt={setOpt} />
                  </div>
                </div>
              </PaneContext.Provider>
            )
          })}
        </div>
      </div>
      {layout.bar && <NavBar active={layout.tab} go={go} />}
      <div className="gesture-bar"><i /></div>
      {hinge && showHinge && <i className={`hinge ${hinge}`} title="Fold" />}
    </div>
  )
}
