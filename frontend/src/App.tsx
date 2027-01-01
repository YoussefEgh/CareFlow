import { BrowserRouter, Link, Route, Routes, useMatch } from 'react-router'
import ProfilePage from './pages/ProfilePage'
import Icon from './components/Icon'
import SearchPage from './pages/SearchPage'

// Use browser history for shareable provider links and native back navigation.
export default function App() {
  return <BrowserRouter><Directory /></BrowserRouter>
}

// Keep the search mounted so returning preserves results and entered criteria.
function Directory() {
  const profile = useMatch('/providers/:npi/*')
  return <>
    <header><nav aria-label="Main">
      <Link className="brand" to="/" aria-label="CareFlow home">
        <svg width="36" height="36" viewBox="0 0 36 36" aria-hidden="true">
          <path fill="#52e0cd" d="M12 2h12v10h10v12H24v10H12V24H2V12h10z"/>
          <path d="M2 18h9l3-6 5 12 3-6h12" stroke="#102c49" strokeWidth="2.6" fill="none"/>
        </svg>CareFlow
      </Link>
      <Link className="current" to="/" aria-current={profile ? undefined : 'page'}><Icon name="people"/>Provider directory</Link>
      <span className="workspace">Administration</span>
    </nav></header>
    <div hidden={!!profile}><SearchPage /></div>
    <Routes>
      <Route path="/providers/:npi" element={<ProfilePage key={profile?.pathname} view="profile" />} />
      <Route path="/providers/:npi/comparison" element={<ProfilePage key={profile?.pathname} view="comparison" />} />
      <Route path="*" element={null} />
    </Routes>
  </>
}
