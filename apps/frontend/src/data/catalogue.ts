/**
 * Données d'exemple du POC.
 * À remplacer par les appels à annonces-service quand l'API exposera la liste.
 */

export type Article = {
  id: number;
  titre: string;
  prix: number;
  ancienPrix?: number;
  port: number;
  boutique: string;
  photo: string;
  format: "4 / 5" | "1 / 1" | "3 / 4" | "4 / 3";
  inclinaison: number;
};

export const RAYONS: Array<{ nom: string; total: number }> = [
  { nom: "Tout", total: 1284 },
  { nom: "Sneakers", total: 212 },
  { nom: "Figurines", total: 348 },
  { nom: "Posters & autographes", total: 97 },
  { nom: "Vidéo & cassettes", total: 64 },
  { nom: "Jeux vidéo", total: 155 },
  { nom: "Vinyles", total: 121 },
  { nom: "Jouets vintage", total: 203 },
];

export const NOUVEAUTES: Article[] = [
  { id: 2, titre: "Nike Air Jordan 1 High 1985 · T42", prix: 1150, port: 12, boutique: "Sneakers d'Antan", photo: "Photo · sneakers", format: "4 / 5", inclinaison: -1 },
  { id: 3, titre: "Cassette V2000 « Blade Runner » 1982", prix: 65, ancienPrix: 80, port: 4.9, boutique: "Vidéoclub Lumière", photo: "Photo · cassette", format: "1 / 1", inclinaison: 1.5 },
  { id: 4, titre: "Affiche dédicacée « Retour vers le futur »", prix: 290, port: 9.5, boutique: "Ciné Mémoire", photo: "Photo · affiche", format: "3 / 4", inclinaison: -0.5 },
  { id: 5, titre: "Game Boy DMG-01 1989 + Tetris", prix: 140, port: 6.9, boutique: "Pixel Grenier", photo: "Photo · console", format: "1 / 1", inclinaison: 1 },
  { id: 6, titre: "Vinyle Daft Punk « Homework » 1997", prix: 180, port: 5.9, boutique: "Sillons", photo: "Photo · vinyle", format: "1 / 1", inclinaison: -1.5 },
  { id: 7, titre: "Tamagotchi Bandai 1997, sous blister", prix: 75, ancienPrix: 90, port: 0, boutique: "Pixel Grenier", photo: "Photo · jouet", format: "4 / 5", inclinaison: 0.5 },
];

export const RECOMMANDATIONS: Array<Article & { raison: string }> = [
  { id: 8, titre: "Figurine Dark Vador Kenner 1978", prix: 310, port: 8.9, boutique: "Galaxie 80", photo: "Photo · figurine", format: "4 / 3", inclinaison: 0, raison: "Star Wars" },
  { id: 9, titre: "Adidas Forum Low 1984 · T43", prix: 480, port: 12, boutique: "Sneakers d'Antan", photo: "Photo · sneakers", format: "4 / 3", inclinaison: 0, raison: "Sneakers 80s" },
  { id: 10, titre: "Super Nintendo PAL + 2 manettes", prix: 120, port: 9.9, boutique: "Pixel Grenier", photo: "Photo · console", format: "4 / 3", inclinaison: 0, raison: "Jeux rétro" },
  { id: 11, titre: "Nike Air Max 1 1987 · T42", prix: 690, port: 12, boutique: "Sneakers d'Antan", photo: "Photo · sneakers", format: "4 / 3", inclinaison: 0, raison: "Sneakers 80s" },
];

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
