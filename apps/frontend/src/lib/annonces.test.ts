import { describe, expect, it, vi } from "vitest";
import { creerClientApi, ErreurApi, type SessionKeycloak } from "./api";
import {
  approuverAnnonce,
  creerAnnonce,
  estIntrouvable,
  lireAnnonce,
  lirePrix,
  listerAnnonces,
  listerAnnoncesEnAttente,
  listerMesAnnonces,
  messageErreur,
  modifierAnnonce,
  refuserAnnonce,
  supprimerAnnonce,
  trierAnnonces,
  validerSaisie,
  type Annonce,
} from "./annonces";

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

describe("lirePrix", () => {
  it.each([
    ["120", 120],
    ["79,90", 79.9],
    ["79.9", 79.9],
    ["0,01", 0.01],
    ["1 250,50", 1250.5],
    ["1\u00a0250,50", 1250.5],
    [" 19,99 ", 19.99],
    ["0019,5", 19.5],
    ["99999999,99", 99999999.99],
  ])("lit « %s »", (saisie, attendu) => {
    expect(lirePrix(saisie)).toEqual({ prix: attendu });
  });

  it("construit le montant sans erreur d'arrondi", () => {
    // 0,1 + 0,2 vaut 0,30000000000000004 en calcul flottant : ici le texte est lu tel quel.
    const resultat = lirePrix("0,30");
    expect(resultat).toEqual({ prix: 0.3 });
    expect(JSON.stringify(resultat)).toBe('{"prix":0.3}');
    expect(JSON.stringify(lirePrix("1234567,89"))).toBe('{"prix":1234567.89}');
  });

  it.each([
    ["", "Le prix est obligatoire."],
    ["   ", "Le prix est obligatoire."],
    ["0", "Le prix doit être supérieur à 0 €."],
    ["0,00", "Le prix doit être supérieur à 0 €."],
    ["-5", "Saisis un montant positif en euros, par exemple 120 ou 79,90."],
    ["abc", "Saisis un montant positif en euros, par exemple 120 ou 79,90."],
    ["12,", "Saisis un montant positif en euros, par exemple 120 ou 79,90."],
    ["1.234,56", "Saisis un montant positif en euros, par exemple 120 ou 79,90."],
    ["1e3", "Saisis un montant positif en euros, par exemple 120 ou 79,90."],
    ["12,345", "Le prix ne peut pas avoir plus de 2 décimales."],
    ["100000000", "Le prix ne peut pas dépasser 99 999 999,99 €."],
  ])("refuse « %s »", (saisie, erreur) => {
    expect(lirePrix(saisie)).toEqual({ erreur });
  });
});

describe("validerSaisie", () => {
  it("renvoie l'annonce à envoyer, textes sans espaces en bordure", () => {
    expect(validerSaisie({ titre: "  Game Boy  ", description: " Console de 1989 ", prix: "140,50" })).toEqual({
      annonce: { titre: "Game Boy", description: "Console de 1989", prix: 140.5 },
      erreurs: {},
    });
  });

  it("signale chaque champ vide", () => {
    expect(validerSaisie({ titre: " ", description: "", prix: "" })).toEqual({
      annonce: null,
      erreurs: {
        titre: "Le titre est obligatoire.",
        description: "La description est obligatoire.",
        prix: "Le prix est obligatoire.",
      },
    });
  });

  it("applique les longueurs maximales du serveur", () => {
    const limite = validerSaisie({ titre: "T".repeat(120), description: "D".repeat(255), prix: "1" });
    expect(limite.annonce).not.toBeNull();

    const trop = validerSaisie({ titre: "T".repeat(121), description: "D".repeat(256), prix: "1" });
    expect(trop.annonce).toBeNull();
    expect(trop.erreurs.titre).toBe("Le titre ne doit pas dépasser 120 caractères (actuellement 121).");
    expect(trop.erreurs.description).toBe("La description ne doit pas dépasser 255 caractères (actuellement 256).");
  });
});

