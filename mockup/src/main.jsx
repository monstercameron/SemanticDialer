import { createRoot } from 'react-dom/client'
import 'material-symbols/rounded.css'
import '@fontsource-variable/google-sans-flex/full.css'
import './theme.css'
import './adaptive.css'
import './portraits.css'
import './typography.css'
import './sound.css'
import './notes.css'
import './places.css'
import './workbench.css'
import App from './App.jsx'

createRoot(document.getElementById('root')).render(<App />)
