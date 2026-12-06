/**
 * Donnée d'exemple restante du POC, utilisée uniquement par la page Paiement
 * (paiement non connecté). Le catalogue et les fiches lisent les vraies annonces
 * via src/lib/annonces.ts.
 */

export const ARTICLE_VEDETTE = {
  id: 1,
  titre: "Boba Fett Kenner 1979",
  sousTitre: "Boîte d'origine · cape et blaster d'époque",
  prix: 420,
  ancienPrix: 450,
  port: 8.9,
  reference: "CL-2026-0048213",
  boutique: "Boutique Galaxie 80",
  initiales: "G8",
  note: "4,9",
  avis: 127,
  ventes: 212,
  description:
    "Boba Fett de la première vague Kenner (1979), complet avec sa cape d'origine et son blaster. Boîte « The Empire Strikes Back » d'époque, coins légèrement usés, fenêtre plastique intacte. Figurine jamais jouée, conservée à l'abri de la lumière. Photos non retouchées.",
  caracteristiques: [
    ["Marque", "Kenner"],
    ["Univers", "Star Wars"],
    ["Année", "1979"],
    ["État", "Très bon état · boîte d'origine"],
    ["Dimensions", "Figurine 9,5 cm · boîte 15 × 23 cm"],
  ] as Array<[string, string]>,
  vues: ["face avant, boîte", "dos de la boîte", "figurine hors boîte", "détail cape", "coins de la boîte"],
};
