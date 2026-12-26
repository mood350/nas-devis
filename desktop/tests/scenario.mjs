// Scenario de parite. `node tests/scenario.mjs http://127.0.0.1:18080` le joue sur l'API Java (base VIDE et jetable)
// et enregistre ses reponses dans tests/java.json ; `cargo test` rejoue les memes appels sur le moteur Rust et compare.
// "$x" = identifiant garde par une etape precedente ; "@-5" = la date d'il y a 5 jours.
import { writeFileSync } from "node:fs";

const steps = [];
const s = (method, path, body, save) => steps.push({ method, path, body, save });
const manual = (o = {}) => ({ designation: "Main d'oeuvre", unit: "f", quantity: 1, unitPrice: 5000, ...o });
const quote = (o = {}) => ({ clientName: "Koffi", projectTitle: "Mur", siteLocation: "Lomé", lines: [manual()], ...o });
const line0 = { l0: "lines.0.id" }, both = { l0: "lines.0.id", l1: "lines.1.id" };

// referentiels
s("GET", "/units"); s("GET", "/categories?sort=name,desc&size=2&page=1"); s("GET", "/categories?q=PEIN"); s("GET", "/categories?sort=pirate");
s("GET", "/unit-conversions"); s("GET", "/units?q=kg", undefined, { kg: "content.0.id" }); s("GET", "/units?q=Tonne", undefined, { t: "content.0.id" });
s("GET", "/units?q=sac", undefined, { sac: "content.0.id" }); s("GET", "/units?q=litre", undefined, { l: "content.0.id" });
s("POST", "/categories", { name: "Toiture" }, { cat: "id" }); s("POST", "/categories", { name: "Toiture" }); s("POST", "/categories", { name: " " });
s("PUT", "/categories/$cat", { name: "Toiture et zinguerie" }); s("PUT", "/categories/99999", { name: "X" }); s("DELETE", "/categories/99999");
s("POST", "/units", { code: "seau", name: "Seau" }, { seau: "id" }); s("POST", "/units", { code: "x".repeat(21), name: "" });
s("POST", "/unit-conversions", { fromUnitId: "$kg", toUnitId: "$t", factor: 0.001 }); s("POST", "/unit-conversions", { fromUnitId: "$kg", toUnitId: "$kg", factor: 1 });
s("POST", "/unit-conversions", { fromUnitId: "$sac", toUnitId: "$kg", factor: 50 }, { conv: "id" }); s("POST", "/unit-conversions", { fromUnitId: "$sac", toUnitId: "$kg", factor: 0 });
s("POST", "/suppliers", { name: "Quincaillerie A", phone: "90", email: "a@b.tg" }, { s1: "id" }); s("POST", "/suppliers", { name: "Quincaillerie B" }, { s2: "id" });
s("POST", "/suppliers", { name: "Z", email: "pas-un-mail" }); s("PUT", "/suppliers/$s2", { name: "Depot B", address: "Kara" }); s("GET", "/suppliers?q=depot");

// taxes
s("POST", "/tax-rates", { code: "TVA", label: "TVA test", ratePercent: 18 }); s("POST", "/tax-rates", { code: "T 1", label: "x", ratePercent: 101 });
s("POST", "/tax-rates", { code: "R", label: "Réduite", ratePercent: 5.555 }); s("POST", "/tax-rates", { code: "RED", label: "Réduite", ratePercent: 5.5 });
s("POST", "/quotes", quote({ taxCode: "TVA" })); s("POST", "/quotes", quote({ taxCode: "RIEN" }));
s("POST", "/tax-rates/TVA/validate"); s("POST", "/tax-rates/RED/validate"); s("POST", "/tax-rates/NON/validate"); s("GET", "/tax-rates");

