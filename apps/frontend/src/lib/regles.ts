/**
 * Règles métier côté front.
 * Elles servent à guider l'utilisateur ; le back-end doit appliquer
 * les mêmes contrôles, car tout ce qui tourne dans le navigateur
 * peut être contourné.
 */

export const TAUX_COMMISSION = 0.05;

export function formaterPrix(montant: number): string {
  return new Intl.NumberFormat("fr-FR", {
    style: "currency",
    currency: "EUR",
  })
    .format(montant)
    .replace(/ | /g, " ");
}

export function lireMontant(saisie: string): number {
  const valeur = Number.parseFloat(saisie.replace(/\s/g, "").replace(",", "."));
  return Number.isFinite(valeur) && valeur > 0 ? valeur : 0;
}

/** Commission Collector (5 %) arrondie au centime, et net reversé au vendeur. */
export function calculerCommission(prix: number): { commission: number; net: number } {
  const commission = Math.round(prix * TAUX_COMMISSION * 100) / 100;
  return { commission, net: Math.round((prix - commission) * 100) / 100 };
}

export type Coordonnee = "email" | "telephone" | "paiement-externe";

const MOTIFS: Array<[Coordonnee, RegExp]> = [
  ["email", /[a-z0-9._%+-]+\s*(@|\(at\)|\[at\]|\sat\s)\s*[a-z0-9.-]+\.[a-z]{2,}/i],
  ["telephone", /(\+33|0033|\b0)\s*[1-9]([\s.-]*\d{2}){4}/],
  ["paiement-externe", /\b(paypal|lydia|virement|iban|western\s*union|wero)\b/i],
];

/**
 * Détecte une tentative d'échange de coordonnées ou de paiement hors plateforme.
 * Retourne le premier type trouvé, ou null si le texte est acceptable.
 */
export function detecterCoordonnees(texte: string): Coordonnee | null {
  for (const [type, motif] of MOTIFS) {
    if (motif.test(texte)) return type;
  }
  return null;
}

export const LIBELLES_COORDONNEES: Record<Coordonnee, string> = {
  email: "une adresse email",
  telephone: "un numéro de téléphone",
  "paiement-externe": "un moyen de paiement externe",
};

export type ControleAnnonce = { libelle: string; ok: boolean };

/** Contrôle automatique d'une annonce avant sa mise en ligne. */
export function controlerAnnonce(annonce: {
  photos: number;
  description: string;
  prix: number;
  fourchetteMarche: [number, number];
}): ControleAnnonce[] {
  const [min, max] = annonce.fourchetteMarche;
  return [
    { libelle: `Au moins 3 photos (${annonce.photos})`, ok: annonce.photos >= 3 },
    {
      libelle: "Description de 150 caractères minimum",
      ok: annonce.description.trim().length >= 150,
    },
    {
      libelle: "Aucune coordonnée personnelle",
      ok: detecterCoordonnees(annonce.description) === null,
    },
    { libelle: "Prix et frais de port renseignés", ok: annonce.prix > 0 },
    {
      libelle: `Prix cohérent avec le marché (${min} – ${max} €)`,
      ok: annonce.prix >= min && annonce.prix <= max,
    },
  ];
}
