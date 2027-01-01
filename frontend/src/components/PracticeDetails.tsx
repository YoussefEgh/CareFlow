// Format ZIP+4 without altering the source data or dropping leading zeroes.
export function formatAddress(parts: (string | null)[]) {
  const [street, suite, city, state, postal] = parts
  const zip = postal?.replace(/^(\d{5})(\d{4})$/, '$1-$2')
  return [street, suite, city, [state, zip].filter(Boolean).join(' ')].filter(Boolean).join(', ')
}

// Format ordinary North American numbers without stripping extensions or foreign prefixes.
export function formatPhone(number: string) {
  const digits = number.replace(/[().\s-]/g, '')
  return /^(?:\+?1)?\d{10}$/.test(digits)
    ? digits.slice(-10).replace(/^(\d{3})(\d{3})(\d{4})$/, '($1) $2-$3') : number
}

// Keep the original dialing target independent of the display format.
export function Phone({ number }: { number: string }) {
  return <a href={'tel:' + number.replace(/[^+0-9]/g, '')}>{formatPhone(number)}</a>
}
