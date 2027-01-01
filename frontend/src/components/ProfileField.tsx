import type { ProfileValue } from '../types/provider'
import { formatAddress, Phone } from './PracticeDetails'

// Preserve unresolved classifications even when no preferred value was returned.
function status(value: ProfileValue) {
  // Disputed fields need their own review labels.
  if (value.classification === 'CONFLICTING') return 'Conflicting'
  if (value.classification === 'AMBIGUOUS') return 'Ambiguous'
  // A selected single-source value remains usable even with a missing counterpart.
  if (!value.selected) return 'Unavailable'
  return value.uncorroborated ? 'Uncorroborated' : 'Corroborated'
}

// Display source alternatives without choosing between conflicting reports.
export default function ProfileField({ value, kind }: {
  value: ProfileValue; kind: 'Name' | 'Credential' | 'Specialty' | 'Address' | 'Phone'
}) {
  const badge = status(value)
  const sources = value.evidence.filter(item => !item.simulated)
  const labels = [...new Set(sources.map(item => item.source === 'MEDICARE' ? 'Medicare' : item.source))]

  // Decode only the address separators used by the backend.
  function display(text: string) {
    if (kind === 'Address') return formatAddress(text.split('|'))
    if (kind === 'Phone') return <Phone number={text}/>
    return text
  }

  // Keep source attribution next to the selected value or each unresolved alternative.
  return <div className="field">
    <div className="meta"><span>{kind}</span><span className="badge" data-status={badge}>{badge}</span></div>
    {value.selected ? <>
      <strong className={kind === 'Specialty' ? 'specialty' : undefined}>{display(value.selected)}</strong>
      <p>{labels.join(' · ')}</p>
    </> : sources.length ? sources.map((item, i) =>
      <p key={i}>{item.source} · <strong>{item.original ? display(item.original) : 'Unavailable'}</strong></p>)
      : <p>No value reported</p>}
  </div>
}
