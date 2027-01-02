import { act } from 'react'
import { createRoot, type Root } from 'react-dom/client'
import { afterEach, beforeEach, expect, it, vi } from 'vitest'
import App from './App'

// Use synthetic responses to exercise the real routes without accessing provider services.
const npi = '1234567893'
const provider = { npi, firstName: 'Casey', lastName: 'Example', specialties: [], practiceAddresses: [] }
const sourceStatus = {
  NPPES: 'AVAILABLE', MEDICARE: 'MISSING', SIMULATED_EHR: 'AVAILABLE',
  SIMULATED_PAYER: 'AVAILABLE', SIMULATED_CLAIMS: 'UNAVAILABLE',
}
const missing = { selected: null, classification: 'MISSING', uncorroborated: false, evidence: [] }
const profile = { npi, sourceStatus, name: missing, credential: missing, specialties: [],
  locations: [], demonstration: { historicalEvidence: [] } }
const request = vi.fn<typeof fetch>()
let root: Root

// Render into an isolated DOM with controllable network and history state.
beforeEach(() => {
  vi.stubGlobal('IS_REACT_ACT_ENVIRONMENT', true)
  vi.stubGlobal('fetch', request.mockReset())
  vi.stubGlobal('scrollTo', vi.fn())
  document.body.replaceChildren(document.createElement('div'))
  root = createRoot(document.body.firstElementChild!)
})

// Release route listeners and pending effects before the next case.
afterEach(() => {
  act(() => root.unmount())
  vi.unstubAllGlobals()
})

// Exercise both direct links and navigation through the directory.
async function openPage(path = '/') {
  history.replaceState(null, '', path)
  await act(async () => root.render(<App/>))
}

// Fail immediately when a required control disappears.
function control(selector: string) {
  const element = document.querySelector<HTMLElement>(selector)
  if (!element) throw new Error('Missing control ' + selector)
  return element
}

// Let React process navigation and asynchronous API state after activation.
async function click(selector: string) {
  await act(async () => control(selector).click())
}

// Use the live form's native validation before dispatching a search.
function fill(name: string, value: string) {
  const input = control('input[name=' + name + ']') as HTMLInputElement
  input.value = value
}

// Confirm the source cap applies before filtering, even for an empty page.
it('rejects blank criteria and invalid state, then announces the server cap', async () => {
  await openPage()
  fill('specialty', '   ')
  fill('city', 'Example City')
  fill('state', 'IL')
  await click('button.primary')
  fill('specialty', 'Family Medicine')
  fill('state', 'Illinois')
  await click('button.primary')
  expect(request).not.toHaveBeenCalled()

  // Read the limit dynamically rather than inferring it from the result count.
  request.mockResolvedValueOnce(Response.json([], { headers: { 'X-NPPES-Search-Limit': '75' } }))
  fill('state', 'il')
  await click('button.primary')
  expect(request.mock.calls[0][0]).toContain('state=IL')
  expect(control('.limit').textContent).toContain('75 records before filtering')
  expect(control('.empty').textContent).toContain('No providers found')
})

// A valid NPI should navigate without losing the original form or issuing a second search.
it('validates the NPI and restores keyboard focus and results on Back', async () => {
  await openPage()
  await click('.modes button:last-child')
  fill('npi', '123x')
  await click('button.primary')
  expect(request).not.toHaveBeenCalled()

  // Navigate from a focused link and wait for the profile heading.
  request.mockResolvedValueOnce(Response.json(provider)).mockResolvedValueOnce(Response.json(profile))
  fill('npi', npi)
  await click('button.primary')
  const link = control('.view')
  link.focus()
  await click('.view')
  expect(document.activeElement).toBe(control('.profile h1'))
  expect(control('.sources').textContent).toContain('No record')

  // Browser history completes asynchronously in the DOM environment.
  await act(async () => {
    const back = new Promise(resolve => window.addEventListener('popstate', resolve, { once: true }))
    control('.back').click()
    await back
  })
  expect(document.activeElement).toBe(link)
  expect(request).toHaveBeenCalledTimes(2)
})

// Distinguish missing records from a failed request or broken response.
it('handles missing, unavailable and malformed registry responses', async () => {
  await openPage()
  await click('.modes button:last-child')
  fill('npi', npi)
  request.mockResolvedValueOnce(new Response(null, { status: 404 }))
    .mockResolvedValueOnce(new Response('private detail', { status: 502 }))
    .mockResolvedValueOnce(Response.json({ ...provider, practiceAddresses: [null] }))
  await click('button.primary')
  expect(control('.empty').textContent).toContain('No providers found')
  await click('button.primary')
  expect(control('.error').textContent).toContain('registry is unavailable')
  expect(document.body.textContent).not.toContain('private detail')
  await click('button.primary')
  expect(control('.error').textContent).toContain('unexpected response')
})

// Build source-attributed evidence without duplicating the fixture structure.
function finding(classification: string, original: string | null, simulated = false) {
  return { field: 'name', classification, evidence: [
    { source: simulated ? 'SIMULATED_EHR' : 'NPPES', original, normalized: original, simulated },
  ] }
}

// Keep review counts independent of supplementary information and synthetic evidence.
it('filters discrepancies and switches evidence groups with the keyboard', async () => {
  const real = { fields: [finding('CONFLICTING', 'Conflict'), finding('AMBIGUOUS', 'Uncertain'),
    finding('ADDITIONAL', 'Extra'), finding('MISSING', null)], locations: [], historicalEvidence: [] }
  const demonstration = { ...real, fields: [finding('EXACT', 'Synthetic only', true)] }
  request.mockResolvedValueOnce(Response.json({ npi, sourceStatus, real, demonstration }))
  await openPage('/providers/' + npi + '/comparison')
  expect(document.activeElement).toBe(control('.profile h1'))
  expect(control('.investigation').textContent).not.toContain('Synthetic only')
  expect(control('.overview').textContent).toContain('2 for review')

  // Verify that both review categories survive the combined filter.
  const select = control('select') as HTMLSelectElement
  select.value = 'review'
  act(() => { select.dispatchEvent(new Event('change', { bubbles: true })) })
  expect(document.querySelectorAll('.finding')).toHaveLength(2)
  await click('[data-category=ADDITIONAL]')
  expect(control('.finding').textContent).toContain('Extra')

  // Switching tabs resets filters without carrying real evidence into the demonstration.
  act(() => { control('#tab0').dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true })) })
  expect(document.activeElement).toBe(control('#tab1'))
  expect(control('.finding').textContent).toContain('Synthetic only')
  expect(control('.overview').textContent).toContain('0 for review')
  expect(control('.history').textContent).toContain('Unavailable')
})

// Reject malformed nested fields and misplaced synthetic observations before rendering.
it.each([null, finding('UNKNOWN', 'Invalid'), finding('EXACT', 'Synthetic only', true)])(
  'shows a recoverable error for invalid real evidence %j', async item => {
    const real = { fields: [item], locations: [], historicalEvidence: [] }
    request.mockResolvedValueOnce(Response.json({ npi, sourceStatus, real, demonstration: { ...real, fields: [] } }))
    await openPage('/providers/' + npi + '/comparison')
    expect(control('[role=alert]').textContent).toContain('Unable to load')
    expect(document.body.textContent).not.toContain('Synthetic only')
  },
)
