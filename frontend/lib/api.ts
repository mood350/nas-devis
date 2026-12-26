export class ApiError extends Error {
  constructor(
    public status: number,
    public body: { detail?: string; code?: string; errors?: Record<string, string> } | null,
  ) {
    super(body?.detail ?? `Erreur ${status}`);
  }
}

/** Appelle l'API (proxy /api -> Spring Boot). Leve ApiError pour tout statut non 2xx. */
export async function api<T>(path: string, init: { method?: string; body?: unknown } = {}): Promise<T> {
  const res = await fetch(`/api${path}`, {
    method: init.method ?? (init.body !== undefined ? "POST" : "GET"),
    headers: init.body !== undefined ? { "Content-Type": "application/json" } : undefined,
    body: init.body !== undefined ? JSON.stringify(init.body) : undefined,
  });
  const text = await res.text();
  let data: unknown = null;
  try {
    data = text ? JSON.parse(text) : null;
  } catch {
    data = { detail: text.slice(0, 200) };
  }
  if (!res.ok) throw new ApiError(res.status, data as ApiError["body"]);
  return data as T;
}

/** Message pour l'utilisateur : sans code HTTP, qui ne lui dit rien. */
export function errorMessage(e: unknown): string {
  if (e instanceof ApiError) {
    if (e.status >= 500) return "Le serveur ne répond pas correctement. Réessayez dans un instant.";
    const fields = e.body?.errors ? " — " + Object.entries(e.body.errors).map(([k, v]) => `${k}: ${v}`).join(" ; ") : "";
    return `${e.message}${fields}`;
  }
  if (e instanceof TypeError) return "Connexion impossible : vérifiez le réseau, puis réessayez.";
  return e instanceof Error ? e.message : String(e);
}

/** ?a=1&b=2 sans les valeurs vides. */
export function qs(params: Record<string, string | number | undefined | null>): string {
  const p = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) if (v !== undefined && v !== null && v !== "") p.set(k, String(v));
  const s = p.toString();
  return s ? `?${s}` : "";
}

export const money = (n: number | null | undefined) =>
  n == null ? "" : new Intl.NumberFormat("fr-FR", { minimumFractionDigits: 2, maximumFractionDigits: 2 }).format(n);

// une date seule (AAAA-MM-JJ) est lue en UTC par le navigateur : a l'ouest de Greenwich elle reculait d'un jour
export const fmtDate = (s: string | null | undefined) => (s ? new Date(s.length === 10 ? `${s}T00:00:00` : s).toLocaleDateString("fr-FR") : "");
export const fmtDateTime = (s: string | null | undefined) => (s ? new Date(s).toLocaleString("fr-FR", { dateStyle: "short", timeStyle: "short" }) : "");

export type Page<T> = { content: T[]; page: number; size: number; totalElements: number; totalPages: number };
export type Row = Record<string, unknown>;

/** Toutes les lignes d'une liste : l'API plafonne une page à 100, on lit les pages suivantes (borne : 20 pages). */
export async function allRows(path: string, params: Record<string, string> = {}): Promise<Row[]> {
  const rows: Row[] = [];
  for (let page = 0; page < 20; page++) {
    const p = await api<Page<Row>>(`${path}${qs({ size: 100, page, ...params })}`);
    rows.push(...p.content);
    if (page + 1 >= p.totalPages) break;
  }
  return rows;
}

export type ProspectHit = {
  id: number;
  source: string;
  url: string;
  title: string;
  price: number | null;
  offer: "LOCATION" | "VENTE" | null;
  category: string;
  location: string | null;
  matchedPlace: string | null;
  distanceKm: number;
  pricePeriod: string | null;
  imageUrl: string | null;
  scrapedAt: string;
};
export type ProspectResult = {
  centerLat: number;
  centerLng: number;
  centerLabel: string;
  scanned: number;
  added: number;
  unlocated: number;
  errors: string[];
  hits: ProspectHit[];
};

export type Quote = {
  id: number;
  version: number;
  number: string;
  status: "DRAFT" | "ISSUED";
  company: { name: string; tagline: string; address: string; phone: string; email: string; nif: string; rccm: string; payment: string; website: string };
  clientName: string;
  clientAddress: string | null;
  projectTitle: string;
  siteLocation: string;
  issueDate: string;
  validUntil: string;
  validityDays: number;
  discountPercent: number;
  subtotal: number;
  discountAmount: number;
  transportCost: number;
  feesPercent: number;
  feesAmount: number;
  netHt: number;
  taxes: { code: string; label: string; rate: number; base: number; amount: number }[];
  taxTotal: number;
  totalTtc: number;
  totalInWords: string;
  showTaxes: boolean;
  containsDemoPrices: boolean;
  lines: {
    id: number;
    order: number;
    materialId: number | null;
    designation: string;
    unit: string;
    quantity: number;
    unitPrice: number;
    lineTotal: number;
    taxCode: string | null;
    priceSource: string;
    priceConfidence: string | null;
    priceBasis: string | null;
    demoPrice: boolean;
    section: string | null;
    block: string | null;
    kind: "ITEM" | "TRANSPORT" | "LABOUR";
  }[];
  trades: {
    numeral: string;
    title: string;
    subtotal: number;
    rows: { lineId: number | null; number: string; kind: string; label: string; unit: string | null; quantity: number | null; unitPrice: number | null; total: number | null }[];
  }[];
  recap: { number: number; title: string; total: number }[];
  recapTotal: number | null;
  history: { from: string | null; to: string; at: string }[];
};