// articles
const mat = (o) => ({ reference: "CIM", name: "Ciment", categoryId: "$cat", unitId: "$sac", ...o });
s("POST", "/materials", mat({ characteristics: "CPJ 42,5 ; sac 50 kg" }), { cim: "id" }); s("POST", "/materials", mat()); s("POST", "/materials", { reference: "Z" });
s("POST", "/materials", mat({ reference: "FER", name: "Fer HA8", unitId: "$kg" }), { fer: "id" }); s("POST", "/materials", mat({ reference: "Q", categoryId: 99999 }));
s("POST", "/materials", mat({ reference: "TOL", name: "Tôle", characteristicsRequired: true }), { tol: "id" });
s("POST", "/materials", mat({ reference: "OFF", name: "Ancien", active: false, unitPrice: 10 }), { off: "id" });
s("GET", "/materials?q=TÔLE"); s("GET", "/materials?active=true&sort=reference,asc"); s("GET", "/materials?categoryId=$cat&size=1"); s("GET", "/materials/99999");
s("DELETE", "/categories/$cat"); s("DELETE", "/units/$sac");
s("POST", "/materials/quick", { name: " Peinture blanche ", unit: "seau", unitPrice: 25000, category: "Peinture" }, { pei: "id" });
s("POST", "/materials/quick", { name: "PEINTURE BLANCHE", unit: "SEAU", unitPrice: 26000.5 }); s("POST", "/materials/quick", { name: "peinture blanche", unit: "l", unitPrice: 1 });
s("POST", "/materials/quick", { name: "Ancien", unit: "sac", unitPrice: 99 }); s("GET", "/materials/$off"); s("POST", "/materials/quick", { name: "Évier", unit: "pce", unitPrice: 0 }, { evi: "id" });
s("POST", "/materials/quick", { name: "ÉVIER", unit: "pce", unitPrice: 30000 }); s("POST", "/materials/quick", { name: "", unit: "u" });
s("GET", "/materials/$pei/image");

// releves et choix du prix
const obs = (o) => ({ materialId: "$cim", supplierId: "$s1", locality: "Lomé", unitPrice: 5000, characteristics: "cpj 42.5 sac 50 KG", observedOn: "@-5", ...o });
s("GET", "/materials/$cim/price-resolution?locality=Lomé"); s("POST", "/quotes", quote({ lines: [{ materialId: "$cim", quantity: 2 }] }));
s("POST", "/price-observations", obs({ supplierId: null })); s("POST", "/price-observations", obs({ observedOn: "@+2" })); s("POST", "/price-observations", obs({ saleUnitId: "$l" }));
s("POST", "/price-observations", obs({ materialId: 99999 })); s("POST", "/price-observations", obs({ supplierId: 99999 })); s("POST", "/price-observations", { locality: " " });
let n = 0;
const valid = (o) => { const k = `o${n++}`; s("POST", "/price-observations", obs(o), { [k]: "id" }); s("POST", `/price-observations/$${k}/validate`); return k; };
const first = valid({}); s("POST", `/price-observations/$${first}/reject`); s("GET", "/materials/$cim/price-resolution?locality=Lomé");
valid({ unitPrice: 5200, observedOn: "@-1" }); s("GET", "/materials/$cim/price-resolution?locality=Lomé");
valid({ unitPrice: 5301.5, supplierId: "$s2", locality: " LOME ", observedOn: "@-10" }); s("GET", "/materials/$cim/price-resolution?locality=lome");
valid({ unitPrice: 9000, locality: "Kara" }); valid({ unitPrice: 1, observedOn: "@-91" }); valid({ unitPrice: 2, characteristics: "CPJ 35" }); valid({ unitPrice: 3, characteristics: null });
valid({ unitPrice: 4000, sourceType: "ADMINISTRATIVE_REFERENCE", supplierId: null }); valid({ unitPrice: 5000, sourceType: "ADMINISTRATIVE_REFERENCE", supplierId: null });
s("POST", "/price-observations", obs({ unitPrice: 77 }), { rej: "id" }); s("POST", "/price-observations/$rej/reject"); s("POST", "/price-observations/$rej/validate");
s("GET", "/materials/$cim/price-resolution?locality=Lomé"); s("GET", "/materials/$cim/price-resolution?locality=Lomé&sourceType=ADMINISTRATIVE_REFERENCE");
s("GET", "/materials/$cim/price-resolution?locality=Kara"); s("GET", "/materials/$cim/price-resolution"); s("GET", "/materials/$tol/price-resolution?locality=Lomé");
valid({ materialId: "$fer", saleUnitId: "$t", unitPrice: 650000, characteristics: null }); valid({ materialId: "$fer", saleUnitId: "$t", unitPrice: 655555, characteristics: null, supplierId: "$s2" });
s("GET", "/materials/$fer/price-resolution?locality=Lomé"); s("GET", "/price-observations?status=PENDING"); s("GET", "/price-observations?locality=LOME&sort=unitPrice,desc&size=3");
s("GET", "/materials/$cim/prices?size=2&page=1"); s("DELETE", "/suppliers/$s1"); s("GET", "/price-observations?supplierId=$s2&materialId=$cim&sourceType=COMMERCIAL");

