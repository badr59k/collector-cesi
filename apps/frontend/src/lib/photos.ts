import { api, ErreurApi, type ClientApi } from "./api";

/**
 * Photos des annonces (annonces-service, routes /api/annonces/{id}/photos).
 *
 * - Les fichiers sont controles ici avec les memes limites que le serveur (format, taille,
 *   nombre), mais le serveur reste seul juge : il verifie aussi la signature et le decodage.
 * - Les reponses sont verifiees avant usage. Les chemins sont toujours construits a partir
 *   d'identifiants entiers controles : aucune URL fournie par le serveur n'est suivie, et le
 *   jeton ne peut partir que vers l'API Collector (voir api.ts).
 * - Les images privees sont lues avec le jeton (fetch authentifie) puis affichees par une URL
 *   locale blob: ; une balise <img> ne pourrait pas envoyer l'en-tete Authorization.
 */

/** Photo telle que renvoyee par l'API (PhotoResponse cote Spring Boot). */
export type PhotoAnnonce = {
  id: number;
  annonceId: number;
  ordre: number;
  typeMime: TypePhoto;
  taille: number;
  largeur: number;
  hauteur: number;
};

/** Limites identiques au serveur (ValidateurImage, PhotoAnnonce.MAXIMUM_PAR_ANNONCE). */
export const PHOTOS_MAX = 5;
export const TAILLE_PHOTO_MAX = 5 * 1024 * 1024;
export const TYPES_PHOTO = ["image/jpeg", "image/png", "image/webp"] as const;
export type TypePhoto = (typeof TYPES_PHOTO)[number];

/** Valeur de l'attribut accept des champs de fichier. */
export const ACCEPT_PHOTOS = TYPES_PHOTO.join(",");

const REPONSE_INATTENDUE = "Réponse inattendue du serveur Collector.";

function estTypePhoto(valeur: unknown): valeur is TypePhoto {
  return typeof valeur === "string" && (TYPES_PHOTO as readonly string[]).includes(valeur);
}

/** Entier strictement positif (identifiant, taille, dimension). */
function estIdentifiant(valeur: unknown): valeur is number {
  return typeof valeur === "number" && Number.isSafeInteger(valeur) && valeur > 0;
}

function verifierIdentifiant(id: number, message: string): void {
  if (!estIdentifiant(id)) {
    throw new ErreurApi("http", message, 404);
  }
}

/** Chemin des photos d'une annonce, construit uniquement a partir d'un identifiant controle. */
function cheminPhotos(annonceId: number): string {
  verifierIdentifiant(annonceId, "Annonce introuvable.");
  return `/api/annonces/${annonceId}/photos`;
}

function cheminPhoto(annonceId: number, photoId: number): string {
  verifierIdentifiant(photoId, "Photo introuvable.");
  return `${cheminPhotos(annonceId)}/${photoId}`;
}

/**
 * Verifie une photo de l'annonce attendue et n'en garde que les champs utiles. Le chemin
 * « contenu » renvoye doit etre exactement celui de l'API pour cette photo ; il n'est pas suivi.
 */
function lirePhoto(valeur: unknown, annonceId: number): PhotoAnnonce | null {
  if (typeof valeur !== "object" || valeur === null) {
    return null;
  }
  const p = valeur as Record<string, unknown>;
  if (
    !estIdentifiant(p.id) ||
    p.annonceId !== annonceId ||
    typeof p.ordre !== "number" ||
    !Number.isInteger(p.ordre) ||
    p.ordre < 1 ||
    p.ordre > PHOTOS_MAX ||
    !estTypePhoto(p.typeMime) ||
    !estIdentifiant(p.taille) ||
    p.taille > TAILLE_PHOTO_MAX ||
    !estIdentifiant(p.largeur) ||
    !estIdentifiant(p.hauteur) ||
    p.contenu !== `/api/annonces/${annonceId}/photos/${p.id}/contenu`
  ) {
    return null;
  }
  return { id: p.id, annonceId, ordre: p.ordre, typeMime: p.typeMime, taille: p.taille, largeur: p.largeur, hauteur: p.hauteur };
}

/* ---------- Controle des fichiers avant envoi ---------- */

/** Taille lisible : « 5 Mo », « 820 Ko ». */
export function formaterTaille(octets: number): string {
  if (octets >= 1024 * 1024) {
    const mo = octets / (1024 * 1024);
    return `${Number.isInteger(mo) ? mo : mo.toFixed(1).replace(".", ",")} Mo`;
  }
  return `${Math.max(1, Math.round(octets / 1024))} Ko`;
}

