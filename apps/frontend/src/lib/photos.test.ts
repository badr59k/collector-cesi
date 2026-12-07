import { describe, expect, it, vi } from "vitest";
import { ErreurApi, type ClientApi, type OptionsRequete } from "./api";
import {
  ACCEPT_PHOTOS,
  ajouterPhoto,
  chargerContenuPhoto,
  erreurPhoto,
  estFichierRefuse,
  formaterTaille,
  listerPhotos,
  PHOTOS_MAX,
  supprimerPhoto,
  TAILLE_PHOTO_MAX,
  trierSelection,
  verifierFichierPhoto,
} from "./photos";

type Requete = (chemin: string, options?: OptionsRequete) => Promise<unknown>;

function client(reponse: unknown | Error) {
  const requete = vi.fn<Requete>();
  if (reponse instanceof Error) requete.mockRejectedValue(reponse);
  else requete.mockResolvedValue(reponse);
  return { requete, client: { requete } as unknown as ClientApi };
}

/** Photo au format de PhotoResponse. */
function reponsePhoto(id: number, ordre: number, annonceId = 7) {
  return {
    id,
    annonceId,
    ordre,
    typeMime: "image/png",
    taille: 2048,
    largeur: 800,
    hauteur: 600,
    contenu: `/api/annonces/${annonceId}/photos/${id}/contenu`,
  };
}

function fichier(nom: string, type: string, taille: number): File {
  return new File([new Uint8Array(taille)], nom, { type });
}

async function erreurDe(promesse: Promise<unknown>): Promise<ErreurApi> {
  const erreur = await promesse.then(
    () => undefined,
    (e: unknown) => e,
  );
  expect(erreur).toBeInstanceOf(ErreurApi);
  return erreur as ErreurApi;
}

describe("Contrôle des fichiers", () => {
  it("accepte JPEG, PNG et WebP jusqu'à 5 Mio", () => {
    expect(verifierFichierPhoto(fichier("a.jpg", "image/jpeg", 10))).toBeNull();
    expect(verifierFichierPhoto(fichier("b.png", "image/png", TAILLE_PHOTO_MAX))).toBeNull();
    expect(verifierFichierPhoto(fichier("c.webp", "image/webp", 1))).toBeNull();
    expect(ACCEPT_PHOTOS).toBe("image/jpeg,image/png,image/webp");
  });

  it.each([
    [fichier("anim.gif", "image/gif", 10), "« anim.gif » n'est pas une image JPEG, PNG ou WebP."],
    [fichier("notes.pdf", "application/pdf", 10), "« notes.pdf » n'est pas une image JPEG, PNG ou WebP."],
    [fichier("vide.png", "image/png", 0), "« vide.png » est vide."],
    [fichier("lourde.jpg", "image/jpeg", TAILLE_PHOTO_MAX + 1), "« lourde.jpg » dépasse 5 Mo (5,0 Mo)."],
  ])("refuse %s", (refuse, message) => {
    expect(verifierFichierPhoto(refuse)).toBe(message);
  });

  it("limite la sélection aux places restantes et explique chaque refus", () => {
    const valides = ["1", "2", "3", "4"].map((n) => fichier(`${n}.png`, "image/png", 10));
    const { acceptes, refus } = trierSelection([...valides, fichier("x.gif", "image/gif", 10)], 2);

    expect(acceptes.map((f) => f.name)).toEqual(["1.png", "2.png"]);
    expect(refus).toEqual([
      "« x.gif » n'est pas une image JPEG, PNG ou WebP.",
      `${PHOTOS_MAX} photos maximum par annonce : 2 fichiers n'ont pas été ajoutés.`,
    ]);
    expect(trierSelection(valides.slice(0, 1), 0).refus).toEqual([`${PHOTOS_MAX} photos maximum par annonce : 1 fichier n'a pas été ajouté.`]);
  });

  it("affiche des tailles lisibles", () => {
    expect(formaterTaille(TAILLE_PHOTO_MAX)).toBe("5 Mo");
    expect(formaterTaille(1536 * 1024)).toBe("1,5 Mo");
    expect(formaterTaille(820 * 1024)).toBe("820 Ko");
    expect(formaterTaille(10)).toBe("1 Ko");
  });
});

