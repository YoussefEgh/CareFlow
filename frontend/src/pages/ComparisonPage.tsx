import { useState, type KeyboardEvent } from 'react'
import { availability, type Comparison, type Evidence, type Finding, type LocationFinding } from '../types/provider'
import { formatAddress, formatPhone, Phone } from '../components/PracticeDetails'

// Explain server classifications without inferring which source is correct.
const rules = {
  EXACT: ['Exact', 'Both sources report the same value.'],
  FORMAT_EQUIVALENT: ['Format equivalent', 'The reported values agree after normalization.'],
  CONFLICTING: ['Conflicting', 'The values disagree. Neither source is presumed correct.'],
  AMBIGUOUS: ['Ambiguous', 'There is insufficient evidence to confirm a match.'],
  ADDITIONAL: ['Additional', 'One source reports extra information, such as another practice.'],
  MISSING: ['Missing', 'One or both sources lack a value for this comparison.'],
}

// Group supplied classifications without reinterpreting source evidence.
const categories = {
  agreements: 'Agreements', ADDITIONAL: 'Additional', CONFLICTING: 'Conflicts',
  AMBIGUOUS: 'Ambiguous', MISSING: 'Missing',
}

// Keep location context on phone findings when the address row is filtered out.
interface Row extends Finding {
  site?: LocationFinding
  title: string
}

// Use stable source identifiers for both the column headers and their observations.
const sources: Record<string, string> = {
  NPPES: 'NPPES', MEDICARE: 'Medicare', SIMULATED_EHR: 'EHR', SIMULATED_PAYER: 'Payer', SIMULATED_CLAIMS: 'Claims',
}

// Expose reported and normalized values while retaining the original phone spelling for inspection.
function Observation({ item, field }: { item: Evidence; field: string }) {
  // Address components use the same delimiter as the unified profile.
  function display(value: string | null) {
    if (!value) return 'Not reported'
    if (field === 'address') return formatAddress(value.split('|')) || 'Not reported'
    return field === 'phone' ? formatPhone(value) : value
  }

  // Reveal changed spellings even when phone or address formatting masks the difference.
  const changed = item.original !== item.normalized && item.normalized != null
  const masked = changed && display(item.original) === display(item.normalized)
  return <div className="observation">
    <span>{changed ? 'Original' : 'Reported value'}</span>
    <strong>{display(item.original)}</strong>
    {masked && <small>Reported as {item.original}</small>}
    {item.taxonomyCode && <small>Reported code · {item.taxonomyCode}</small>}
    {changed && <><span>→ Normalized</span><div>{masked ? item.normalized : display(item.normalized)}</div></>}
    {item.canonicalCode && item.canonicalCode !== item.taxonomyCode && <small>Canonical code · {item.canonicalCode}</small>}
    {item.sourceDate && <small>{item.sourceDate}</small>}
    {/* Preserve exact source strings independently of display formatting. */}
    <details><summary>Raw evidence</summary>
      <p>Original · {item.original || 'Not reported'}</p>
      {changed && <p>Normalized · {item.normalized}</p>}
    </details>
  </div>
}

// Attribute each observation by source even when the API returns a different ordering.
function EvidenceCell({ row, source, status }: {
  row: Row; source: string; status: Comparison['sourceStatus'][string]
}) {
  const items = row.evidence.filter(item => item.source === source)
  const location = row.site?.evidence.find(item => item.source === source)
  const address = row.site?.addresses.find(item => item.source === source)?.original

  // Keep phone context visible and avoid suggesting a comparison for an unmatched location.
  return <div className="evidenceCell">
    <h4>{sources[source]}</h4>
    {status !== 'AVAILABLE' ? <p>{availability[status]}</p> : <>
      {row.field === 'phone' && address && <p>{formatAddress(address.split('|'))}</p>}
      {items.length ? items.map((item, i) => <Observation key={i} item={item} field={row.field}/>)
        : <p>No corresponding evidence</p>}
      {row.field === 'address' && location?.suppressed && <p>Address line 2 suppressed</p>}
      {row.field === 'address' && location && !row.site?.phone && <p>Phone · {location.phone
        ? <Phone number={location.phone}/> : 'Not reported'} (not compared)</p>}
    </>}
  </div>
}

// Keep keyboard focus and selection together for the two evidence tabs.
export default function ComparisonPage({ comparison }: { comparison: Comparison }) {
  const [demo, setDemo] = useState(false)

  // Switch between the two tabs with standard keyboard controls.
  function move(event: KeyboardEvent<HTMLDivElement>) {
    if (!['ArrowLeft', 'ArrowRight', 'Home', 'End'].includes(event.key)) return
    event.preventDefault()
    const next = event.key === 'End' || (event.key !== 'Home' && !demo)
    setDemo(next)
    event.currentTarget.querySelectorAll('button')[Number(next)].focus()
  }

  // Remount the findings when switching tabs so filters never carry between evidence groups.
  return <>
    <div className="profileTitle"><div><h1 tabIndex={-1}>Source comparison</h1><p>NPI {comparison.npi}</p></div></div>
    <div className="tabs" role="tablist" aria-label="Evidence type" onKeyDown={move}>
      {['Real sources', 'Demonstration · Simulated'].map((label, i) =>
        <button role="tab" key={label} id={'tab' + i} aria-controls="findings"
          aria-selected={demo === Boolean(i)} tabIndex={demo === Boolean(i) ? 0 : -1}
          onClick={() => setDemo(Boolean(i))}>{label}</button>)}
    </div>
    <section role="tabpanel" id="findings" aria-labelledby={'tab' + Number(demo)} tabIndex={0}>
      <Findings key={String(demo)} comparison={comparison} demo={demo}/>
    </section>
  </>
}

