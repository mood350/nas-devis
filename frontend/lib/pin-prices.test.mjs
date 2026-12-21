import assert from "node:assert/strict";
import test from "node:test";
import { pinPrices } from "./pin-prices.ts";

test("un article a deux prix garde le prix de chaque ligne", () => {
  const line = (materialId, price) => ({ materialId, unitPrice: String(price), suggested: price });
  assert.deepEqual(pinPrices([line(1, 5000), line(1, 6000), line(2, 700), line(2, 700)]).map((l) => l.suggested), [undefined, undefined, 700, 700]);
});