describe("listerPhotos", () => {
  it("lit les photos avec le jeton si demandé, triées par position", async () => {
    const { requete, client: api } = client([reponsePhoto(12, 2), reponsePhoto(11, 1)]);
    const signal = new AbortController().signal;

    const photos = await listerPhotos(7, { authentifie: true, signal }, api);

    expect(requete).toHaveBeenCalledWith("/api/annonces/7/photos", { authentifie: true, signal });
    expect(photos.map((p) => p.id)).toEqual([11, 12]);
    // Le chemin « contenu » renvoye par le serveur n'est pas conserve : il n'est jamais suivi.
    expect(photos[0]).toEqual({ id: 11, annonceId: 7, ordre: 1, typeMime: "image/png", taille: 2048, largeur: 800, hauteur: 600 });
  });

  it("lit sans jeton par défaut (annonce publiée)", async () => {
    const { requete, client: api } = client([]);

    await expect(listerPhotos(7, {}, api)).resolves.toEqual([]);
    expect(requete).toHaveBeenCalledWith("/api/annonces/7/photos", { authentifie: false, signal: undefined });
  });

  it.each([
    ["une autre annonce", [reponsePhoto(11, 1, 8)]],
    ["un chemin de contenu étranger", [{ ...reponsePhoto(11, 1), contenu: "https://minio.example/annonces/7/x.png" }]],
    ["une position hors limites", [reponsePhoto(11, 6)]],
    ["un type non accepté", [{ ...reponsePhoto(11, 1), typeMime: "image/svg+xml" }]],
    ["une taille excessive", [{ ...reponsePhoto(11, 1), taille: TAILLE_PHOTO_MAX + 1 }]],
    ["plus de 5 photos", [1, 2, 3, 4, 5, 6].map((n) => reponsePhoto(n, Math.min(n, 5)))],
    ["un objet", { photos: [] }],
  ])("rejette une réponse avec %s", async (_cas, reponse) => {
    const { client: api } = client(reponse);

    expect((await erreurDe(listerPhotos(7, {}, api))).message).toBe("Réponse inattendue du serveur Collector.");
  });

  it.each([0, -1, 1.5, Number.NaN])("refuse l'identifiant %s sans appel réseau", async (id) => {
    const { requete, client: api } = client([]);

    expect((await erreurDe(listerPhotos(id, {}, api))).statut).toBe(404);
    expect(requete).not.toHaveBeenCalled();
  });
});

describe("ajouterPhoto", () => {
  it("envoie un POST multipart authentifié avec la seule partie « fichier »", async () => {
    const { requete, client: api } = client(reponsePhoto(11, 1));
    const image = fichier("Mon salon - adresse.png", "image/png", 10);

    const photo = await ajouterPhoto(7, image, api);

    expect(photo.id).toBe(11);
    const [chemin, options] = requete.mock.calls[0];
    expect(chemin).toBe("/api/annonces/7/photos");
    expect(options).toMatchObject({ methode: "POST", authentifie: true });
    expect(options?.corps).toBeUndefined();
    const formulaire = options?.formulaire as FormData;
    expect([...formulaire.keys()]).toEqual(["fichier"]);
    const envoye = formulaire.get("fichier") as File;
    expect(envoye.type).toBe("image/png");
    expect(envoye.size).toBe(10);
    // Le nom du fichier local n'est pas transmis.
    expect(envoye.name).toBe("photo");
  });

  it("ne confirme pas une réponse inattendue : la photo a peut-être été ajoutée", async () => {
    const { client: api } = client(reponsePhoto(11, 1, 8));

    const erreur = await erreurDe(ajouterPhoto(7, fichier("a.png", "image/png", 10), api));

    expect(erreur.message).toMatch(/a peut-être été ajoutée/);
    expect(erreurPhoto(erreur, "ajout").incertain).toBe(true);
  });

  it("transmet les erreurs du client (403)", async () => {
    const { client: api } = client(new ErreurApi("interdit", "Action non autorisée pour ce compte.", 403));

    expect((await erreurDe(ajouterPhoto(7, fichier("a.png", "image/png", 10), api))).type).toBe("interdit");
  });
});

