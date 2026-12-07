import { describe, expect, it, vi } from "vitest";
import { creerClientApi, ErreurApi, urlDeBase, URL_API_PAR_DEFAUT, type SessionKeycloak } from "./api";

const JETON = "jeton-secret-de-test";

function sessionConnectee(): SessionKeycloak & { updateToken: ReturnType<typeof vi.fn> } {
  return { authenticated: true, token: JETON, updateToken: vi.fn().mockResolvedValue(true) };
}

function reponseJson(corps: unknown, statut = 200): Response {
  return new Response(JSON.stringify(corps), { status: statut, headers: { "Content-Type": "application/json" } });
}

function client(options: { session?: SessionKeycloak; reponse?: Response | Error } = {}) {
  const fetch = vi.fn<typeof globalThis.fetch>();
  const reponse = options.reponse ?? reponseJson({ ok: true });
  if (reponse instanceof Error) fetch.mockRejectedValue(reponse);
  else fetch.mockResolvedValue(reponse);
  const session = options.session ?? sessionConnectee();
  return { fetch, session, api: creerClientApi({ urlBase: "http://api.test/", session, fetch }) };
}

function enTetes(fetch: ReturnType<typeof vi.fn>): Headers {
  return fetch.mock.calls[0][1].headers as Headers;
}

async function erreurDe(promesse: Promise<unknown>): Promise<ErreurApi> {
  const erreur = await promesse.then(
    () => undefined,
    (e: unknown) => e,
  );
  expect(erreur).toBeInstanceOf(ErreurApi);
  return erreur as ErreurApi;
}

describe("urlDeBase", () => {
  it("utilise l'URL par défaut si VITE_API_URL est absente ou vide", () => {
    expect(urlDeBase(undefined)).toBe(URL_API_PAR_DEFAUT);
    expect(urlDeBase("  ")).toBe(URL_API_PAR_DEFAUT);
  });

  it("retire les barres obliques finales", () => {
    expect(urlDeBase("https://api.collector.test//")).toBe("https://api.collector.test");
  });
});

describe("appels publics", () => {
  it("n'envoie ni jeton ni cookie et ne touche pas à Keycloak", async () => {
    const { api, fetch, session } = client();

    await expect(api.requete("/api/annonces")).resolves.toEqual({ ok: true });

    expect(fetch).toHaveBeenCalledWith("http://api.test/api/annonces", expect.objectContaining({ method: "GET", credentials: "omit" }));
    expect(enTetes(fetch).has("Authorization")).toBe(false);
    expect(session.updateToken).not.toHaveBeenCalled();
  });

  it("renvoie le texte brut si la réponse n'est pas du JSON", async () => {
    const { api } = client({ reponse: new Response("Bienvenue", { headers: { "Content-Type": "text/plain" } }) });

    await expect(api.requete<string>("/api/annonces")).resolves.toBe("Bienvenue");
  });

  it("renvoie undefined pour une réponse 204", async () => {
    const { api } = client({ reponse: new Response(null, { status: 204 }) });

    await expect(api.requete("/api/annonces/1", { methode: "DELETE" })).resolves.toBeUndefined();
  });
});

describe("appels authentifiés", () => {
  it("rafraîchit le jeton (30 s) avant d'envoyer Authorization: Bearer", async () => {
    const session = sessionConnectee();
    const { api, fetch } = client({ session });

    await api.requete("/api/annonces", { authentifie: true });

    expect(session.updateToken).toHaveBeenCalledWith(30);
    expect(session.updateToken.mock.invocationCallOrder[0]).toBeLessThan(fetch.mock.invocationCallOrder[0]);
    expect(enTetes(fetch).get("Authorization")).toBe(`Bearer ${JETON}`);
  });

  it("envoie le corps en JSON avec Content-Type", async () => {
    const { api, fetch } = client();

    await api.requete("/api/annonces", { methode: "POST", corps: { titre: "Game Boy" }, authentifie: true });

    expect(fetch.mock.calls[0][1]?.method).toBe("POST");
    expect(fetch.mock.calls[0][1]?.body).toBe('{"titre":"Game Boy"}');
    expect(enTetes(fetch).get("Content-Type")).toBe("application/json");
  });

  it("refuse sans appel réseau si l'utilisateur n'est pas connecté", async () => {
    const session: SessionKeycloak = { authenticated: false, updateToken: vi.fn() };
    const { api, fetch } = client({ session });

    expect((await erreurDe(api.requete("/api/annonces", { authentifie: true }))).type).toBe("non-authentifie");
    expect(fetch).not.toHaveBeenCalled();
  });

  it("refuse sans appel réseau si le jeton ne peut pas être rafraîchi", async () => {
    const session = sessionConnectee();
    session.updateToken.mockRejectedValue(new Error("refresh token expiré"));
    const { api, fetch } = client({ session });

    expect((await erreurDe(api.requete("/api/annonces", { authentifie: true }))).type).toBe("non-authentifie");
    expect(fetch).not.toHaveBeenCalled();
  });

  it("refuse un chemin absolu pour ne jamais envoyer le jeton à un autre hôte", async () => {
    const { api, fetch } = client();

    await expect(api.requete("https://autre.example/vol", { authentifie: true })).rejects.toThrow(TypeError);
    await expect(api.requete("//autre.example/vol", { authentifie: true })).rejects.toThrow(TypeError);
    expect(fetch).not.toHaveBeenCalled();
  });
});

