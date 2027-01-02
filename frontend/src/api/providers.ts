import type { Comparison, Profile, Provider, Search } from '../types/provider'
import { isDetails, isProvider } from './validation'

// Keep a missing profile distinct from an unavailable directory.
export async function getProviderDetails(npi: string, view: 'profile' | 'comparison',
  signal: AbortSignal): Promise<Profile | Comparison | null> {
  const response = await fetch('/api/providers/' + npi + '/' + view, { signal })
  // A missing record can also arrive as a successful response with missing source statuses.
  if (response.status === 404) return null
  // Reject failed requests before reading any provider information.
  if (!response.ok) throw new Error('Profile unavailable')
  const profile: unknown = await response.json()
  // Only display the provider identified by the current route.
  if (!isDetails(profile, npi, view)) throw new Error('Unexpected provider response')
  return profile
}

// Present a single NPI lookup and a directory search as the same result list.
export async function searchProviders(search: Search, signal: AbortSignal): Promise<{ providers: Provider[]; limit?: number }> {
  const byNpi = 'npi' in search
  const suffix = byNpi ? '/' + search.npi : '?' + new URLSearchParams(search)
  const response = await fetch('/api/providers' + suffix, { signal })

  // An unknown NPI is an empty result, while service failures need a retry.
  if (byNpi && response.status === 404) return { providers: [] }
  // Hide internal error bodies and give the administrator a useful next step.
  if (!response.ok) {
    const messages: Record<number, string> = {
      400: 'Check your search details and try again.',
      502: 'The NPPES registry is unavailable. Try again shortly.',
    }
    throw new Error(messages[response.status] ?? 'Provider search is unavailable. Try again shortly.')
  }

  // Reject unexpected responses before rendering any directory entries.
  const data: unknown = await response.json()
  const providers = byNpi ? [data] : data
  if (!Array.isArray(providers) || !providers.every(isProvider) || (byNpi && providers[0].npi !== search.npi)) {
    throw new Error('The directory returned an unexpected response. Please retry.')
  }
  // The registry cap applies before local filtering and cannot establish a total match count.
  const limit = Number(response.headers.get('X-NPPES-Search-Limit'))
  return { providers, limit: !byNpi && Number.isSafeInteger(limit) && limit > 0 ? limit : undefined }
}
