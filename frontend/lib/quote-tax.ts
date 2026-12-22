/** Taxe deja appliquee aux lignes : une ligne ajoutee doit la porter aussi, sinon le total est faux sans le dire. */
export const lineTaxCode = (q: { showTaxes: boolean; lines: { taxCode: string | null }[] }): string | undefined =>
  (q.showTaxes && q.lines.find((l) => l.taxCode)?.taxCode) || undefined;
