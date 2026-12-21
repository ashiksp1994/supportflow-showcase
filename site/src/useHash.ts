import { useSyncExternalStore } from 'react'

// The page's address after "#" (e.g. "code/support/sla/..."), re-read whenever it changes.
// useSyncExternalStore subscribes React to something outside React (here the browser's location), so the
// component re-renders on back/forward and on clicks on <a href="#...">, with no router library.
const subscribe = (onChange: () => void) => {
  window.addEventListener('hashchange', onChange)
  return () => window.removeEventListener('hashchange', onChange)
}

export function useHash() {
  return useSyncExternalStore(subscribe, () => decodeURIComponent(window.location.hash.slice(1)))
}
