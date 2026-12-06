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

/* ---------- Creation d'une annonce (POST /api/annonces, vendeur connecte) ---------- */

/** Limites identiques a AnnonceRequest cote Spring Boot. */
export const TITRE_MAX = 120;
export const DESCRIPTION_MAX = 255;
const PRIX_CHIFFRES_ENTIERS_MAX = 8;

/** Saisie brute du formulaire Vendre. */
export type SaisieAnnonce = { titre: string; description: string; prix: string };

/** Seuls champs envoyes : le vendeur (claim "sub" du JWT) et le statut sont imposes par le serveur. */
export type NouvelleAnnonce = { titre: string; description: string; prix: number };

export type ErreursSaisie = Partial<Record<keyof SaisieAnnonce, string>>;

/** Espaces acceptes dans un montant saisi a la francaise (« 1 250,50 »). */
const ESPACES_MONTANT = /[\s  ]/g;

/**
 * Lit un prix en euros : « 120 », « 79,90 », « 79.9 », « 1 250,50 ».
 * Le nombre est construit depuis le texte (pas de calcul) : aucune erreur d'arrondi, et
 * JSON.stringify le renvoie a l'identique (au plus 10 chiffres significatifs).
 */
export function lirePrix(saisie: string): { prix: number } | { erreur: string } {
  const texte = saisie.replace(ESPACES_MONTANT, "");
  if (texte === "") {
    return { erreur: "Le prix est obligatoire." };
  }
  const montant = /^(\d+)(?:[.,](\d+))?$/.exec(texte);
  if (!montant) {
    return { erreur: "Saisis un montant positif en euros, par exemple 120 ou 79,90." };
  }
  const entier = montant[1].replace(/^0+(?=\d)/, "");
  const decimales = montant[2] ?? "";
  if (decimales.length > 2) {
    return { erreur: "Le prix ne peut pas avoir plus de 2 décimales." };
  }
  if (entier.length > PRIX_CHIFFRES_ENTIERS_MAX) {
    return { erreur: "Le prix ne peut pas dépasser 99 999 999,99 €." };
  }
  const prix = Number(decimales ? `${entier}.${decimales}` : entier);
  if (prix <= 0) {
    return { erreur: "Le prix doit être supérieur à 0 €." };
  }
  return { prix };
}

function validerTexte(valeur: string, nom: "titre" | "description", max: number): string | undefined {
  const texte = valeur.trim();
  if (texte === "") {
    return nom === "titre" ? "Le titre est obligatoire." : "La description est obligatoire.";
  }
  if (texte.length > max) {
    const article = nom === "titre" ? "Le titre" : "La description";
    return `${article} ne doit pas dépasser ${max} caractères (actuellement ${texte.length}).`;
  }
  return undefined;
}

/**
 * Valide la saisie avec les memes regles que le serveur. Renvoie l'annonce a envoyer
 * (textes sans espaces en bordure) ou null, et le message d'erreur de chaque champ invalide.
 */
export function validerSaisie(saisie: SaisieAnnonce): { annonce: NouvelleAnnonce | null; erreurs: ErreursSaisie } {
  const erreurs: ErreursSaisie = {};
  const erreurTitre = validerTexte(saisie.titre, "titre", TITRE_MAX);
  const erreurDescription = validerTexte(saisie.description, "description", DESCRIPTION_MAX);
  const prix = lirePrix(saisie.prix);
  if (erreurTitre) erreurs.titre = erreurTitre;
  if (erreurDescription) erreurs.description = erreurDescription;
  if ("erreur" in prix) erreurs.prix = prix.erreur;

  if (erreurTitre || erreurDescription || "erreur" in prix) {
    return { annonce: null, erreurs };
  }
  return {
    annonce: { titre: saisie.titre.trim(), description: saisie.description.trim(), prix: prix.prix },
    erreurs,
  };
}

/**
 * Cree une annonce pour le vendeur connecte. Le jeton Keycloak est envoye ; l'annonce est
 * creee EN_ATTENTE de moderation et n'est pas encore visible dans le catalogue public.
 */
/** Seul statut attendu pour une annonce qui vient d'etre creee. */
const STATUT_EN_ATTENTE = "EN_ATTENTE";

export async function creerAnnonce(annonce: NouvelleAnnonce, client: ClientApi = api): Promise<Annonce> {
  // Corps construit champ par champ : aucune autre propriete ne peut partir vers l'API.
  const corps: NouvelleAnnonce = { titre: annonce.titre, description: annonce.description, prix: annonce.prix };
  const reponse = await client.requete<unknown>("/api/annonces", { methode: "POST", authentifie: true, corps });
  // Toute autre reponse (forme ou statut inattendus) est une anomalie : jamais de confirmation.
  if (!estAnnonce(reponse) || reponse.statut !== STATUT_EN_ATTENTE) {
    // L'annonce a pu etre creee : on le dit, pour eviter un doublon par une nouvelle soumission.
    throw new ErreurApi(
      "http",
      "Le serveur a répondu de façon inattendue : ton annonce a peut-être été créée. Vérifie avec un administrateur avant de la soumettre à nouveau.",
    );
  }
  return reponse;
}

/* ---------- Moderation (administrateur, routes /api/admin/annonces) ---------- */