/** Message de refus d'un fichier, ou null s'il peut etre envoye. */
export function verifierFichierPhoto(fichier: File): string | null {
  if (!estTypePhoto(fichier.type)) {
    return `« ${fichier.name} » n'est pas une image JPEG, PNG ou WebP.`;
  }
  if (fichier.size === 0) {
    return `« ${fichier.name} » est vide.`;
  }
  if (fichier.size > TAILLE_PHOTO_MAX) {
    return `« ${fichier.name} » dépasse ${formaterTaille(TAILLE_PHOTO_MAX)} (${formaterTaille(fichier.size)}).`;
  }
  return null;
}

/**
 * Trie une selection : fichiers acceptes dans la limite des places restantes, et un message
 * pour chaque fichier refuse (format, taille, ou nombre maximal atteint).
 */
export function trierSelection(fichiers: readonly File[], placesRestantes: number): { acceptes: File[]; refus: string[] } {
  const acceptes: File[] = [];
  const refus: string[] = [];
  let horsLimite = 0;
  for (const fichier of fichiers) {
    const motif = verifierFichierPhoto(fichier);
    if (motif) {
      refus.push(motif);
    } else if (acceptes.length < placesRestantes) {
      acceptes.push(fichier);
    } else {
      horsLimite++;
    }
  }
  if (horsLimite > 0) {
    refus.push(
      `${PHOTOS_MAX} photos maximum par annonce : ${horsLimite} ${horsLimite > 1 ? "fichiers n'ont pas été ajoutés" : "fichier n'a pas été ajouté"}.`,
    );
  }
  return { acceptes, refus };
}

/* ---------- Appels a l'API ---------- */

/**
 * Photos d'une annonce, par position croissante. `authentifie` : jeton envoye, obligatoire
 * pour les annonces non publiees du vendeur.
 */
export async function listerPhotos(
  annonceId: number,
  options: { authentifie?: boolean; signal?: AbortSignal } = {},
  client: ClientApi = api,
): Promise<PhotoAnnonce[]> {
  const reponse = await client.requete<unknown>(cheminPhotos(annonceId), {
    authentifie: options.authentifie ?? false,
    signal: options.signal,
  });
  if (!Array.isArray(reponse)) {
    throw new ErreurApi("http", REPONSE_INATTENDUE);
  }
  const photos = reponse.map((p) => lirePhoto(p, annonceId));
  if (photos.some((p) => p === null) || photos.length > PHOTOS_MAX) {
    throw new ErreurApi("http", REPONSE_INATTENDUE);
  }
  return [...(photos as PhotoAnnonce[])].sort((a, b) => a.ordre - b.ordre);
}

/**
 * Ajoute une photo a une annonce du vendeur connecte (multipart, partie « fichier »).
 * Le nom du fichier n'est pas transmis : le serveur ne l'utilise pas.
 */
export async function ajouterPhoto(annonceId: number, fichier: File, client: ClientApi = api): Promise<PhotoAnnonce> {
  const chemin = cheminPhotos(annonceId);
  const formulaire = new FormData();
  formulaire.append("fichier", fichier, "photo");
  const reponse = await client.requete<unknown>(chemin, { methode: "POST", authentifie: true, formulaire });
  const photo = lirePhoto(reponse, annonceId);
  if (!photo) {
    // La photo a pu etre enregistree : ne pas affirmer l'echec.
    throw new ErreurApi(
      "http",
      "Le serveur a répondu de façon inattendue : la photo a peut-être été ajoutée. Actualise avant de réessayer.",
    );
  }
  return photo;
}

/** Supprime une photo d'une annonce du vendeur ; seul un 204 (sans corps) confirme la suppression. */
export async function supprimerPhoto(annonceId: number, photoId: number, client: ClientApi = api): Promise<void> {
  const reponse = await client.requete<unknown>(cheminPhoto(annonceId, photoId), { methode: "DELETE", authentifie: true });
  if (reponse !== undefined) {
    throw new ErreurApi(
      "http",
      "Le serveur a répondu de façon inattendue : la photo a peut-être été retirée. Actualise avant de réessayer.",
    );
  }
}