// Count only backend findings in the active group, including separately classified phones.
function Findings({ comparison, demo }: { comparison: Comparison; demo: boolean }) {
  const [filter, setFilter] = useState('all')
  const group = demo ? comparison.demonstration : comparison.real
  const columns = demo ? ['SIMULATED_EHR', 'SIMULATED_PAYER'] : ['NPPES', 'MEDICARE']
  const status = comparison.sourceStatus
  const rows: Row[] = group.fields.map(field => ({ ...field, title: field.field }))

  // Preserve the backend's practice groupings and number them before filtering.
  group.locations.forEach((site, index) => {
    const title = 'Practice ' + (index + 1)
    rows.push({ title, field: 'address', classification: site.classification, evidence: site.addresses, site })
    if (site.phone) rows.push({ ...site.phone, title: title + ' · Phone', site })
  })

  // Only conflicts and uncertain matches need investigation. Missing values are completeness gaps.
  function matches(row: Row, key: string) {
    const rule = row.classification
    if (key === 'review') return rule === 'CONFLICTING' || rule === 'AMBIGUOUS'
    if (key === 'agreements') return rule === 'EXACT' || rule === 'FORMAT_EQUIVALENT'
    return key === 'all' || key === rule
  }
  // Collect all classification totals and the visible subset in one pass.
  const counts: Record<string, number> = {}
  const visible = rows.filter(row => {
    counts[row.classification] = (counts[row.classification] ?? 0) + 1
    return matches(row, filter)
  })
  // Derive combined categories from the totals without scanning rows again.
  const count = (key: string) => counts[key] ?? 0
  counts.review = count('CONFLICTING') + count('AMBIGUOUS')
  counts.agreements = count('EXACT') + count('FORMAT_EQUIVALENT')

  // Show source availability separately from field-level gaps.
  return <div className="investigation">
    {demo && <p className="demo panel">Simulated EHR, payer and claims data are excluded from real findings.</p>}
    <div className="sources">{columns.map(source =>
      <span key={source}>{sources[source]} · {availability[status[source]]}</span>)}</div>
    <div className="panel overview">
      <div><h2>Findings summary</h2>
        <p>{rows.length} findings · {count('review')} for review · Completeness gaps: {count('MISSING')}</p>
      </div>
      <label>Filter findings
        <select value={filter} onChange={event => setFilter(event.target.value)}>
          <option value="all">All findings</option>
          <option value="review">Requires review ({count('review')})</option>
          <option value="agreements">Agreements ({count('agreements')})</option>
          {Object.entries(rules).map(([key, [label]]) =>
            <option key={key} value={key}>{label} ({count(key)})</option>)}
        </select>
      </label>
      {/* Selecting an active card again restores the full list. */}
      <div className="summaryCards" role="group" aria-label="Filter by finding category">
        {Object.entries(categories).map(([key, label]) =>
          <button key={key} data-category={key} aria-pressed={filter === key}
            onClick={() => setFilter(filter === key ? 'all' : key)}>
            <span>{label}</span><strong>{count(key)}</strong>
          </button>)}
      </div>
    </div>
    <p role="status">{!rows.length ? 'No comparison findings are available. Check the source statuses above.'
      : visible.length ? 'Showing ' + visible.length + ' of ' + rows.length + ' findings' : 'No findings match this filter.'}</p>
    {/* Repeat column labels so attribution remains visible in narrow layouts. */}
    {visible.map((row, index) => <article className="panel finding" key={row.title + filter + index}>
      <div className="decision">
        <h3>{row.title}</h3>
        <span className="badge" data-rule={row.classification}>{rules[row.classification][0]}</span>
        <p>{rules[row.classification][1]}</p>
      </div>
      {columns.map(source => <EvidenceCell key={source} source={source} row={row} status={status[source]}/>)}
    </article>)}
    {/* Keep historical activity outside the current practice findings and their counts. */}
    {demo && <section className="panel history">
      <h2>Simulated claims · {availability[status.SIMULATED_CLAIMS]}</h2>
      <p>Historical activity does not establish current practice.</p>
      {group.historicalEvidence.map((item, i) =>
        <p key={i}>{item.sourceDate || 'Date unavailable'} · {item.original}</p>)}
    </section>}
  </div>
}
