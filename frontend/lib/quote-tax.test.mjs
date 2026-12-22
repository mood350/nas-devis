import assert from "node:assert/strict";
import test from "node:test";
import { lineTaxCode } from "./quote-tax.ts";

test("une ligne ajoutee reprend la taxe du devis, seulement si les taxes sont affichees", () => {
  const lines = [{ taxCode: null }, { taxCode: "TVA18" }];
  assert.equal(lineTaxCode({ showTaxes: true, lines }), "TVA18");
  assert.equal(lineTaxCode({ showTaxes: false, lines }), undefined);
  assert.equal(lineTaxCode({ showTaxes: true, lines: [] }), undefined);
});
