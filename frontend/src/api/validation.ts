import { availability, classifications, type Comparison, type Profile, type Provider } from '../types/provider'

// Treat JSON as unknown until the fields used by the interface have been checked.
function record(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

// Accept missing optional text while rejecting objects that React cannot render.
function text(value: unknown) {
  return value == null || typeof value === 'string'
}

// Validate the collection before allowing components to iterate over its entries.
function list(value: unknown, valid: (item: unknown) => boolean) {
  return Array.isArray(value) && value.every(valid)
}

// Verify each search result, including its nested specialty and practice data.
export function isProvider(value: unknown): value is Provider {
  return record(value) && text(value.npi) && text(value.firstName) && text(value.lastName) && text(value.credential)
    && list(value.specialties, item => record(item) && text(item.code) && text(item.desc))
    && list(value.practiceAddresses, site => record(site) && text(site.address_1) && text(site.address_2)
      && text(site.city) && text(site.state) && text(site.postal_code) && text(site.telephone_number))
}

// Reject unknown decisions before indexing the classification labels.
function classified(item: unknown): item is Record<string, unknown> {
  return record(item) && classifications.some(rule => rule === item.classification)
}

// Check both provenance markers before admitting an observation to either group.
function attributed(item: unknown, demo: boolean): item is Record<string, unknown> {
  return record(item) && item.simulated === demo && typeof item.source === 'string'
    && (demo ? ['SIMULATED_EHR', 'SIMULATED_PAYER', 'SIMULATED_CLAIMS'] : ['NPPES', 'MEDICARE']).includes(item.source)
}

// Validate the values used for display, normalization and raw evidence.
function evidence(items: unknown, demo: boolean) {
  return list(items, item => attributed(item, demo) && text(item.original) && text(item.normalized)
    && text(item.sourceDate) && text(item.taxonomyCode) && text(item.canonicalCode))
}

// Keep simulated observations out of consolidated values.
function field(item: unknown) {
  return classified(item) && text(item.selected) && typeof item.uncorroborated === 'boolean'
    && evidence(item.evidence, false)
}

// Check each source pair and its optional location-specific phone comparison.
function group(value: unknown, demo: boolean) {
  const finding = (item: unknown) => classified(item) && typeof item.field === 'string' && evidence(item.evidence, demo)
  return record(value) && list(value.fields, finding) && evidence(value.historicalEvidence, demo)
    && list(value.locations, site => classified(site) && evidence(site.addresses, demo)
      && list(site.evidence, item => attributed(item, demo) && text(item.phone) && typeof item.suppressed === 'boolean')
      && (site.phone == null || finding(site.phone)))
}

// Validate the requested resource before the shared route dispatches to either page.
export function isDetails(value: unknown, npi: string, view: 'profile' | 'comparison'): value is Profile | Comparison {
  if (!record(value) || value.npi !== npi) return false
  const status = value.sourceStatus
  // Require explicit availability so an outage cannot appear as a missing record.
  if (!record(status) || !['NPPES', 'MEDICARE', 'SIMULATED_EHR', 'SIMULATED_PAYER', 'SIMULATED_CLAIMS']
    .every(key => typeof status[key] === 'string' && Object.hasOwn(availability, status[key]))) return false
  // Comparison and profile responses share metadata but have different nested evidence.
  if (view === 'comparison') return group(value.real, false) && group(value.demonstration, true)
  return !('real' in value) && field(value.name) && field(value.credential) && list(value.specialties, field)
    && list(value.locations, site => record(site) && field(site.address) && field(site.phone))
    && record(value.demonstration) && evidence(value.demonstration.historicalEvidence, true)
}
