import { api, ErreurApi, type ClientApi } from "./api";

/**
 * Lecture du catalogue public (annonces-service).
 *
 * Contrat : GET /api/annonces (annonces PUBLIEE) et GET /api/annonces/{id} (publiee ou 404).
 * Ces routes sont publiques : aucun jeton n'est envoye. Les reponses sont verifiees avant
 * affichage, pour ne jamais rendre un objet inattendu.
 */

/** Annonce telle que renvoyee par l'API (AnnonceResponse cote Spring Boot). */
export type Annonce = {
  id: number;
  titre: string;
  description: string;
  prix: number;
  statut: string;
};

const REPONSE_INATTENDUE = "Réponse inattendue du serveur Collector.";

function estAnnonce(valeur: unknown): valeur is Annonce {
  if (typeof valeur !== "object" || valeur === null) {
    return false;
  }
  const a = valeur as Record<string, unknown>;
  return (
    typeof a.id === "number" &&
    Number.isSafeInteger(a.id) &&
    a.id > 0 &&
    typeof a.titre === "string" &&
    typeof a.description === "string" &&
    typeof a.prix === "number" &&
    Number.isFinite(a.prix) &&
    typeof a.statut === "string"
  );
}

/** Annonces publiees, dans l'ordre renvoye par l'API. */
export async function listerAnnonces(signal?: AbortSignal, client: ClientApi = api): Promise<Annonce[]> {
  const reponse = await client.requete<unknown>("/api/annonces", { signal });
  if (!Array.isArray(reponse) || !reponse.every(estAnnonce)) {
    throw new ErreurApi("http", REPONSE_INATTENDUE);
  }
  return reponse;
}

/** Annonce publiee d'identifiant donne ; ErreurApi de statut 404 si elle n'est pas en ligne. */
export async function lireAnnonce(id: number, signal?: AbortSignal, client: ClientApi = api): Promise<Annonce> {
  if (!Number.isSafeInteger(id) || id <= 0) {
    throw new ErreurApi("http", "Annonce introuvable.", 404);
  }
  const reponse = await client.requete<unknown>(`/api/annonces/${id}`, { signal });
  if (!estAnnonce(reponse) || reponse.id !== id) {
    throw new ErreurApi("http", REPONSE_INATTENDUE);
  }
  return reponse;
}

/** Vrai si l'erreur signifie que l'annonce n'existe pas ou n'est pas publiee. */
export function estIntrouvable(erreur: unknown): boolean {
  return erreur instanceof ErreurApi && erreur.statut === 404;
}

/** Message affichable pour une erreur de chargement (jamais de detail technique). */
export function messageErreur(erreur: unknown): string {
  if (erreur instanceof ErreurApi && erreur.type === "reseau") {
    return "Le serveur Collector est injoignable. Vérifie ta connexion, puis réessaie.";
  }
  if (erreur instanceof ErreurApi) {
    return erreur.message;
  }
  return "Une erreur inattendue est survenue.";
}

export type TriAnnonces = "recents" | "prix-croissant" | "prix-decroissant";

/**
 * Tri cote navigateur d'une liste deja chargee (nouvelle liste, l'originale est conservee).
 * "recents" : identifiant decroissant, PostgreSQL attribuant les identifiants dans l'ordre
 * de creation. A prix egal, l'ordre reste stable par identifiant.
 */
export function trierAnnonces(annonces: readonly Annonce[], tri: TriAnnonces): Annonce[] {
  const copie = [...annonces];
  switch (tri) {
    case "prix-croissant":
      return copie.sort((a, b) => a.prix - b.prix || a.id - b.id);
    case "prix-decroissant":
      return copie.sort((a, b) => b.prix - a.prix || a.id - b.id);
    default:
      return copie.sort((a, b) => b.id - a.id);
  }
}
