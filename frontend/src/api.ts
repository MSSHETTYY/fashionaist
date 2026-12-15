import type { DesignSpec } from './design/spec'

// --- types (mirror the Spring DTOs) ----------------------------------------------------------

export interface Me { id: string; email: string; displayName: string; tenantId: string | null; roles: string[] }

export interface Product {
  id: string; tenantId: string; tenantName: string; sku: string; name: string; description: string
  category: string; garment: string | null; silhouette: string | null; fabric: string | null
  colourName: string; colourHex: string; occasion: string; priceInr: number; active: boolean
  imageUrl: string | null
}
export interface Scored { product: Product; similarity: number }
export interface Page<T> { items: T[]; total: number; page: number; size: number }

export interface Design {
  id: string; ownerId: string; name: string; parentDesignId: string | null; version: number
  tags: string[]; estimatedPrice: number; spec: DesignSpec; createdAt: string; updatedAt: string
}

export interface Suggestion {
  id: string; category: string; priority: number; message: string; rationale: string
  patch: { path: string; value: unknown }[]
}
export interface Review { suggestions: Suggestion[]; summary: string; estimatedPrice: number }

export interface AttributeGuess { value: string; confidence: number; alternatives: [string, number][]; needs_confirmation: boolean }
export interface AnalysisJob {
  jobId: string; status: 'PENDING' | 'RUNNING' | 'DONE' | 'FAILED'; provider: string | null; simulated: boolean | null
  attributes: Record<string, AttributeGuess> | null; colours: { name: string; hex: string; share: number }[] | null
  error: string | null; matches: Scored[]
}

export interface Citation {
  id: number; kind: 'KNOWLEDGE' | 'PRODUCT' | 'DESIGN'; title: string; source: string
  productId: string | null; snippet: string; similarity: number
}
export interface AssistantReply {
  answer: string; citations: Citation[]; provider: string; simulated: boolean; fallback: boolean; retrieved: number
}

export interface Profile {
  xp: number; level: number; levelName: string; nextLevelXp: number; progress: number
  badges: { id: string; name: string; description: string; earned: boolean }[]
  challenges: { id: string; title: string; description: string; xpReward: number; completed: boolean }[]
  recent: { amount: number; reason: string; at: string }[]
}
export interface Completion { challengeId: string; completed: boolean; alreadyClaimed: boolean; xpAwarded: number; reason: string }

export interface Order {
  id: string; tenantId: string; tenantName: string; designId: string; designName: string; designVersion: number
  status: string; estimatedPrice: number; note: string | null; designSummary: string | null
  nextStatuses: string[]; createdAt: string
}
export interface Retailer { id: string; slug: string; name: string }

export interface Dashboard {
  includesSeeded: boolean
  kpis: Record<string, number>
  ordersByStatus: Record<string, number>
  demand: { colourName: string; colourHex: string; silhouette: string; garment: string; designs: number; youStock: number; insight: string }[]
  topColours: { key: string; count: number }[]
  topSilhouettes: { key: string; count: number }[]
  topFabrics: { key: string; count: number }[]
  topSearches: { key: string; count: number }[]
  topViewed: { key: string; count: number }[]
}

// --- client ------------------------------------------------------------------------------------

const TOKEN_KEY = 'fashionaist.token'

export function getToken(): string | null {
  try { return localStorage.getItem(TOKEN_KEY) } catch { return null }
}
export function setToken(token: string | null) {
  try {
    if (token) localStorage.setItem(TOKEN_KEY, token)
    else localStorage.removeItem(TOKEN_KEY)
  } catch { /* private mode: the session simply isn't remembered */ }
}

export class ApiError extends Error {
  status: number
  constructor(status: number, message: string) {
    super(message)
    this.status = status
  }
}

let onUnauthorized: () => void = () => {}
export function setUnauthorizedHandler(fn: () => void) { onUnauthorized = fn }

export async function api<T>(path: string, init: RequestInit & { json?: unknown } = {}): Promise<{ data: T; headers: Headers }> {
  const headers = new Headers(init.headers)
  const token = getToken()
  if (token) headers.set('Authorization', `Bearer ${token}`)
  let body = init.body
  if (init.json !== undefined) {
    headers.set('Content-Type', 'application/json')
    body = JSON.stringify(init.json)
  }
  const res = await fetch(path, { ...init, headers, body })
  if (res.status === 401 && !path.endsWith('/auth/login')) onUnauthorized()
  if (!res.ok) {
    let message = res.statusText
    try {
      const problem = await res.json()
      message = problem.detail ?? problem.title ?? message
    } catch { /* not JSON */ }
    throw new ApiError(res.status, message || `Request failed (${res.status})`)
  }
  const data = res.status === 204 ? (undefined as T) : ((await res.json()) as T)
  return { data, headers: res.headers }
}

export const get = async <T,>(path: string) => (await api<T>(path)).data
export const post = async <T,>(path: string, json?: unknown, headers?: HeadersInit) =>
  (await api<T>(path, { method: 'POST', json, headers })).data

export function inr(n: number | null | undefined): string {
  return n == null ? '–' : '₹' + Number(n).toLocaleString('en-IN', { maximumFractionDigits: 0 })
}

export function errorMessage(e: unknown): string {
  return e instanceof Error ? e.message : 'Something went wrong'
}