/**
 * Octets d'une photo (Blob), lus par l'API avec le jeton si `authentifie`. Seul un contenu
 * JPEG, PNG ou WebP est accepte : aucun autre type ne sera affiche.
 */
export async function chargerContenuPhoto(
  photo: Pick<PhotoAnnonce, "id" | "annonceId">,
  options: { authentifie?: boolean; signal?: AbortSignal } = {},
  client: ClientApi = api,
): Promise<Blob> {
  const contenu = await client.requete<unknown>(`${cheminPhoto(photo.annonceId, photo.id)}/contenu`, {
    authentifie: options.authentifie ?? false,
    signal: options.signal,
    reponse: "blob",
    accepte: TYPES_PHOTO.join(", "),
  });
  const type = contenu instanceof Blob ? contenu.type.split(";")[0].trim().toLowerCase() : "";
  if (!(contenu instanceof Blob) || !estTypePhoto(type) || contenu.size === 0) {
    throw new ErreurApi("http", REPONSE_INATTENDUE);
  }
  return contenu;
}

/* ---------- Messages ---------- */

export type ActionPhoto = "lecture" | "ajout" | "suppression";

/**
 * Message affichable pour une erreur sur les photos (jamais de jeton ni de detail technique).
 * `incertain` : l'operation a pu aboutir malgre l'erreur (coupure reseau, reponse inattendue).
 */
export function erreurPhoto(erreur: unknown, action: ActionPhoto): { message: string; reconnexion: boolean; incertain: boolean } {
  const resultat = (message: string, options: { reconnexion?: boolean; incertain?: boolean } = {}) => ({
    message,
    reconnexion: options.reconnexion ?? false,
    incertain: options.incertain ?? false,
  });
  if (!(erreur instanceof ErreurApi)) {
    return resultat("Une erreur inattendue est survenue. Actualise avant de réessayer.", { incertain: action !== "lecture" });
  }
  if (erreur.type === "non-authentifie") {
    return resultat("Ta session a expiré ou tu n'es plus connecté. Reconnecte-toi, puis réessaie.", { reconnexion: true });
  }
  if (erreur.type === "interdit") {
    return resultat(
      action === "lecture"
        ? "Accès refusé : ton compte ne peut pas consulter ces photos."
        : "Action refusée : ton compte n'a pas les droits de vendeur nécessaires pour gérer ces photos.",
    );
  }
  if (erreur.type === "reseau") {
    switch (action) {
      case "ajout":
        return resultat("Impossible de confirmer l'envoi de la photo : elle a peut-être été ajoutée.", { incertain: true });
      case "suppression":
        return resultat("Impossible de confirmer le retrait de la photo : il a peut-être été appliqué.", { incertain: true });
      default:
        return resultat("Le serveur Collector est injoignable. Vérifie ta connexion, puis réessaie.");
    }
  }
  switch (erreur.statut) {
    case 404:
      return resultat(action === "suppression" ? "Cette photo n'existe plus ou n'est plus accessible." : "Cette annonce est introuvable ou n'est plus accessible.");
    case 409:
      return resultat(`Cette annonce a déjà ${PHOTOS_MAX} photos : retire une photo avant d'en ajouter une autre.`);
    case 413:
      return resultat(`Photo refusée : elle dépasse ${formaterTaille(TAILLE_PHOTO_MAX)}.`);
    case 415:
      return resultat("Photo refusée : seuls les formats JPEG, PNG et WebP sont acceptés.");
    case 422:
      return resultat("Photo refusée : l'image est illisible, corrompue ou trop grande (8000 pixels par côté au maximum).");
    case 503:
      return resultat("Le stockage des photos est momentanément indisponible. Réessaie dans quelques instants.");
    case undefined:
      // Reponse inattendue d'un serveur qui a pu appliquer l'operation.
      return resultat(erreur.message, { incertain: action !== "lecture" });
    default:
      if (erreur.statut >= 500) {
        return resultat(`Erreur du serveur Collector (${erreur.statut}). Réessaie dans quelques instants.`, { incertain: action !== "lecture" });
      }
      return resultat(erreur.message);
  }
}

/** Vrai si le serveur a refuse ce fichier precis (taille, format, image illisible) : inutile de le renvoyer. */
export function estFichierRefuse(erreur: unknown): boolean {
  return erreur instanceof ErreurApi && (erreur.statut === 413 || erreur.statut === 415 || erreur.statut === 422);
}
