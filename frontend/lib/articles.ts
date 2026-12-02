/**
 * Articles courants du BTP proposes en suggestion dans l'editeur de devis, meme si le catalogue est vide.
 * Aucun prix : le prix est saisi par l'utilisateur (ou repris du catalogue quand des releves valides existent).
 * `ref` et `category` servent seulement au bouton « Ajouter les articles courants » de la page Materiaux.
 */
export type Article = { ref: string; name: string; unit: string; category: string };

export const COMMON_ARTICLES: Article[] = [
  { ref: "ESS-CIMENT", name: "Ciment CPJ 42,5 (sac de 50 kg)", unit: "sac", category: "Gros oeuvre" },
  { ref: "ESS-SABLE", name: "Sable de lagune", unit: "m3", category: "Gros oeuvre" },
  { ref: "ESS-SABLE-MER", name: "Sable de mer", unit: "m3", category: "Gros oeuvre" },
  { ref: "ESS-GRAVIER-1525", name: "Gravier concassé 15/25", unit: "m3", category: "Gros oeuvre" },
  { ref: "ESS-GRAVIER-515", name: "Gravier concassé 5/15", unit: "m3", category: "Gros oeuvre" },
  { ref: "ESS-FER-HA8", name: "Fer à béton HA Ø8 (barre de 12 m)", unit: "barre", category: "Gros oeuvre" },
  { ref: "ESS-FER-HA10", name: "Fer à béton HA Ø10 (barre de 12 m)", unit: "barre", category: "Gros oeuvre" },
  { ref: "ESS-FER-HA12", name: "Fer à béton HA Ø12 (barre de 12 m)", unit: "barre", category: "Gros oeuvre" },
  { ref: "ESS-PARPAING-10", name: "Parpaing creux 10x20x40", unit: "u", category: "Gros oeuvre" },
  { ref: "ESS-PARPAING-15", name: "Parpaing creux 15x20x40", unit: "u", category: "Gros oeuvre" },
  { ref: "ESS-PARPAING-20", name: "Parpaing creux 20x20x40", unit: "u", category: "Gros oeuvre" },
  { ref: "ESS-COFFRAGE", name: "Planche de coffrage 25x150 (4 m)", unit: "u", category: "Gros oeuvre" },
  { ref: "ESS-PVC-100", name: "Tuyau PVC évacuation Ø100 (barre de 6 m)", unit: "barre", category: "Plomberie" },
  { ref: "ESS-CABLE-25", name: "Câble électrique 2,5 mm²", unit: "m", category: "Electricite" },
  { ref: "ESS-PEINTURE", name: "Peinture (seau)", unit: "u", category: "Peinture" },
  { ref: "ESS-MO-MACON", name: "Main d'œuvre maçon", unit: "f", category: "Main d'oeuvre" },
  { ref: "ESS-TRANSPORT", name: "Transport de matériaux", unit: "f", category: "Gros oeuvre" },
];
