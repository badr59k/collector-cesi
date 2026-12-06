import { describe, expect, it, vi } from "vitest";
import { creerClientApi, ErreurApi, type SessionKeycloak } from "./api";
import { estIntrouvable, lireAnnonce, listerAnnonces, messageErreur, trierAnnonces, type Annonce } from "./annonces";

const GAME_BOY: Annonce = { id: 3, titre: "Game Boy DMG-01", description: "Console de 1989", prix: 140, statut: "PUBLIEE" };
const VINYLE: Annonce = { id: 5, titre: "Vinyle Homework", description: "Pressage 1997", prix: 80, statut: "PUBLIEE" };

function reponseJson(corps: unknown, statut = 200): Response {
  return new Response(JSON.stringify(corps), { status: statut, headers: { "Content-Type": "application/json" } });
}

/** Vrai client HTTP, avec une session connectee : les GET publics ne doivent pas s'en servir. */
function client(reponse: Response) {
  const fetch = vi.fn<typeof globalThis.fetch>().mockResolvedValue(reponse);
  const session: SessionKeycloak = { authenticated: true, token: "jeton-secret", updateToken: vi.fn().mockResolvedValue(true) };
  return { fetch, session, api: creerClientApi({ urlBase: "http://api.test", session, fetch }) };
}

describe("listerAnnonces", () => {
  it("lit GET /api/annonces sans jeton ni cookie", async () => {
    const { fetch, session, api } = client(reponseJson([GAME_BOY, VINYLE]));

    await expect(listerAnnonces(undefined, api)).resolves.toEqual([GAME_BOY, VINYLE]);

    const [url, init] = fetch.mock.calls[0];
    expect(url).toBe("http://api.test/api/annonces");
    expect(init?.method).toBe("GET");
    expect(init?.credentials).toBe("omit");
    expect(new Headers(init?.headers).has("Authorization")).toBe(false);
    expect(session.updateToken).not.toHaveBeenCalled();
  });

  it("transmet le signal d'annulation", async () => {
    const { fetch, api } = client(reponseJson([]));
    const controleur = new AbortController();

    await listerAnnonces(controleur.signal, api);

    expect(fetch.mock.calls[0][1]?.signal).toBe(controleur.signal);
  });

  it("accepte une liste vide", async () => {
    const { api } = client(reponseJson([]));
    await expect(listerAnnonces(undefined, api)).resolves.toEqual([]);
  });

  it.each([
    ["un objet au lieu d'un tableau", { annonces: [] }],
    ["un prix texte", [{ ...GAME_BOY, prix: "140" }]],
    ["un identifiant manquant", [{ titre: "x", description: "y", prix: 1, statut: "PUBLIEE" }]],
  ])("refuse une réponse inattendue : %s", async (_cas, corps) => {
    const { api } = client(reponseJson(corps));
    await expect(listerAnnonces(undefined, api)).rejects.toThrow("Réponse inattendue du serveur Collector.");
  });
});

describe("lireAnnonce", () => {
  it("lit GET /api/annonces/{id} sans jeton", async () => {
    const { fetch, session, api } = client(reponseJson(GAME_BOY));

    await expect(lireAnnonce(3, undefined, api)).resolves.toEqual(GAME_BOY);

    expect(fetch.mock.calls[0][0]).toBe("http://api.test/api/annonces/3");
    expect(new Headers(fetch.mock.calls[0][1]?.headers).has("Authorization")).toBe(false);
    expect(session.updateToken).not.toHaveBeenCalled();
  });

  it("signale une annonce absente par un 404", async () => {
    const { api } = client(reponseJson({ title: "Annonce introuvable" }, 404));

    const erreur = await lireAnnonce(42, undefined, api).catch((e: unknown) => e);

    expect(estIntrouvable(erreur)).toBe(true);
  });

  it.each([0, -1, 1.5, Number.NaN, 2 ** 60])("rejette l'identifiant %s sans appeler l'API", async (id) => {
    const { fetch, api } = client(reponseJson(GAME_BOY));

    const erreur = await lireAnnonce(id, undefined, api).catch((e: unknown) => e);

    expect(estIntrouvable(erreur)).toBe(true);
    expect(fetch).not.toHaveBeenCalled();
  });

  it("refuse une annonce d'un autre identifiant", async () => {
    const { api } = client(reponseJson(VINYLE));
    await expect(lireAnnonce(3, undefined, api)).rejects.toThrow("Réponse inattendue du serveur Collector.");
  });
});

describe("trierAnnonces", () => {
  const annonces = [GAME_BOY, VINYLE, { ...GAME_BOY, id: 4, prix: 140 }];

  it("trie par identifiant décroissant (plus récents)", () => {
    expect(trierAnnonces(annonces, "recents").map((a) => a.id)).toEqual([5, 4, 3]);
  });

  it("trie par prix, à prix égal par identifiant", () => {
    expect(trierAnnonces(annonces, "prix-croissant").map((a) => a.id)).toEqual([5, 3, 4]);
    expect(trierAnnonces(annonces, "prix-decroissant").map((a) => a.id)).toEqual([3, 4, 5]);
  });

  it("ne modifie pas la liste d'origine", () => {
    trierAnnonces(annonces, "prix-croissant");
    expect(annonces.map((a) => a.id)).toEqual([3, 5, 4]);
  });
});

describe("messageErreur", () => {
  it("explique une panne réseau sans détail technique", () => {
    expect(messageErreur(new ErreurApi("reseau", "Le serveur Collector est injoignable."))).toMatch(/injoignable/);
    expect(messageErreur(new TypeError("Failed to fetch at x.js:12"))).toBe("Une erreur inattendue est survenue.");
  });
});