describe("creerAnnonce", () => {
  const NOUVELLE = { titre: "Game Boy DMG-01", description: "Console de 1989", prix: 140.5 };
  const CREEE: Annonce = { id: 42, ...NOUVELLE, statut: "EN_ATTENTE" };

  it("envoie POST /api/annonces authentifié avec uniquement titre, description et prix", async () => {
    const { fetch, session, api } = client(reponseJson(CREEE, 201));
    // Proprietes en trop (vendeur, statut) : elles ne doivent jamais partir vers l'API.
    const avecIntrus = { ...NOUVELLE, vendeurId: "pirate", statut: "PUBLIEE", id: 1 };

    await expect(creerAnnonce(avecIntrus, api)).resolves.toEqual(CREEE);

    const [url, init] = fetch.mock.calls[0];
    expect(url).toBe("http://api.test/api/annonces");
    expect(init?.method).toBe("POST");
    expect(init?.credentials).toBe("omit");
    const enTetes = new Headers(init?.headers);
    expect(enTetes.get("Authorization")).toBe("Bearer jeton-secret");
    expect(enTetes.get("Content-Type")).toBe("application/json");
    expect(session.updateToken).toHaveBeenCalled();
    const corps = JSON.parse(String(init?.body)) as Record<string, unknown>;
    expect(corps).toEqual({ titre: "Game Boy DMG-01", description: "Console de 1989", prix: 140.5 });
    expect(Object.keys(corps).sort()).toEqual(["description", "prix", "titre"]);
  });

  it("n'envoie rien sans session", async () => {
    const fetch = vi.fn<typeof globalThis.fetch>();
    const api = creerClientApi({ urlBase: "http://api.test", session: { updateToken: vi.fn() }, fetch });

    const erreur = await creerAnnonce(NOUVELLE, api).catch((e: unknown) => e);

    expect(erreur).toBeInstanceOf(ErreurApi);
    expect((erreur as ErreurApi).type).toBe("non-authentifie");
    expect(fetch).not.toHaveBeenCalled();
  });

  it("transmet un refus de validation (400)", async () => {
    const { api } = client(reponseJson({ title: "Requete invalide" }, 400));

    const erreur = await creerAnnonce(NOUVELLE, api).catch((e: unknown) => e);

    expect((erreur as ErreurApi).statut).toBe(400);
  });

  it("prévient d'un doublon possible si la réponse est illisible", async () => {
    const { api } = client(reponseJson({ ok: true }, 201));
    await expect(creerAnnonce(NOUVELLE, api)).rejects.toThrow(/a peut-être été créée/);
  });

  it.each(["PUBLIEE", "REFUSEE", "en_attente", ""])("traite le statut inattendu « %s » comme une anomalie", async (statut) => {
    const { api } = client(reponseJson({ ...CREEE, statut }, 201));
    await expect(creerAnnonce(NOUVELLE, api)).rejects.toThrow(/a peut-être été créée/);
  });
});

