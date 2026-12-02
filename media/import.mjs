// Importe media/articles.json dans le catalogue : article + prix + photo.
// Usage : node media/import.mjs [URL_API]   (defaut http://localhost:8080)
// Relancer est sans danger : un article existant (meme nom) voit seulement son prix et sa photo mis a jour.
import { readFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const api = process.argv[2] ?? "http://localhost:8080";
const dir = dirname(fileURLToPath(import.meta.url));
const articles = JSON.parse(readFileSync(join(dir, "articles.json"), "utf8"));

async function call(path, init) {
  const res = await fetch(`${api}/api${path}`, init);
  if (!res.ok) throw new Error(`${init.method ?? "GET"} ${path} -> ${res.status} ${await res.text()}`);
  return res.status === 204 ? null : res.json();
}

let done = 0;
for (const a of articles) {
  const m = await call("/materials/quick", {
    method: "POST",
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ name: a.name, unit: a.unit, unitPrice: a.unitPrice, category: a.category }),
  });
  await call(`/materials/${m.id}/image`, { method: "PUT", headers: { "Content-Type": "image/jpeg" }, body: readFileSync(join(dir, a.image)) });
  done++;
}
console.log(`${done} articles importes avec leur photo.`);