describe("supprimerPhoto", () => {
  it("envoie un DELETE authentifié et accepte un 204", async () => {
    const { requete, client: api } = client(undefined);

    await expect(supprimerPhoto(7, 11, api)).resolves.toBeUndefined();
    expect(requete).toHaveBeenCalledWith("/api/annonces/7/photos/11", { methode: "DELETE", authentifie: true });
  });

  it("ne confirme pas une réponse avec un corps", async () => {
    const { client: api } = client({ ok: true });

    expect((await erreurDe(supprimerPhoto(7, 11, api))).message).toMatch(/a peut-être été retirée/);
  });

  it("refuse un identifiant de photo invalide sans appel réseau", async () => {
    const { requete, client: api } = client(undefined);

    expect((await erreurDe(supprimerPhoto(7, 0, api))).statut).toBe(404);
    expect(requete).not.toHaveBeenCalled();
  });
});

describe("chargerContenuPhoto", () => {
  it("lit le contenu binaire par l'API, avec le jeton si demandé", async () => {
    const image = new Blob([new Uint8Array([1, 2])], { type: "image/webp" });
    const { requete, client: api } = client(image);
    const signal = new AbortController().signal;

    await expect(chargerContenuPhoto({ id: 11, annonceId: 7 }, { authentifie: true, signal }, api)).resolves.toBe(image);
    expect(requete).toHaveBeenCalledWith("/api/annonces/7/photos/11/contenu", {
      authentifie: true,
      signal,
      reponse: "blob",
      accepte: "image/jpeg, image/png, image/webp",
    });
  });

  it.each([
    ["du HTML", new Blob(["<script>"], { type: "text/html" })],
    ["une image SVG", new Blob(["<svg/>"], { type: "image/svg+xml" })],
    ["un contenu vide", new Blob([], { type: "image/png" })],
    ["du texte", "pas une image"],
  ])("refuse %s", async (_cas, contenu) => {
    const { client: api } = client(contenu);

    expect((await erreurDe(chargerContenuPhoto({ id: 11, annonceId: 7 }, {}, api))).message).toBe("Réponse inattendue du serveur Collector.");
  });
});

describe("Messages d'erreur", () => {
  it.each([
    [new ErreurApi("non-authentifie", "x", 401), /reconnecte-toi/i],
    [new ErreurApi("interdit", "x", 403), /droits de vendeur/],
    [new ErreurApi("http", "x", 404), /introuvable/],
    [new ErreurApi("http", "x", 409), /déjà 5 photos/],
    [new ErreurApi("http", "x", 413), /dépasse 5 Mo/],
    [new ErreurApi("http", "x", 415), /JPEG, PNG et WebP/],
    [new ErreurApi("http", "x", 422), /illisible/],
    [new ErreurApi("http", "x", 503), /momentanément indisponible/],
    [new ErreurApi("http", "x", 500), /\(500\)/],
  ])("explique %o", (erreur, message) => {
    expect(erreurPhoto(erreur, "ajout").message).toMatch(message);
  });

  it("ne promet pas l'échec d'un envoi ou d'un retrait coupé par le réseau", () => {
    const coupure = new ErreurApi("reseau", "Le serveur Collector est injoignable.");

    expect(erreurPhoto(coupure, "ajout")).toEqual({ message: expect.stringMatching(/a peut-être été ajoutée/), reconnexion: false, incertain: true });
    expect(erreurPhoto(coupure, "suppression").incertain).toBe(true);
    expect(erreurPhoto(coupure, "lecture").incertain).toBe(false);
  });

  it("explique un refus de lecture sans parler des droits de vendeur", () => {
    expect(erreurPhoto(new ErreurApi("interdit", "x", 403), "lecture").message).toBe("Accès refusé : ton compte ne peut pas consulter ces photos.");
  });

  it("propose la reconnexion seulement pour une session expirée", () => {
    expect(erreurPhoto(new ErreurApi("non-authentifie", "x", 401), "ajout").reconnexion).toBe(true);
    expect(erreurPhoto(new ErreurApi("interdit", "x", 403), "ajout").reconnexion).toBe(false);
  });

  it("ne révèle aucun détail technique d'une erreur inconnue", () => {
    expect(erreurPhoto(new TypeError("x is undefined at photos.ts:12"), "suppression").message).not.toMatch(/photos\.ts|undefined/);
  });

  it("distingue les refus propres au fichier", () => {
    expect([413, 415, 422].every((statut) => estFichierRefuse(new ErreurApi("http", "x", statut)))).toBe(true);
    expect(estFichierRefuse(new ErreurApi("http", "x", 409))).toBe(false);
    expect(estFichierRefuse(new ErreurApi("reseau", "x"))).toBe(false);
  });
});