// devis simples et erreurs
s("POST", "/quotes", quote(), { q: "id", ...line0 }); s("GET", "/quotes/$q"); s("GET", "/quotes/99999"); s("POST", "/quotes", quote({ lines: [] })); s("POST", "/quotes", quote({ lines: [null] }));
s("POST", "/quotes", { lines: [{ quantity: 0 }], discountPercent: 101, validityDays: 0 }); s("POST", "/quotes", quote({ discountPercent: 1.234 })); s("POST", "/quotes", quote({ lines: [{ designation: "x", quantity: 1 }] }));
s("POST", "/quotes", quote({ lines: [{ materialId: "$off", quantity: 1 }] })); s("POST", "/quotes", quote({ lines: [manual({ quantity: 999999999999, unitPrice: 9999999999999.99 })] }));
s("POST", "/quotes", quote({ lines: [manual({ kind: "AUTRE" })] })); s("POST", "/quotes", quote({ showTaxes: false, taxCode: "TVA" }));
s("PUT", "/quotes/$q/lines/$l0", {}); s("PUT", "/quotes/$q/lines/$l0", { quantity: 2.5, unitPrice: 1234.56 }); s("PUT", "/quotes/$q/lines/99999", { quantity: 1 });
s("PUT", "/quotes/$q?version=0", quote()); s("DELETE", "/quotes/$q?version=0"); s("POST", "/quotes/$q/issue?version=0");
s("POST", "/quotes/$q/issue"); s("POST", "/quotes/$q/issue"); s("DELETE", "/quotes/$q/lines/$l0"); s("GET", "/quotes/$q"); s("DELETE", "/quotes/$q"); s("GET", "/quotes/$q"); s("DELETE", "/quotes/$q");

// catalogue, remise, transport, honoraires, taxes
s("POST", "/quotes", quote({ clientAddress: "  Adidogomé ", discountPercent: 7.5, transportCost: 12500.55, feesPercent: 12.25, taxCode: "TVA", transportTaxCode: "RED", validityDays: 45, lines: [
  { materialId: "$cim", quantity: 33.333 }, { materialId: "$fer", quantity: 125.5, taxCode: "RED" }, { materialId: "$pei", quantity: 3, designation: "Peinture salon" },
  { materialId: "$cim", quantity: 1, unitPrice: 4999.99 }, manual({ quantity: 0.333, unitPrice: 0.05 })] }), { q: "id", ...both });
s("POST", "/quotes/$q/lines?defaultTaxCode=RED", manual()); s("PUT", "/quotes/$q", { clientName: "K", projectTitle: "Mur", siteLocation: "LOMÉ " }); s("PUT", "/quotes/$q", quote({ siteLocation: "Kara" }));
s("PUT", "/quotes/$q", quote({ clientAddress: "", taxCode: "RED", transportTaxCode: "", discountPercent: 0 })); s("PUT", "/quotes/$q", quote({ showTaxes: false }));
s("PUT", "/quotes/$q", quote({ taxCode: "TVA" })); s("POST", "/quotes/$q/lines", manual({ taxCode: "TVA" })); s("PUT", "/quotes/$q", quote({ showTaxes: true })); s("PUT", "/quotes/$q", quote({ taxCode: "TVA" }));
valid({ unitPrice: 6000, observedOn: "@-0" }); s("POST", "/materials/quick", { name: "Peinture blanche", unit: "seau", unitPrice: 27000 }); s("GET", "/quotes/$q"); s("POST", "/quotes/$q/reprice");
s("PUT", "/quotes/$q/lines/$l0", { unitPrice: 7000 }); s("POST", "/quotes/$q/reprice"); s("DELETE", "/quotes/$q/lines/$l1"); s("POST", "/quotes/$q/issue");
s("DELETE", "/materials/$pei/price"); s("POST", "/quotes/$q/reprice"); s("DELETE", "/materials/99999/price");

