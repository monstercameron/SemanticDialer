import { Avatar, Banner, Button, ButtonGroup, Chips, Choice, Icon, IconButton, Row, Section, SwitchRow, TopBar } from '../ui.jsx'
import { SEEDS, STYLES } from '../theme.js'

function Page({ title, back = 'settings', go, large, children }) {
  return (
    <>
      <TopBar title={title} back={back} go={go} large={large} />
      <div className="content">{children}</div>
    </>
  )
}

const next = <Icon name="chevron_right" />

export function Setup({ go }) {
  return (
    <Page title="Set up" back="home" go={go}>
      <Banner icon="shield_lock">No internet permission. Calls, recordings and transcripts stay on this phone.</Banner>
      <Section title="Needed to make calls">
        <Row icon="call" title="Default phone app" sub="Done" trailing={<Icon name="check_circle" fill className="good" />} />
        <Row icon="contacts" title="Contacts and call log" sub="Allowed" trailing={<Icon name="check_circle" fill className="good" />} />
        <Row icon="notifications" title="Notifications" sub="Allowed" trailing={<Icon name="check_circle" fill className="good" />} />
      </Section>
      <Section title="Needed for the assistant">
        <Row icon="terminal" title="Shizuku" sub="Not running since the last restart" trailing={<Icon name="error" fill className="bad" />} />
        <Row icon="graphic_eq" title="Call audio test" sub="Not tested yet" trailing={next} />
        <Row icon="download" title="Speech models" sub="Not imported" trailing={next} onClick={() => go('offline')} />
      </Section>
      <div className="stack">
        <Button icon="play_arrow" kind="filled">Open Shizuku</Button>
        <Button onClick={() => go('home')}>Skip, just make calls</Button>
      </div>
    </Page>
  )
}

export function Settings({ go }) {
  return (
    <Page title="Settings" back="home" go={go} large>
      <Section title="Calls">
        <Row icon="support_agent" title="Call screening" sub="Unknown callers: screen automatically" trailing={next} onClick={() => go('screening-settings')} />
        <Row icon="voicemail" title="Take a message" sub="On for missed and declined calls" trailing={next} onClick={() => go('greetings')} />
        <Row icon="radio_button_checked" title="Call recording" sub="Unknown numbers" trailing={next} onClick={() => go('recording-settings')} />
        <Row icon="gavel" title="Recording rules by location" sub="Notice and consent" trailing={next} onClick={() => go('compliance')} />
        <Row icon="block" title="Spam and blocking" sub="5 rules" trailing={next} onClick={() => go('blocking')} />
      </Section>
      <Section title="Phone">
        <Row icon="location_on" title="Places and tags" sub="Tag calls by where you were" trailing={next} onClick={() => go('places')} />
        <Row icon="notifications_active" title="Sounds and vibration" sub="Ringtones, melodies, per person" trailing={next} onClick={() => go('sounds')} />
        <Row icon="screen_rotation" title="Gestures" sub="Flip to silence, answer style" trailing={next} onClick={() => go('gestures')} />
        <Row icon="photo_library" title="Portraits" sub="Photos, GIFs and videos for people" trailing={next} onClick={() => go('portraits')} />
        <Row icon="palette" title="Appearance" sub="Theme and favorites" trailing={next} onClick={() => go('appearance')} />
        <Row icon="watch" title="Watch and car" trailing={next} onClick={() => go('watch')} />
      </Section>
      <Section title="System">
        <Row icon="download" title="Offline data" sub="Spam lists and speech models" trailing={next} onClick={() => go('offline')} />
        <Row icon="check_circle" title="Setup status" trailing={next} onClick={() => go('setup')} />
      </Section>
    </Page>
  )
}

export function Blocking({ go }) {
  return (
    <Page title="Spam and blocking" go={go}>
      <Section>
        <SwitchRow icon="report" title="Warn about likely spam" sub="From your imported lists" />
        <SwitchRow icon="block" title="Block likely spam" sub="Blocked calls stay in history" />
        <SwitchRow icon="visibility_off" title="Block hidden numbers" initial={false} />
      </Section>
      <Section title="Rules, checked top to bottom">
        <Row icon="verified" title="Always allow contacts" sub="Built in" />
        <Row icon="repeat" title="Allow repeat callers" sub="Twice within 5 minutes" trailing={<Icon name="drag_indicator" />} onClick={() => go('rule')} />
        <Row icon="tag" title="Block prefix +1 900" trailing={<Icon name="drag_indicator" />} onClick={() => go('rule')} />
        <Row icon="bedtime" title="Screen unknown callers" sub="10 PM to 7 AM" trailing={<Icon name="drag_indicator" />} onClick={() => go('rule')} />
      </Section>
      <Section title="Blocked numbers">
        <Row icon="person_off" title="(212) 555-0199" trailing={<IconButton icon="close" label="Unblock" />} />
      </Section>
      <div className="stack"><Button icon="add" kind="filled" onClick={() => go('rule')}>Add rule</Button></div>
    </Page>
  )
}

