import { createRoot } from 'react-dom/client'
import App from './App'
import './styles/app.css'

// Mount the directory in the Vite entry page.
createRoot(document.getElementById('root')!).render(<App />)
