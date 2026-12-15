/** The 3D model's look. Kept separate from model.ts so pages can use it without loading three.js. */
export interface Avatar {
  skin: string
  hair: string
  hairStyle: 'long' | 'bun' | 'short'
  height: number // metres
}

/** Default look: warm medium skin and long, open black hair. */
export const DEFAULT_AVATAR: Avatar = { skin: '#D09A7E', hair: '#1A181B', hairStyle: 'long', height: 1.6 }

const KEY = 'fashionaist.avatar'

/** A per-viewer convenience, so it lives in this browser only. */
export function loadAvatar(): Avatar {
  try {
    const raw = localStorage.getItem(KEY)
    if (raw) return { ...DEFAULT_AVATAR, ...JSON.parse(raw) }
  } catch { /* private mode or corrupt value: use the default */ }
  return DEFAULT_AVATAR
}

export function saveAvatar(a: Avatar): void {
  try { localStorage.setItem(KEY, JSON.stringify(a)) } catch { /* not remembered, still works */ }
}
