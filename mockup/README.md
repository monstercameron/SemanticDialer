# Smart Dialer design mockup

A clickable mockup for co-designing the dialer. All names, numbers and figures are invented.

Run from this folder:

```powershell
npm install
npm run dev
```

Then open http://localhost:5180.

| To change | Edit |
|---|---|
| Page list, titles, design questions | `src/pages.js` |
| Screens | `src/screens/` |
| Shared components | `src/ui.jsx` |
| Color generation, motion springs and shapes | `src/theme.js` |
| Component styling | `src/theme.css` |
| Sample data | `src/data.js` |
| Places, call tags and recording rules | `src/consent.js`, `src/whereabouts.jsx`, `src/screens/places.jsx` |
| Consent rules by region (information only, not legal advice) | `src/regions.js` |
| Call notes, transcripts and the sample calls | `src/screens/notes.jsx`, `src/calls.js` |
| Ringtones, vibration melodies and their playback | `src/sound.js`, `src/screens/sound.jsx` |
| Photo, GIF and video portraits (saved in the browser) | `src/portraits.jsx` |
| Typography portraits for people without a picture | `src/typography.jsx` |
| Devices, window size classes, which pages pair up | `src/devices.js` |
| Layout on wide, short and folding screens | `src/adaptive.css` |

Use **Device**, **Rotate** and **Open / Close** to change form factor, or **All devices** to compare.
The dp sizes are estimates until measured on a phone (see the comment in `src/devices.js`).

Notes typed in the right panel are saved in that browser only. Use "Copy all notes" to share them.