export type DecisionModeration = "approuver" | "refuser";

/** Statut que l'API doit renvoyer apres chaque decision. */
const STATUT_APRES_DECISION: Record<DecisionModeration, string> = {
  approuver: "PUBLIEE",
  refuser: "REFUSEE",
};

/**
 * Annonces en attente de moderation (role ADMIN, jeton envoye). Chaque element doit etre une
 * annonce EN_ATTENTE : toute autre reponse est une anomalie.
 */
export async function listerAnnoncesEnAttente(signal?: AbortSignal, client: ClientApi = api): Promise<Annonce[]> {
  const reponse = await client.requete<unknown>("/api/admin/annonces/en-attente", { authentifie: true, signal });
  if (!Array.isArray(reponse) || !reponse.every((a) => estAnnonce(a) && a.statut === STATUT_EN_ATTENTE)) {
    throw new ErreurApi("http", REPONSE_INATTENDUE);
  }
  return reponse;
}

async function deciderModeration(id: number, decision: DecisionModeration, client: ClientApi): Promise<Annonce> {
  if (!Number.isSafeInteger(id) || id <= 0) {
    throw new ErreurApi("http", "Annonce introuvable.", 404);
  }
  // Aucun corps : le statut cible est impose par la route appelee, jamais envoye par le navigateur.
  const reponse = await client.requete<unknown>(`/api/admin/annonces/${id}/${decision}`, {
    methode: "POST",
    authentifie: true,
  });
  if (!estAnnonce(reponse) || reponse.id !== id || reponse.statut !== STATUT_APRES_DECISION[decision]) {
    // La decision a pu etre appliquee : ne pas annoncer d'echec, faire verifier la file.
    throw new ErreurApi(
      "http",
      "Le serveur a répondu de façon inattendue : la décision a peut-être été enregistrée. Actualise la file avant de réessayer.",
    );
  }
  return reponse;
}

/** EN_ATTENTE -> PUBLIEE. L'annonce devient visible dans le catalogue public. */
export function approuverAnnonce(id: number, client: ClientApi = api): Promise<Annonce> {
  return deciderModeration(id, "approuver", client);
}

/** EN_ATTENTE -> REFUSEE. L'annonce reste invisible du catalogue public. */
export function refuserAnnonce(id: number, client: ClientApi = api): Promise<Annonce> {
  return deciderModeration(id, "refuser", client);
}

/* ---------- Espace vendeur (annonces du vendeur connecte) ---------- */

/** Statuts qu'une annonce du vendeur peut avoir. */
export const STATUTS_ANNONCE = ["EN_ATTENTE", "PUBLIEE", "REFUSEE"] as const;

function estStatutConnu(statut: string): boolean {
  return (STATUTS_ANNONCE as readonly string[]).includes(statut);
}

function verifierIdentifiant(id: number): void {
  if (!Number.isSafeInteger(id) || id <= 0) {
    throw new ErreurApi("http", "Annonce introuvable.", 404);
  }
}

/**
 * Annonces du vendeur connecte, tous statuts, les plus recentes d'abord (jeton envoye).
 * Le vendeur est designe par le jeton : aucun identifiant de vendeur n'est transmis.
 */
export async function listerMesAnnonces(signal?: AbortSignal, client: ClientApi = api): Promise<Annonce[]> {
  const reponse = await client.requete<unknown>("/api/annonces/mes-annonces", { authentifie: true, signal });
  if (!Array.isArray(reponse) || !reponse.every((a) => estAnnonce(a) && estStatutConnu(a.statut))) {
    throw new ErreurApi("http", REPONSE_INATTENDUE);
  }
  return reponse;
}

/**
 * Modifie titre, description et prix d'une annonce du vendeur. Le serveur la remet EN_ATTENTE :
 * une annonce publiee quitte le catalogue jusqu'a sa nouvelle validation.
 */
export async function modifierAnnonce(id: number, annonce: NouvelleAnnonce, client: ClientApi = api): Promise<Annonce> {
  verifierIdentifiant(id);
  // Corps construit champ par champ : ni statut ni vendeur ne peuvent partir vers l'API.
  const corps: NouvelleAnnonce = { titre: annonce.titre, description: annonce.description, prix: annonce.prix };
  const reponse = await client.requete<unknown>(`/api/annonces/${id}`, { methode: "PUT", authentifie: true, corps });
  if (!estAnnonce(reponse) || reponse.id !== id || reponse.statut !== STATUT_EN_ATTENTE) {
    throw new ErreurApi(
      "http",
      "Le serveur a répondu de façon inattendue : la modification a peut-être été enregistrée. Actualise tes annonces avant de réessayer.",
    );
  }
  return reponse;
}

/** Supprime definitivement une annonce du vendeur ; seul un 204 (sans corps) confirme la suppression. */
export async function supprimerAnnonce(id: number, client: ClientApi = api): Promise<void> {
  verifierIdentifiant(id);
  const reponse = await client.requete<unknown>(`/api/annonces/${id}`, { methode: "DELETE", authentifie: true });
  if (reponse !== undefined) {
    throw new ErreurApi(
      "http",
      "Le serveur a répondu de façon inattendue : la suppression a peut-être été appliquée. Actualise tes annonces avant de réessayer.",
    );
  }
}
