import { useEffect, useRef, useState } from 'react'
import { Link, useLocation, useNavigate, useParams } from 'react-router'
import { getProviderDetails } from '../api/providers'
import { availability, type Comparison, type Profile } from '../types/provider'
import ComparisonPage from './ComparisonPage'
import ProfileField from '../components/ProfileField'
import Icon from '../components/Icon'

// Share loading and navigation across the two provider routes without fetching both resources.
export default function ProfilePage({ view }: { view: 'profile' | 'comparison' }) {
  const { npi = '' } = useParams()
  const navigate = useNavigate()
  const location = useLocation()
  const [profile, setProfile] = useState<Profile | Comparison | null>()
  const [error, setError] = useState('')
  const main = useRef<HTMLElement>(null)

  // Announce the destination without interrupting someone who already moved to a control.
  useEffect(() => {
    const region = main.current
    if (!region || (region.contains(document.activeElement) && document.activeElement !== region)) return
    const destination = region.querySelector<HTMLElement>('h1') ?? region
    destination.focus()
  }, [profile, error])

  // Reset the viewport and reject invalid deep links before contacting the backend.
  useEffect(() => {
    window.scrollTo(0, 0)
    document.title = view === 'profile' ? 'Provider profile | CareFlow' : 'Source comparison | CareFlow'
    const controller = new AbortController()
    // Avoid requesting malformed provider identifiers.
    if (!/^\d{10}$/.test(npi)) {
      setError('Enter a valid 10-digit NPI in the directory.')
    } else {
      // Ignore navigation cancellations and hide raw service errors.
      getProviderDetails(npi, view, controller.signal).then(setProfile).catch(() => {
        if (!controller.signal.aborted) setError('Unable to load this ' + view + '. Check your connection and try again.')
      })
    }
    // Restore the directory title when leaving this profile.
    return () => {
      controller.abort()
      document.title = 'Provider search | CareFlow'
    }
  }, [npi, view])

  // Direct links return to the directory even without a previous history entry.
  return <main className="profile" ref={main} tabIndex={-1} aria-label={'Provider ' + view}>
    {location.state?.fromProfile || location.state?.fromSearch
      ? <button className="back" onClick={() => navigate(-1)}>← Back to {view === 'comparison' ? 'profile' : 'results'}</button>
      : view === 'comparison' && /^\d{10}$/.test(npi) ? <Link className="back" to={'/providers/' + npi}>← Provider profile</Link>
      : <Link className="back" to="/">← Provider search</Link>}
    {error ? <p role="alert" className="panel message">{error}</p>
      : profile === undefined ? <p className="panel message" role="status"><i className="spinner"/> Loading {view}…</p>
      : profile === null ? <p role="status" className="panel message">No provider found for NPI {npi}.</p>
      : 'real' in profile ? <ComparisonPage comparison={profile}/> : <ProfileDetails profile={profile}/>}
  </main>
}

// Present real provider information independently of demonstration availability.
function ProfileDetails({ profile }: { profile: Profile }) {
  const { NPPES, MEDICARE } = profile.sourceStatus
  const available = NPPES === 'AVAILABLE' || MEDICARE === 'AVAILABLE'
  const missing = NPPES === 'MISSING' && MEDICARE === 'MISSING'

  // Show identity and availability even when a source cannot supply evidence.
  return <>
    <div className="profileTitle">
      <div><h1 tabIndex={-1}>Provider profile</h1><p>NPI {profile.npi}</p></div>
      <div className="sources"><span>NPPES · {availability[NPPES]}</span><span>Medicare · {availability[MEDICARE]}</span></div>
      <Link className="compareLink primary" to="comparison" state={{ fromProfile: true }}>Compare Sources</Link>
    </div>
    {!available ? <p className="panel message" role="status">{missing
      ? 'No provider record found in NPPES or Medicare.' : 'Provider information is unavailable. Please try again later.'}</p>
      : <>
        {/* Separate identity, specialty and practice evidence so each status has a clear scope. */}
        <section className="panel identity" aria-label="Provider identity">
          <ProfileField kind="Name" value={profile.name}/>
          <ProfileField kind="Credential" value={profile.credential}/>
        </section>
        <div className="profileGrid">
          <section className="panel">
            <h2><Icon name="care"/>Specialties</h2>
            {profile.specialties.length ? profile.specialties.map((value, i) =>
              <ProfileField key={i} kind="Specialty" value={value}/>) : <p className="message">Specialties unavailable</p>}
          </section>
          <section className="panel">
            <h2><Icon name="pin"/>Practice locations</h2>
            {/* Preserve the backend's grouping of addresses, suites and phones. */}
            {profile.locations.length ? profile.locations.map((site, i) =>
              <article key={i} aria-label={'Practice ' + (i + 1)}>
                <ProfileField kind="Address" value={site.address}/>
                <ProfileField kind="Phone" value={site.phone}/>
              </article>) : <p className="message">Practice locations unavailable</p>}
          </section>
        </div>
      </>}
    {/* Isolate synthetic source availability and historical activity from real findings. */}
    <details className="demo panel">
      <summary>Simulated evidence · Demonstration only</summary>
      <p>Excluded from the unified provider profile.</p>
      {Object.entries(profile.sourceStatus).filter(([key]) => key.startsWith('SIMULATED_')).map(([key, state]) =>
        <p key={key}>{key.slice('SIMULATED_'.length)} · {availability[state]}</p>)}
      {profile.demonstration.historicalEvidence.map((item, i) =>
        <p key={i}>Simulated claims · {item.sourceDate} · {item.original}</p>)}
    </details>
  </>
}