describe("gestion des erreurs", () => {
  it.each([
    [401, "non-authentifie"],
    [403, "interdit"],
    [500, "http"],
    [404, "http"],
  ] as const)("HTTP %i devient une erreur « %s »", async (statut, type) => {
    const { api } = client({ reponse: new Response("", { status: statut }) });

    const erreur = await erreurDe(api.requete("/api/annonces", { authentifie: true }));

    expect(erreur.type).toBe(type);
    expect(erreur.statut).toBe(statut);
  });

  it("transforme une panne réseau ou un refus CORS en erreur « reseau »", async () => {
    const { api } = client({ reponse: new TypeError("Failed to fetch") });

    expect((await erreurDe(api.requete("/api/annonces"))).type).toBe("reseau");
  });

  it("laisse passer une annulation volontaire", async () => {
    const { api } = client({ reponse: new DOMException("annulé", "AbortError") });

    await expect(api.requete("/api/annonces")).rejects.toMatchObject({ name: "AbortError" });
  });

  it("n'expose jamais le jeton dans une erreur", async () => {
    const { api } = client({ reponse: new Response("", { status: 401 }) });

    const erreur = await erreurDe(api.requete("/api/annonces", { authentifie: true }));

    expect(`${erreur.message} ${String(erreur)} ${JSON.stringify(erreur)}`).not.toContain(JETON);
  });
});

describe("envoi de fichiers et contenu binaire", () => {
  it("envoie un FormData tel quel, sans Content-Type manuel, avec le jeton rafraîchi", async () => {
    const session = sessionConnectee();
    const { api, fetch } = client({ session, reponse: reponseJson({ id: 1 }, 201) });
    const formulaire = new FormData();
    formulaire.append("fichier", new File([new Uint8Array([1, 2, 3])], "photo.png", { type: "image/png" }));

    await expect(api.requete("/api/annonces/7/photos", { methode: "POST", authentifie: true, formulaire })).resolves.toEqual({ id: 1 });

    const init = fetch.mock.calls[0][1];
    expect(init?.body).toBe(formulaire);
    expect(init?.credentials).toBe("omit");
    // Le navigateur ajoute multipart/form-data avec la boundary : rien n'est impose ici.
    expect(enTetes(fetch).has("Content-Type")).toBe(false);
    expect(enTetes(fetch).get("Accept")).toBe("application/json");
    expect(enTetes(fetch).get("Authorization")).toBe(`Bearer ${JETON}`);
    expect(session.updateToken).toHaveBeenCalledWith(30);
  });

  it("refuse un corps JSON et un formulaire dans la même requête", async () => {
    const { api, fetch } = client();

    await expect(api.requete("/api/annonces", { methode: "POST", corps: {}, formulaire: new FormData() })).rejects.toThrow(TypeError);
    expect(fetch).not.toHaveBeenCalled();
  });

  it("renvoie le contenu binaire avec l'en-tête Accept demandé", async () => {
    const octets = new Uint8Array([0x89, 0x50, 0x4e, 0x47]);
    const { api, fetch } = client({ reponse: new Response(octets, { headers: { "Content-Type": "image/png" } }) });

    const contenu = await api.requete<Blob>("/api/annonces/7/photos/3/contenu", {
      authentifie: true,
      reponse: "blob",
      accepte: "image/png, image/webp",
    });

    expect(contenu.type).toBe("image/png");
    expect(new Uint8Array(await contenu.arrayBuffer())).toEqual(octets);
    expect(enTetes(fetch).get("Accept")).toBe("image/png, image/webp");
  });

  it("conserve le comportement JSON par défaut", async () => {
    const { api, fetch } = client();

    await expect(api.requete("/api/annonces")).resolves.toEqual({ ok: true });
    expect(enTetes(fetch).get("Accept")).toBe("application/json");
    expect(fetch.mock.calls[0][1]?.body).toBeUndefined();
  });

  it.each([409, 413, 415, 422, 503])("HTTP %i garde son statut pour un message adapté", async (statut) => {
    const { api } = client({ reponse: new Response("", { status: statut }) });

    const erreur = await erreurDe(api.requete("/api/annonces/7/photos", { methode: "POST", authentifie: true, formulaire: new FormData() }));

    expect(erreur.type).toBe("http");
    expect(erreur.statut).toBe(statut);
  });
});
