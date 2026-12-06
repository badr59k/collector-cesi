import { ErreurApi } from "./api";

/**
 * Diagnostic de developpement : verifie qu'un vrai JWT Keycloak traverse CORS
 * et est accepte par le backend. Affiche uniquement en mode developpement
 * (voir Espace.tsx), a supprimer apres validation.
 *
 * GET /api/annonces/brouillons n'est autorisee pour personne (route non declaree dans
 * SecurityConfig, et non numerique donc jamais lue comme un identifiant d'annonce) :
 * un 403 prouve que le jeton a ete accepte (authentification reussie) puis l'acces refuse.
 * Le jeton n'est jamais affiche ni journalise : seuls des messages fixes sont montres.
 */

export const ROUTE_DIAGNOSTIC = "/api/annonces/brouillons";

export type ResultatDiagnostic = { reussi: boolean; message: string };

export function interpreterDiagnostic(erreur: unknown): ResultatDiagnostic {
  if (!(erreur instanceof ErreurApi)) {
    return { reussi: false, message: "Échec : erreur inattendue pendant le diagnostic." };
  }
  switch (erreur.type) {
    case "interdit":
      return { reussi: true, message: "Connexion API OK : JWT accepté par le backend, accès refusé comme prévu (403)." };
    case "non-authentifie":
      return erreur.statut === 401
        ? { reussi: false, message: "Échec d'authentification : le backend a rejeté le jeton (401)." }
        : { reussi: false, message: "Échec : non connecté ou session expirée, aucun appel envoyé." };
    case "reseau":
      return { reussi: false, message: "Échec de connexion : backend injoignable ou requête bloquée par CORS." };
    default:
      return { reussi: false, message: `Échec : réponse inattendue du backend (${erreur.statut}).` };
  }
}