export function Rule({ go }) {
  return (
    <Page title="New rule" back="blocking" go={go}>
      <h2 className="label">When a call matches</h2>
      <Chips wrap options={['Number starts with', 'Country', 'Not in contacts', 'Repeat caller']} />
      <input className="note-input" aria-label="Prefix" defaultValue="+1 900" />
      <h2 className="label">During</h2>
      <Chips wrap options={['Any time', 'Nights', 'Work hours', 'Custom']} />
      <h2 className="label">Then</h2>
      <Chips wrap options={['Block', 'Screen', 'Take message', 'Silence', 'Allow']} />
      <Banner icon="science">Would have matched 3 calls in the last 30 days.</Banner>
      <div className="stack"><Button icon="check" kind="filled" onClick={() => go('blocking')}>Save rule</Button></div>
    </Page>
  )
}

export function ScreeningSettings({ go }) {
  const speakTest = () => {
    try {
      if ('speechSynthesis' in window) {
        window.speechSynthesis.cancel()
        window.speechSynthesis.speak(new SpeechSynthesisUtterance('Hi, this call is being screened by SemanticDialer. Who is calling and why?'))
      }
    } catch {
      // Speech synthesis may be unavailable in headless environments.
    }
  }
  return (
    <Page title="Call screening" go={go}>
      <h2 className="label">Unknown callers</h2>
      <Choice label="Unknown callers" options={['Screen', 'Ask me', 'Ring']} />
      <h2 className="label">Likely spam</h2>
      <Choice label="Likely spam" initial={1} options={['Screen', 'Hang up', 'Ring']} />
      <Section title="Assistant">
        <Row icon="record_voice_over" title="Test Android TTS voice" sub="Real-time offline system voice" trailing={<IconButton icon="play_arrow" label="Test voice" onClick={speakTest} />} onClick={speakTest} />
        <Row icon="edit_note" title="What it says" sub="“Hi, this call is being screened…”" trailing={next} />
        <Row icon="quickreply" title="Reply pills" sub="Ranked live by Jev-Style-2B" trailing={next} />
      </Section>
      <Section title="Transcripts">
        <SwitchRow icon="notes" title="Show live transcript" />
        <SwitchRow icon="graphic_eq" title="Stitch screening audio on answer" />
      </Section>
      <div className="stack"><Button icon="play_arrow" onClick={() => go('screening')}>Try a sample call</Button></div>
    </Page>
  )
}

export function Greetings({ go }) {
  return (
    <Page title="Take a message" go={go}>
      <Section>
        <SwitchRow icon="phone_missed" title="Missed calls" sub="Answer after 25 seconds" />
        <SwitchRow icon="call_end" title="Declined calls" />
      </Section>
      <Section title="Greeting">
        <Row icon="radio_button_checked" title="My recording" sub="0:09" trailing={<IconButton icon="play_arrow" label="Play" />} />
        <Row icon="radio_button_unchecked" title="Spoken by the phone" sub="From text you type" />
        <Row icon="radio_button_unchecked" title="Different greeting for contacts" />
      </Section>
      <div className="stack"><Button icon="mic" kind="filled">Record a greeting</Button></div>
    </Page>
  )
}

export function RecordingSettings({ go }) {
  return (
    <Page title="Call recording" go={go}>
      <Banner icon="gavel" kind="warn">Some places require everyone’s consent. Check your local law.</Banner>
      <Section title="Record automatically">
        <SwitchRow icon="person_search" title="Numbers not in contacts" />
        <SwitchRow icon="contacts" title="All contacts" initial={false} />
        <Row icon="group" title="Selected contacts" sub="2 chosen" trailing={next} />
      </Section>
      <Section title="Notice and consent">
        <Row icon="location_on" title="Recording rules by location" sub="These come before the choices above" trailing={next} onClick={() => go('compliance')} />
      </Section>
      <Section title="After the call">
        <SwitchRow icon="notes" title="Make a transcript" />
        <SwitchRow icon="auto_awesome" title="Summarize" />
        <Row icon="auto_delete" title="Delete recordings after" sub="30 days" trailing={next} />
      </Section>
    </Page>
  )
}

