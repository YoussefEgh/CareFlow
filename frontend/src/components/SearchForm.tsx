import { useState, type FormEvent } from 'react'
import type { Search } from '../types/provider'
import Icon from './Icon'

// Allow the page to cancel outstanding requests when search criteria are cleared.
interface Props {
  busy: boolean
  onSearch: (query: Search) => void
  onClear: () => void
}

// Validate only the active search mode and submit identifiers as strings.
export default function SearchForm({ busy, onSearch, onClear }: Props) {
  const [byNpi, setByNpi] = useState(false)

  // Match backend validation while retaining punctuation in specialty and city names.
  function submit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault()
    const fields = new FormData(event.currentTarget)
    const read = (name: string) => String(fields.get(name) ?? '').trim()
    onSearch(byNpi ? { npi: read('npi') } : {
      specialty: read('specialty'), city: read('city'), state: read('state').toUpperCase(),
    })
  }

  // Discard outdated results when switching between the two lookup endpoints.
  function switchMode(next: boolean) {
    if (next === byNpi) return
    onClear()
    setByNpi(next)
  }

  // Native controls provide keyboard navigation and focus the first invalid field.
  return <form className="panel" onSubmit={submit} onReset={onClear} aria-label="Provider search">
    <div className="toolbar">
      <div className="modes" role="group" aria-label="Search by">
        <button type="button" aria-pressed={!byNpi} onClick={() => switchMode(false)}>
          <Icon name="care"/>Specialty &amp; location
        </button>
        <button type="button" aria-pressed={byNpi} onClick={() => switchMode(true)}>
          <Icon name="id"/>NPI
        </button>
      </div>
      <button className="clear" type="reset">Clear</button>
    </div>
    {/* Keep hidden criteria out of validation and the outgoing request. */}
    <div className={byNpi ? 'fields lookup' : 'fields'} key={String(byNpi)}>
      {byNpi ? <label>National Provider Identifier (NPI)
        <span><Icon name="id"/><input name="npi" placeholder="Enter 10-digit NPI" required
          inputMode="numeric" pattern="[0-9]{10}" title="Enter exactly 10 digits" /></span>
      </label> : <>
        <label>Specialty<span><Icon name="care"/><input name="specialty" required pattern=".*\S.*"
          placeholder="e.g. Cardiology" title="Enter a specialty" /></span></label>
        <label>City<span><Icon name="pin"/><input name="city" required pattern=".*\S.*"
          placeholder="Enter city" title="Enter a city" /></span></label>
        <label>State<span><Icon name="map"/><input name="state" required pattern="[a-zA-Z]{2}"
          placeholder="e.g. IL" title="Enter a two-letter state abbreviation" /></span></label>
      </>}
      <button className="primary" disabled={busy}>
        {busy ? <i className="spinner"/> : <Icon name="search"/>}{busy ? 'Searching…' : 'Search'}
      </button>
    </div>
  </form>
}