describe("Modération", () => {
  const EN_ATTENTE: Annonce = { ...GAME_BOY, statut: "EN_ATTENTE" };

  it("lit la file EN_ATTENTE avec le jeton", async () => {
    const { fetch, session, api } = client(reponseJson([EN_ATTENTE]));

    await expect(listerAnnoncesEnAttente(undefined, api)).resolves.toEqual([EN_ATTENTE]);

    const [url, init] = fetch.mock.calls[0];
    expect(url).toBe("http://api.test/api/admin/annonces/en-attente");
    expect(init?.method).toBe("GET");
    expect(new Headers(init?.headers).get("Authorization")).toBe("Bearer jeton-secret");
    expect(session.updateToken).toHaveBeenCalled();
  });

  it.each([
    ["un objet", { annonces: [] }],
    ["une annonce publiée", [GAME_BOY]],
    ["une annonce incomplète", [{ id: 3, titre: "x", statut: "EN_ATTENTE" }]],
  ])("refuse une file inattendue : %s", async (_cas, corps) => {
    const { api } = client(reponseJson(corps));
    await expect(listerAnnoncesEnAttente(undefined, api)).rejects.toThrow("Réponse inattendue du serveur Collector.");
  });

  it("n'appelle pas la file sans session", async () => {
    const fetch = vi.fn<typeof globalThis.fetch>();
    const api = creerClientApi({ urlBase: "http://api.test", session: { updateToken: vi.fn() }, fetch });

    const erreur = await listerAnnoncesEnAttente(undefined, api).catch((e: unknown) => e);

    expect((erreur as ErreurApi).type).toBe("non-authentifie");
    expect(fetch).not.toHaveBeenCalled();
  });

  it.each([
    ["approuver", approuverAnnonce, "PUBLIEE"],
    ["refuser", refuserAnnonce, "REFUSEE"],
  ] as const)("%s : POST authentifié sans corps", async (decision, fonction, statut) => {
    const { fetch, api } = client(reponseJson({ ...GAME_BOY, statut }));

    await expect(fonction(3, api)).resolves.toEqual({ ...GAME_BOY, statut });

    const [url, init] = fetch.mock.calls[0];
    expect(url).toBe(`http://api.test/api/admin/annonces/3/${decision}`);
    expect(init?.method).toBe("POST");
    expect(init?.body).toBeUndefined();
    expect(new Headers(init?.headers).get("Authorization")).toBe("Bearer jeton-secret");
  });

  it.each([
    ["approbation avec un statut REFUSEE", approuverAnnonce, { ...GAME_BOY, statut: "REFUSEE" }],
    ["refus avec un statut PUBLIEE", refuserAnnonce, { ...GAME_BOY, statut: "PUBLIEE" }],
    ["une autre annonce", approuverAnnonce, { ...GAME_BOY, id: 4, statut: "PUBLIEE" }],
    ["un corps illisible", approuverAnnonce, { ok: true }],
  ] as const)("signale une réponse inattendue : %s", async (_cas, fonction, corps) => {
    const { api } = client(reponseJson(corps));
    await expect(fonction(3, api)).rejects.toThrow(/la décision a peut-être été enregistrée/);
  });

  it.each([
    [409, "http"],
    [404, "http"],
    [403, "interdit"],
    [401, "non-authentifie"],
  ])("transmet le statut %s", async (statut, type) => {
    const { api } = client(reponseJson({ title: "Erreur" }, statut));

    const erreur = (await approuverAnnonce(3, api).catch((e: unknown) => e)) as ErreurApi;

    expect(erreur.type).toBe(type);
    expect(erreur.statut).toBe(statut);
  });

  it("refuse un identifiant invalide sans appeler l'API", async () => {
    const { fetch, api } = client(reponseJson(GAME_BOY));

    const erreur = await refuserAnnonce(0, api).catch((e: unknown) => e);

    expect(estIntrouvable(erreur)).toBe(true);
    expect(fetch).not.toHaveBeenCalled();
  });
});