export function Offline({ go }) {
  return (
    <Page title="Offline data" go={go}>
      <Banner icon="wifi_off">This app can’t go online. Import files you download yourself.</Banner>
      <Section title="On-device models (100% offline)">
        <Row icon="mic" title="Parakeet TDT v3 (STT)" sub="Loaded · real-time call & voicemail transcription" trailing={<Icon name="check_circle" fill className="good" />} />
        <Row icon="bolt" title="Jev-Style-2B (System 1)" sub="Loaded · fast triage labels & live screening pills" trailing={<Icon name="check_circle" fill className="good" />} />
        <Row icon="auto_awesome" title="Gemma 4 E2B (System 2)" sub="Loaded · summaries, action items & label refinement" trailing={<Icon name="check_circle" fill className="good" />} />
        <Row icon="record_voice_over" title="Android TTS voice" sub="Offline system voice" />
      </Section>
      <Section title="Number lists">
        <Row icon="list_alt" title="Spam list" sub="Imported 12 days ago · 41,200 numbers" trailing={<Icon name="upload_file" />} />
        <Row icon="badge" title="Caller names" sub="None" trailing={<Icon name="upload_file" />} />
      </Section>
      <Section title="Backup">
        <Row icon="save" title="Export everything" sub="Encrypted file" trailing={next} />
      </Section>
      <p className="footnote">Sample figures, for layout only.</p>
    </Page>
  )
}

export function Gestures({ go, opts, setOpt }) {
  return (
    <Page title="Gestures" go={go}>
      <Section title="Motion">
        <SwitchRow icon="screen_rotation" title="Flip to silence" sub="Place face down while ringing" />
        <SwitchRow icon="back_hand" title="Pocket protection" sub="Ignore touches when covered" />
        <SwitchRow icon="vibration" title="Lift to lower ringer" initial={false} />
      </Section>
      <h2 className="label">Answering calls</h2>
      <ButtonGroup label="Answering calls" choices={[['swipe', 'Swipe'], ['tap', 'Single tap']]} value={opts.answer} onChange={(v) => setOpt('answer', v)} />
      <div className="stack"><Button icon="visibility" onClick={() => go('incoming')}>Preview</Button></div>
    </Page>
  )
}

function Seeds({ title, value, onPick }) {
  return (
    <>
      <h2 className="label">{title}</h2>
      <div className="seeds" role="group" aria-label={title}>
        {SEEDS.map(([hex, name]) => (
          <button key={hex} type="button" aria-label={name} aria-pressed={value === hex} style={{ '--seed': hex }} onClick={() => onPick(hex)}>
            {value === hex && <Icon name="check" />}
          </button>
        ))}
      </div>
    </>
  )
}

export function Appearance({ go, opts, setOpt }) {
  const group = (title, key, choices) => (
    <>
      <h2 className="label">{title}</h2>
      <ButtonGroup label={title} choices={choices} value={opts[key]} onChange={(v) => setOpt(key, v)} />
    </>
  )
  return (
    <Page title="Appearance" go={go}>
      {group('Theme', 'theme', [['dark', 'Dark'], ['light', 'Light']])}
      <Seeds title="Color source" value={opts.seed} onPick={(hex) => setOpt('seed', hex)} />
      {opts.style === 'cmf' && <Seeds title="Second color" value={opts.seed2} onPick={(hex) => setOpt('seed2', hex)} />}
      <p className="footnote">On the phone, this would come from your wallpaper.</p>
      {group('Color style', 'style', STYLES.map(([id, name]) => [id, name.replace(' spot', '')]))}
      {group('Favorites', 'favorites', [['row', 'Scrolling row'], ['grid', 'Grid']])}
      {group('In-call buttons', 'incall', [['four', 'Four across'], ['two', 'Large pills']])}
    </Page>
  )
}

export function Watch({ go }) {
  return (
    <Page title="Watch" go={go}>
      <Banner icon="science">Concept only. What Wear OS gives us without a watch app is not yet checked.</Banner>
      <div className="watch">
        <Avatar name="Ada Okafor" size={56} />
        <b>Ada Okafor</b>
        <span>Incoming call</span>
        <div>
          <button type="button" className="end" aria-label="Decline"><Icon name="call_end" fill /></button>
          <button type="button" aria-label="Screen on phone"><Icon name="support_agent" fill /></button>
          <button type="button" className="call" aria-label="Answer"><Icon name="call" fill /></button>
        </div>
      </div>
      <Section title="On the watch">
        <SwitchRow icon="call" title="Answer and decline" />
        <SwitchRow icon="support_agent" title="Start screening on the phone" />
      </Section>
      <div className="stack"><Button icon="directions_car" onClick={() => go('car')}>See the car screen</Button></div>
    </Page>
  )
}

export function Car({ go }) {
  return (
    <Page title="Car" back="watch" go={go}>
      <Banner icon="science">Concept only. Android Auto draws its own call screen; our control over it is not yet checked.</Banner>
      <div className="car">
        <div>
          <Avatar name="Ada Okafor" size={52} />
          <p><b>Ada Okafor</b><span>Incoming call</span></p>
        </div>
        <div>
          <Button icon="call_end" kind="end">Decline</Button>
          <Button icon="call" kind="call">Answer</Button>
        </div>
      </div>
    </Page>
  )
}
