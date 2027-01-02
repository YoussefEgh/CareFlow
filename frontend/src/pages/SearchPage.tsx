import { useRef, useState } from 'react'
import { searchProviders } from '../api/providers'
import type { Provider, Search } from '../types/provider'
import SearchForm from '../components/SearchForm'
import ProviderResult from '../components/ProviderResult'
import Icon from '../components/Icon'

// Keep result state local to the directory until the user clears or replaces a search.
export default function SearchPage() {
  const request = useRef<AbortController | null>(null)
  const [results, setResults] = useState<Provider[] | null>(null)
  const [notice, setNotice] = useState('')
  const [busy, setBusy] = useState(false)
  const [error, setError] = useState('')

  // Cancel stale responses before changing the displayed search.
  function clear() {
    request.current?.abort()
    setResults(null)
    setNotice('')
    setError('')
    setBusy(false)
  }

  // Update the directory only while this request still owns the results.
  async function search(query: Search) {
    clear()
    const controller = new AbortController()
    request.current = controller
    setBusy(true)
    // Respect cancellation even if the browser has already received the response.
    try {
      const { providers, limit } = await searchProviders(query, controller.signal)
      // Avoid implying that a filtered page includes every registry match.
      if (controller.signal.aborted) return
      setResults(providers)
      setNotice('npi' in query ? '' : limit
        ? 'NPPES returns up to ' + limit + ' records before filtering. More matches may exist.'
        : 'Results may be incomplete. Narrow your search for more specific matches.')
    } catch (reason) {
      // Keep network problems distinct from a successful empty lookup.
      if (!controller.signal.aborted) {
        setError(reason instanceof Error && !(reason instanceof TypeError || reason instanceof SyntaxError)
          ? reason.message : 'Unable to reach the provider directory. Check your connection and retry.')
      }
    } finally {
      // A previous lookup must not dismiss the next loading indicator.
      if (!controller.signal.aborted) setBusy(false)
    }
  }

  // Announce changes without moving keyboard focus away from the form.
  const summary = busy ? 'Searching NPPES…' : results === null ? 'Ready to search'
    : results.length ? results.length + (results.length === 1 ? ' provider found' : ' providers found')
    : 'No providers found'

  // Separate the query controls from the live directory results.
  return <main id="search">
    <h1 tabIndex={-1}>Provider search</h1>
    <p>Find individual providers by specialty and location or by NPI.</p>
    <SearchForm busy={busy} onSearch={search} onClear={clear}/>
    <section aria-labelledby="results">
      <div className="heading"><h2 id="results">Search results</h2>
        <span>Source <strong>NPPES</strong></span>
      </div>
      <div role="status" className="sr">{error || summary} {notice}</div>
      {notice && <p className="limit">{notice}</p>}
      {/* The initial, empty and failure states each offer a clear next step. */}
      {results?.length ? <>
        <p className="count">{summary}</p>
        <ul className="panel">{results.map((provider, index) =>
          <ProviderResult key={provider.npi ?? index} provider={provider}/>)}</ul>
      </> : <div className={'panel empty' + (error ? ' error' : '')}>
        <div className="symbol">{busy ? <i className="spinner"/> : <Icon name={results ? 'search' : 'people'}/>}</div>
        <h3>{error ? 'Search unavailable' : summary}</h3>
        {!busy && <p>{error || (results ? 'Check the NPI or try a different specialty or location.'
          : 'Enter your search criteria above to see matching providers.')}</p>}
      </div>}
    </section>
  </main>
}
