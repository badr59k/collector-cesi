import { keycloak } from "./keycloak";

/**
 * Client HTTP de l'API Collector.
 *
 * - URL de base configurable avec VITE_API_URL (par defaut http://localhost:18080).
 * - Les appels publics partent sans jeton.
 * - Les appels authentifies rafraichissent le jeton Keycloak si besoin, puis l'envoient
 *   dans l'en-tete Authorization. Le jeton n'est jamais journalise, stocke ni renvoye
 *   dans un message d'erreur.
 * - Aucun cookie n'est envoye (credentials "omit") : l'API est stateless.
 * - Corps JSON (`corps`) ou multipart (`formulaire`) ; reponse JSON/texte, ou binaire (`reponse: "blob"`).
 */

export const URL_API_PAR_DEFAUT = "http://localhost:18080";

/** Le jeton est rafraichi s'il expire dans moins de 30 secondes. */
const VALIDITE_MINIMALE_JETON_S = 30;

export type TypeErreurApi = "reseau" | "non-authentifie" | "interdit" | "http";

export class ErreurApi extends Error {
  readonly type: TypeErreurApi;
  readonly statut: number | undefined;

  constructor(type: TypeErreurApi, message: string, statut?: number) {
    super(message);
    this.name = "ErreurApi";
    this.type = type;
    this.statut = statut;
  }
}

/** Partie de keycloak-js utilisee par le client : facilite les tests. */
export type SessionKeycloak = {
  readonly authenticated?: boolean;
  readonly token?: string;
  updateToken(validiteMinimaleSecondes: number): Promise<boolean>;
};

export type OptionsRequete = {
  methode?: "GET" | "POST" | "PUT" | "PATCH" | "DELETE";
  /** Corps envoye en JSON. */
  corps?: unknown;
  /**
   * Corps multipart/form-data (envoi de fichiers). Le Content-Type n'est pas defini ici : le
   * navigateur l'ajoute avec la frontiere (boundary) des parties. Exclusif de `corps`.
   */
  formulaire?: FormData;
  /** "blob" : contenu binaire (image) renvoye tel quel. Par defaut : JSON, ou texte brut. */
  reponse?: "json" | "blob";
  /** Valeur de l'en-tete Accept ; "application/json" par defaut. */
  accepte?: string;
  /** Envoie le jeton Keycloak. Faux par defaut : seuls les appels qui en ont besoin le portent. */
  authentifie?: boolean;
  signal?: AbortSignal;
};

export type ClientApi = {
  requete<T>(chemin: string, options?: OptionsRequete): Promise<T>;
};

export function urlDeBase(valeur: string | undefined): string {
  const url = valeur?.trim() || URL_API_PAR_DEFAUT;
  return url.replace(/\/+$/, "");
}

export function creerClientApi(configuration: {
  urlBase: string;
  session: SessionKeycloak;
  fetch?: typeof fetch;
}): ClientApi {
  const urlBase = urlDeBase(configuration.urlBase);
  const executer = configuration.fetch ?? ((entree, init) => fetch(entree, init));

  async function enTeteAutorisation(): Promise<string> {
    const { session } = configuration;
    if (session.authenticated !== true) {
      throw new ErreurApi("non-authentifie", "Connexion requise.");
    }
    try {
      await session.updateToken(VALIDITE_MINIMALE_JETON_S);
    } catch {
      throw new ErreurApi("non-authentifie", "Session expirée, reconnecte-toi.");
    }
    if (!session.token) {
      throw new ErreurApi("non-authentifie", "Connexion requise.");
    }
    return `Bearer ${session.token}`;
  }

  async function requete<T>(chemin: string, options: OptionsRequete = {}): Promise<T> {
    // Chemin relatif obligatoire : le jeton ne doit jamais partir vers un autre hote.
    if (!chemin.startsWith("/") || chemin.startsWith("//")) {
      throw new TypeError(`Chemin d'API invalide : ${chemin}`);
    }

    if (options.corps !== undefined && options.formulaire !== undefined) {
      throw new TypeError("Une requete ne peut pas avoir a la fois un corps JSON et un formulaire.");
    }

    const enTetes = new Headers({ Accept: options.accepte ?? "application/json" });
    if (options.authentifie) {
      enTetes.set("Authorization", await enTeteAutorisation());
    }
    let corps: string | FormData | undefined;
    if (options.corps !== undefined) {
      enTetes.set("Content-Type", "application/json");
      corps = JSON.stringify(options.corps);
    } else if (options.formulaire !== undefined) {
      // Pas de Content-Type : le navigateur ecrit multipart/form-data avec sa boundary.
      corps = options.formulaire;
    }

    let reponse: Response;
    try {
      reponse = await executer(`${urlBase}${chemin}`, {
        method: options.methode ?? "GET",
        headers: enTetes,
        body: corps,
        credentials: "omit",
        signal: options.signal,
      });
    } catch (erreur) {
      if (erreur instanceof DOMException && erreur.name === "AbortError") {
        throw erreur;
      }
      // Panne reseau ou refus CORS : le navigateur ne donne pas plus de details.
      throw new ErreurApi("reseau", "Le serveur Collector est injoignable.");
    }

    if (reponse.status === 401) {
      throw new ErreurApi("non-authentifie", "Connexion requise ou session expirée.", 401);
    }
    if (reponse.status === 403) {
      throw new ErreurApi("interdit", "Action non autorisée pour ce compte.", 403);
    }
    if (!reponse.ok) {
      throw new ErreurApi("http", `Erreur du serveur Collector (${reponse.status}).`, reponse.status);
    }
    if (reponse.status === 204) {
      return undefined as T;
    }
    if (options.reponse === "blob") {
      return (await reponse.blob()) as T;
    }
    const typeContenu = reponse.headers.get("Content-Type") ?? "";
    return (typeContenu.includes("application/json") ? await reponse.json() : await reponse.text()) as T;
  }

  return { requete };
}

/** Client de l'application, branche sur la session Keycloak. */
export const api = /* @__PURE__ */ creerClientApi({
  urlBase: urlDeBase(import.meta.env.VITE_API_URL),
  session: keycloak,
});
