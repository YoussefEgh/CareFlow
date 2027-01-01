import { Link } from 'react-router'
import { formatAddress, Phone } from './PracticeDetails'
import type { Provider } from '../types/provider'
import Icon from './Icon'

// Link each directory entry to its profile without hiding its practice details.
export default function ProviderResult({ provider }: { provider: Provider }) {
  const name = [provider.firstName, provider.lastName].filter(Boolean).join(' ') || 'Name unavailable'
  const specialties = provider.specialties.map(item => item.desc || item.code).filter(Boolean)

  // Keep profile and telephone links independently keyboard accessible.
  return <li className="provider">
    <div>
      <h3>{name}{provider.credential && ', ' + provider.credential}</h3>
      <p>NPI {provider.npi || 'unavailable'}</p>
      <div className="specialties">{specialties.length ? specialties.map((label, i) =>
        <span className="specialty" key={i}>{label}</span>) : 'Specialty unavailable'}</div>
    </div>
    {/* Keep each source-reported suite and number together. */}
    <div className="sites">
      {!provider.practiceAddresses.length && 'Practice address unavailable'}
      {provider.practiceAddresses.map((site, index) => {
        // Skip missing address parts without losing the associated phone number.
        const address = formatAddress([site.address_1, site.address_2, site.city, site.state, site.postal_code])
        const phone = site.telephone_number
        return <div key={index}><Icon name="pin"/><div>{address || 'Address unavailable'}<br/>
          {phone ? <Phone number={phone}/> : 'Phone unavailable'}
        </div></div>
      })}
    </div>
    {/* Avoid sending incomplete identifiers to the profile endpoint. */}
    {provider.npi && /^\d{10}$/.test(provider.npi)
      ? <Link className="view" to={'/providers/' + provider.npi} state={{ fromSearch: true }}
          aria-label={'View Profile for ' + name}>View Profile</Link>
      : <span>Profile unavailable</span>}
  </li>
}
