/**
 * Le catalogue n'a qu'un prix par article : si un article est saisi a plusieurs prix dans un devis, chaque ligne doit envoyer
 * le sien. Sans `suggested`, la ligne part avec son prix ; sinon le serveur reprend celui du catalogue.
 */
export const pinPrices = <L extends { materialId?: number; unitPrice: string; suggested?: number }>(lines: L[]): L[] =>
  lines.map((l) => (lines.some((o) => o.materialId === l.materialId && Number(o.unitPrice) !== Number(l.unitPrice)) ? { ...l, suggested: undefined } : l));
