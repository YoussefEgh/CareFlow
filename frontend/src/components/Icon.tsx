// Share stroke icons across controls without adding an icon library.
const paths = {
  search: 'M17 17l5 5 M19 10.5a8.5 8.5 0 1 1-17 0 8.5 8.5 0 1 1 17 0',
  pin: 'M20 10c0 5-8 12-8 12S4 15 4 10a8 8 0 1 1 16 0 M15 10a3 3 0 1 1-6 0 3 3 0 1 1 6 0',
  id: 'M3 4h18v16H3z M6 16q3-5 6 0 M11 10a2 2 0 1 1-4 0 2 2 0 1 1 4 0 M15 9h3m-3 4h3',
  care: 'M4 3v5a5 5 0 0 0 10 0V3M4 3h2m8 0h-2M9 13v2a5 5 0 0 0 10 0v-3m2-2a2 2 0 1 1-4 0 2 2 0 1 1 4 0',
  people: 'M2 21v-2a6 6 0 0 1 6-6h2a6 6 0 0 1 6 6v2 M13 6a4 4 0 1 1-8 0 4 4 0 1 1 8 0 M16 3a4 4 0 0 1 0 7m2 4q4 1 4 7',
  check: 'M5 12l4 4L19 6',
  down: 'M6 9l6 6 6-6',
  map: 'M2 5l7-3 6 3 7-3v17l-7 3-6-3-7 3zM9 2v17m6-14v17',
}

// Leave accessible names to the surrounding text or control.
export default function Icon({ name }: { name: keyof typeof paths }) {
  return <svg aria-hidden="true" viewBox="0 0 24 24" width="20" height="20" fill="none"
    stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"><path d={paths[name]} /></svg>
}
