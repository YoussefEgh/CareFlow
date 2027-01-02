// Keep each telephone number associated with the practice that reported it.
export interface Practice {
  address_1: string | null
  address_2: string | null
  city: string | null
  state: string | null
  postal_code: string | null
  telephone_number: string | null
}

// Mirror the search DTO and its embedded NPPES taxonomy fields.
export interface Provider {
  npi: string | null
  firstName: string | null
  lastName: string | null
  credential: string | null
  specialties: { code: string | null; desc: string | null }[]
  practiceAddresses: Practice[]
}

// Keep mutually exclusive search criteria out of each other's requests.
export type Search = { npi: string } | { specialty: string; city: string; state: string }

// Preserve attribution when the backend withholds a disputed value.
export interface Evidence {
  source: string
  original: string | null
  normalized: string | null
  taxonomyCode: string | null
  canonicalCode: string | null
  simulated: boolean
  sourceDate: string | null
}

// Use the server's classification for each independent comparison.
export interface Finding {
  field: string
  classification: ProfileValue['classification']
  evidence: Evidence[]
}

// Retain phone observations even when no other source reported the same practice.
export interface LocationFinding {
  classification: Finding['classification']
  addresses: Evidence[]
  evidence: { source: string; phone: string | null; suppressed: boolean }[]
  phone: Finding | null
}

// Separate historical claims from current field and location comparisons.
export interface ComparisonGroup {
  fields: Finding[]
  locations: LocationFinding[]
  historicalEvidence: Evidence[]
}

// Consume only the attributed findings needed by the investigation screen.
export interface Comparison {
  npi: string
  sourceStatus: Profile['sourceStatus']
  real: ComparisonGroup
  demonstration: ComparisonGroup
}

// Use consistent labels for an absent record and an unsuccessful lookup.
export const availability = { AVAILABLE: 'Available', MISSING: 'No record', UNAVAILABLE: 'Unavailable' }

// Share supported decisions between runtime checks and TypeScript.
export const classifications = ['EXACT', 'FORMAT_EQUIVALENT', 'ADDITIONAL', 'MISSING', 'CONFLICTING', 'AMBIGUOUS'] as const

// Render the backend decision independently from whether another source confirmed it.
export interface ProfileValue {
  selected: string | null
  classification: typeof classifications[number]
  uncorroborated: boolean
  evidence: Evidence[]
}

// Keep each location paired with its own phone and isolate demonstration evidence.
export interface Profile {
  npi: string
  sourceStatus: Record<string, 'AVAILABLE' | 'MISSING' | 'UNAVAILABLE'>
  name: ProfileValue
  credential: ProfileValue
  specialties: ProfileValue[]
  locations: { address: ProfileValue; phone: ProfileValue }[]
  demonstration: { historicalEvidence: Evidence[] }
}