// corps de metier
const at = (section, block, o) => ({ ...manual(o), section, block });
const fee = (section, block, kind, quantity, o) => ({ section, block, kind, quantity, ...o });
s("POST", "/quotes", quote({ feesPercent: 15, lines: [at("Menuiserie", "RDC", { designation: "Porte", quantity: 2, unitPrice: 45000 }), at("Plomberie", undefined, { designation: "Tuyau" }),
  fee("Menuiserie", "RDC", "LABOUR", 30000), at("Menuiserie", "Étage", { designation: "Fenêtre" }), fee("Menuiserie", "RDC", "TRANSPORT", 5000, { designation: "Camion" }),
  fee("Plomberie", null, "LABOUR", 12000.5), manual({ designation: "Sans section" }), at(" ", "Bloc", { designation: "Bloc sans section" })] }), { q: "id", ...both });
s("PUT", "/quotes/$q", quote({ discountPercent: 10 })); s("POST", "/quotes/$q/lines", fee("Électricité", undefined, "TRANSPORT", 700), { l9: "lines.8.id" });
s("PUT", "/quotes/$q/lines/$l9", { unitPrice: 2 }); s("PUT", "/quotes/$q/lines/$l9", { quantity: 800, unitPrice: 1 });
s("POST", "/quotes", quote({ lines: [at(undefined, "RDC"), at(undefined, "Étage", { unitPrice: 1000000 }), fee(undefined, "Étage", "LABOUR", 94000)] }));

// modeles et listes
s("POST", "/quote-templates", { name: "Mur 20 m", items: [{ materialId: "$cim", quantity: 10 }, { materialId: "$evi", quantity: 2.5 }] }, { tp: "id" }); s("POST", "/quote-templates", { name: "Mur 20 m", items: [{ materialId: "$cim", quantity: 1 }] });
s("POST", "/quote-templates", { name: "", items: [] }); s("POST", "/quote-templates", { name: "Y", items: [{ materialId: 99999, quantity: 1 }] }); s("GET", "/quote-templates?q=MUR");
s("POST", "/quote-templates/$tp/quotes", { clientName: "Ama", projectTitle: "Clôture", siteLocation: "Lomé", taxCode: "TVA" }); s("POST", "/quote-templates/$tp/quotes", { clientName: "Ama" });
s("DELETE", "/quote-templates/$tp"); s("DELETE", "/quote-templates/$tp"); s("POST", "/quote-templates", { name: "Mur 20 m", items: [{ materialId: "$cim", quantity: 1 }] });
s("GET", "/quotes"); s("GET", "/quotes?status=ISSUED"); s("GET", "/quotes?q=AMA"); s("GET", "/quotes?sort=totalTtc,desc&size=3"); s("GET", "/quotes?sort=totalTtc,asc&size=2&page=1"); s("GET", "/email-status");

const vars = {}, day = (n) => new Date(Date.now() - new Date().getTimezoneOffset() * 60000 + n * 86400000).toISOString().slice(0, 10);
const fill = (v) => typeof v === "string" ? (v[0] === "@" ? day(Number(v.slice(1))) : /^\$\w+$/.test(v) ? vars[v.slice(1)] : v)
  : Array.isArray(v) ? v.map(fill) : v && typeof v === "object" ? Object.fromEntries(Object.entries(v).map(([k, x]) => [k, fill(x)])) : v;
for (const st of steps) {
  const url = st.path.replace(/\$(\w+)/g, (_, k) => vars[k]);
  const res = await fetch(`${process.argv[2]}/api${encodeURI(url)}`, { method: st.method, headers: { "Content-Type": "application/json" }, body: st.body === undefined ? (st.method === "POST" ? "" : undefined) : JSON.stringify(fill(st.body)) });
  const text = await res.text();
  st.status = res.status;
  st.reply = text ? JSON.parse(text) : null;
  for (const [k, p] of Object.entries(st.save ?? {})) vars[k] = p.split(".").reduce((o, x) => o?.[x], st.reply) ?? (() => { throw new Error(`${st.method} ${url} : ${p} absent (${text})`); })();
}
writeFileSync(new URL("java.json", import.meta.url), "[\n" + steps.map((x) => JSON.stringify(x)).join(",\n") + "\n]\n");
console.log(steps.length, "appels ;", steps.filter((x) => x.status >= 400).length, "erreurs attendues ;", steps.filter((x) => x.status >= 500).length, "erreurs 5xx");