describe("Espace vendeur", () => {
  const SAISIE = { titre: "Game Boy DMG-01 boîte", description: "Console complète", prix: 175.5 };

  it("lit mes annonces avec le jeton, tous statuts", async () => {
    const annonces = [
      { ...GAME_BOY, id: 9, statut: "REFUSEE" },
      { ...GAME_BOY, id: 8, statut: "PUBLIEE" },
      { ...GAME_BOY, id: 7, statut: "EN_ATTENTE" },
    ];
    const { fetch, api } = client(reponseJson(annonces));

    await expect(listerMesAnnonces(undefined, api)).resolves.toEqual(annonces);

    const [url, init] = fetch.mock.calls[0];
    expect(url).toBe("http://api.test/api/annonces/mes-annonces");
    expect(init?.method).toBe("GET");
    expect(new Headers(init?.headers).get("Authorization")).toBe("Bearer jeton-secret");
  });

  it.each([
    ["un objet", { annonces: [] }],
    ["un statut inconnu", [{ ...GAME_BOY, statut: "ARCHIVEE" }]],
    ["une annonce incomplète", [{ id: 3, titre: "x", statut: "PUBLIEE" }]],
  ])("refuse une liste inattendue : %s", async (_cas, corps) => {
    const { api } = client(reponseJson(corps));
    await expect(listerMesAnnonces(undefined, api)).rejects.toThrow("Réponse inattendue du serveur Collector.");
  });

  it("n'interroge pas l'API sans session", async () => {
    const fetch = vi.fn<typeof globalThis.fetch>();
    const api = creerClientApi({ urlBase: "http://api.test", session: { updateToken: vi.fn() }, fetch });

    const erreur = await listerMesAnnonces(undefined, api).catch((e: unknown) => e);

    expect((erreur as ErreurApi).type).toBe("non-authentifie");
    expect(fetch).not.toHaveBeenCalled();
  });

  it("modifie par PUT authentifié avec uniquement titre, description et prix", async () => {
    const reponse = { id: 3, ...SAISIE, statut: "EN_ATTENTE" };
    const { fetch, api } = client(reponseJson(reponse));
    const avecIntrus = { ...SAISIE, statut: "PUBLIEE", vendeurId: "pirate", id: 99 };

    await expect(modifierAnnonce(3, avecIntrus, api)).resolves.toEqual(reponse);

    const [url, init] = fetch.mock.calls[0];
    expect(url).toBe("http://api.test/api/annonces/3");
    expect(init?.method).toBe("PUT");
    expect(new Headers(init?.headers).get("Authorization")).toBe("Bearer jeton-secret");
    const corps = JSON.parse(String(init?.body)) as Record<string, unknown>;
    expect(corps).toEqual(SAISIE);
    expect(Object.keys(corps).sort()).toEqual(["description", "prix", "titre"]);
  });

  it.each([
    ["un statut PUBLIEE", { id: 3, ...SAISIE, statut: "PUBLIEE" }],
    ["une autre annonce", { id: 4, ...SAISIE, statut: "EN_ATTENTE" }],
    ["un corps illisible", { ok: true }],
  ])("signale une modification à la réponse inattendue : %s", async (_cas, corps) => {
    const { api } = client(reponseJson(corps));
    await expect(modifierAnnonce(3, SAISIE, api)).rejects.toThrow(/la modification a peut-être été enregistrée/);
  });

  it.each([400, 404, 500])("transmet le statut %s d'une modification", async (statut) => {
    const { api } = client(reponseJson({ title: "Erreur" }, statut));

    const erreur = (await modifierAnnonce(3, SAISIE, api).catch((e: unknown) => e)) as ErreurApi;

    expect(erreur.statut).toBe(statut);
  });

  it("supprime par DELETE authentifié, confirmé par un 204", async () => {
    const { fetch, api } = client(new Response(null, { status: 204 }));

    await expect(supprimerAnnonce(3, api)).resolves.toBeUndefined();

    const [url, init] = fetch.mock.calls[0];
    expect(url).toBe("http://api.test/api/annonces/3");
    expect(init?.method).toBe("DELETE");
    expect(init?.body).toBeUndefined();
    expect(new Headers(init?.headers).get("Authorization")).toBe("Bearer jeton-secret");
  });

  it("ne confirme pas une suppression sans 204", async () => {
    const { api } = client(reponseJson({ supprime: true }));
    await expect(supprimerAnnonce(3, api)).rejects.toThrow(/la suppression a peut-être été appliquée/);
  });

  it("transmet un 404 de suppression", async () => {
    const { api } = client(reponseJson({ title: "Annonce introuvable" }, 404));

    const erreur = await supprimerAnnonce(3, api).catch((e: unknown) => e);

    expect(estIntrouvable(erreur)).toBe(true);
  });

  it("refuse un identifiant invalide sans appeler l'API", async () => {
    const { fetch, api } = client(reponseJson(GAME_BOY));

    expect(estIntrouvable(await modifierAnnonce(0, SAISIE, api).catch((e: unknown) => e))).toBe(true);
    expect(estIntrouvable(await supprimerAnnonce(-1, api).catch((e: unknown) => e))).toBe(true);
    expect(fetch).not.toHaveBeenCalled();
  });
});
