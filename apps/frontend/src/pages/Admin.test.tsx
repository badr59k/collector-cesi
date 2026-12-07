// @vitest-environment jsdom

import { act, cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import "@testing-library/jest-dom/vitest";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import App from "../App";
import { ErreurApi, type OptionsRequete } from "../lib/api";
import type { Annonce } from "../lib/annonces";
import { keycloak } from "../lib/keycloak";
import { Admin } from "./Admin";

// Client HTTP simule : le module d'annonces reel l'utilise, aucune requete reseau.
const requete = vi.hoisted(() => vi.fn<(chemin: string, options?: OptionsRequete) => Promise<unknown>>());
vi.mock("../lib/api", async (importOriginal) => {
  const original = await importOriginal<typeof import("../lib/api")>();
  return { ...original, api: { requete } };
});

const FILE_EN_ATTENTE = "/api/admin/annonces/en-attente";
const GAME_BOY: Annonce = { id: 7, titre: "Game Boy DMG-01", description: "Console de 1989, testée, avec Tetris.", prix: 140, statut: "EN_ATTENTE" };
const VINYLE: Annonce = { id: 9, titre: "Vinyle Homework", description: "Pressage original 1997.", prix: 79.9, statut: "EN_ATTENTE" };

/** Promesse resolue ou rejetee a la demande. */
function differee<T>() {
  let resoudre: (valeur: T) => void = () => undefined;
  let rejeter: (erreur: unknown) => void = () => undefined;
  const promesse = new Promise<T>((ok, ko) => {
    resoudre = ok;
    rejeter = ko;
  });
  return { promesse, resoudre, rejeter };
}

/** Reponses successives de la file, puis reponse des decisions par chemin. */
function servir({ files, decisions = {} }: { files: Array<unknown>; decisions?: Record<string, unknown> }) {
  const restantes = [...files];
  requete.mockImplementation((chemin) => {
    const reponse = chemin === FILE_EN_ATTENTE ? (restantes.length > 1 ? restantes.shift() : restantes[0]) : decisions[chemin];
    if (reponse instanceof Promise) return reponse;
    return reponse instanceof Error ? Promise.reject(reponse) : Promise.resolve(reponse);
  });
}

function appelsDecision() {
  return requete.mock.calls.filter(([chemin]) => chemin !== FILE_EN_ATTENTE);
}

function appelsFile() {
  return requete.mock.calls.filter(([chemin]) => chemin === FILE_EN_ATTENTE);
}

async function afficherFile() {
  render(<Admin />);
  await screen.findByRole("table");
}

async function cliquer(nom: string) {
  await act(async () => {
    fireEvent.click(screen.getByRole("button", { name: nom }));
  });
}

beforeEach(() => {
  requete.mockReset();
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe("File de modération", () => {
  it("affiche les vraies annonces en attente et leur nombre", async () => {
    servir({ files: [[GAME_BOY, VINYLE]] });
    await afficherFile();

    const tableau = screen.getByRole("table");
    expect(within(tableau).getByText("Game Boy DMG-01")).toBeInTheDocument();
    expect(within(tableau).getByText("Annonce n° 7")).toBeInTheDocument();
    expect(within(tableau).getByText("Console de 1989, testée, avec Tetris.")).toBeInTheDocument();
    expect(within(tableau).getByText("140,00 €")).toBeInTheDocument();
    expect(within(tableau).getByText("79,90 €")).toBeInTheDocument();
    expect(within(tableau).getAllByText("EN_ATTENTE")).toHaveLength(2);
    expect(screen.getByTestId("total-en-attente")).toHaveTextContent("2");
  });

  it("lit la file avec le jeton", async () => {
    servir({ files: [[GAME_BOY]] });
    await afficherFile();

    expect(requete).toHaveBeenCalledWith(FILE_EN_ATTENTE, expect.objectContaining({ authentifie: true, signal: expect.any(AbortSignal) }));
  });

  it("n'affiche plus aucune donnée inventée", async () => {
    servir({ files: [[GAME_BOY]] });
    await afficherFile();

    expect(screen.queryByText(/Sneakers d'Antan|RetroDeal|Camille|Alertes fraude|Risque|\[XX\]|Auto-validées|Délai moyen/)).not.toBeInTheDocument();
    expect(screen.queryByLabelText(/filtrer par motif|nouveau rayon/i)).not.toBeInTheDocument();
    expect(screen.queryByRole("columnheader", { name: /vendeur|motif|risque/i })).not.toBeInTheDocument();
  });

  it("affiche le chargement", () => {
    requete.mockReturnValue(new Promise(() => undefined));
    render(<Admin />);

    expect(screen.getByRole("status")).toHaveTextContent("Chargement des annonces en attente…");
    expect(screen.getByTestId("total-en-attente")).toHaveTextContent("—");
    expect(screen.queryByRole("table")).not.toBeInTheDocument();
  });

  it("affiche une file vide", async () => {
    servir({ files: [[]] });
    render(<Admin />);

    expect(await screen.findByText("Aucune annonce en attente : la file est vide.")).toBeInTheDocument();
    expect(screen.getByTestId("total-en-attente")).toHaveTextContent("0");
  });

  it("signale un échec de chargement puis réessaie", async () => {
    servir({ files: [new ErreurApi("reseau", "Le serveur Collector est injoignable."), [GAME_BOY]] });
    render(<Admin />);

    const alerte = await screen.findByRole("alert");
    expect(alerte).toHaveTextContent("File de modération indisponible.");
    expect(alerte).toHaveTextContent(/injoignable/);

    await act(async () => {
      fireEvent.click(within(alerte).getByRole("button", { name: "Réessayer" }));
    });

    expect(screen.getByRole("table")).toHaveTextContent("Game Boy DMG-01");
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it.each([
    [new ErreurApi("non-authentifie", "Connexion requise ou session expirée.", 401), /reconnecte-toi/i],
    [new ErreurApi("interdit", "Action non autorisée pour ce compte.", 403), /droits d'administration/],
  ])("explique un refus de la file (%s)", async (erreur, message) => {
    servir({ files: [erreur] });
    render(<Admin />);

    expect(await screen.findByRole("alert")).toHaveTextContent(message);
  });

  it("refuse une file au format inattendu", async () => {
    servir({ files: [[{ ...GAME_BOY, statut: "PUBLIEE" }]] });
    render(<Admin />);

    expect(await screen.findByRole("alert")).toHaveTextContent("Réponse inattendue du serveur Collector.");
    expect(screen.queryByRole("table")).not.toBeInTheDocument();
  });

  it("montre un aperçu complet sans lien vers la fiche publique", async () => {
    servir({ files: [[GAME_BOY]] });
    await afficherFile();

    const voir = screen.getByRole("button", { name: "Voir l'aperçu de Game Boy DMG-01" });
    expect(voir).toHaveAttribute("aria-expanded", "false");
    fireEvent.click(voir);

    const apercu = screen.getByRole("region", { name: "Aperçu de Game Boy DMG-01" });
    expect(within(apercu).getByRole("heading", { name: "Game Boy DMG-01" })).toBeInTheDocument();
    expect(within(apercu).getByText("Console de 1989, testée, avec Tetris.")).toBeInTheDocument();
    expect(within(apercu).getByText("140,00 €")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Masquer l'aperçu de Game Boy DMG-01" })).toHaveAttribute("aria-expanded", "true");
    expect(document.querySelector('a[href^="#/article"]')).toBeNull();
  });
});

describe("Décisions de modération", () => {
  it.each([
    ["approuver", "Approuver", "PUBLIEE", /approuvée : elle est maintenant visible dans le catalogue/],
    ["refuser", "Refuser", "REFUSEE", /refusée : elle reste invisible du catalogue/],
  ])("%s : POST authentifié, retrait seulement après confirmation", async (decision, bouton, statut, confirmation) => {
    const reponse = differee<Annonce>();
    servir({ files: [[GAME_BOY, VINYLE], [VINYLE]], decisions: { [`/api/admin/annonces/7/${decision}`]: reponse.promesse } });
    await afficherFile();

    await cliquer(`${bouton} Game Boy DMG-01`);

    expect(appelsDecision()).toEqual([[`/api/admin/annonces/7/${decision}`, { methode: "POST", authentifie: true }]]);
    // Aucun retrait optimiste : l'annonce reste affichee tant que l'API n'a pas confirme.
    expect(screen.getByRole("table")).toHaveTextContent("Game Boy DMG-01");
    expect(screen.getByTestId("total-en-attente")).toHaveTextContent("2");
    expect(screen.getByRole("button", { name: "Approuver Game Boy DMG-01" })).toBeDisabled();
    expect(screen.getByRole("button", { name: "Refuser Game Boy DMG-01" })).toBeDisabled();
    expect(screen.getByRole("button", { name: "Approuver Vinyle Homework" })).toBeEnabled();

    await act(async () => {
      reponse.resoudre({ ...GAME_BOY, statut });
      await reponse.promesse;
    });

    expect(screen.getByRole("table")).not.toHaveTextContent("Game Boy DMG-01");
    expect(screen.getByTestId("total-en-attente")).toHaveTextContent("1");
    const statutMessage = screen.getByRole("status");
    expect(statutMessage).toHaveTextContent(confirmation);
    expect(statutMessage).not.toHaveTextContent(/notifié|prévenu/);
    // La file est relue apres la decision.
    expect(appelsFile()).toHaveLength(2);
  });

  it("empêche le double clic et les décisions contradictoires sur une même annonce", async () => {
    const reponse = differee<Annonce>();
    servir({ files: [[GAME_BOY]], decisions: { "/api/admin/annonces/7/approuver": reponse.promesse } });
    await afficherFile();

    const approuver = screen.getByRole("button", { name: "Approuver Game Boy DMG-01" });
    const refuser = screen.getByRole("button", { name: "Refuser Game Boy DMG-01" });
    act(() => {
      fireEvent.click(approuver);
      fireEvent.click(approuver);
      fireEvent.click(refuser);
    });

    expect(appelsDecision()).toHaveLength(1);
    expect(screen.getByText("Décision en cours…")).toBeInTheDocument();

    await act(async () => {
      reponse.resoudre({ ...GAME_BOY, statut: "PUBLIEE" });
      await reponse.promesse;
    });
    expect(appelsDecision()).toHaveLength(1);
  });

  it("ignore une actualisation obsolète revenue après la décision", async () => {
    const lente = differee<Annonce[]>();
    servir({
      files: [[GAME_BOY, VINYLE], lente.promesse, [VINYLE]],
      decisions: { "/api/admin/annonces/7/approuver": { ...GAME_BOY, statut: "PUBLIEE" } },
    });
    await afficherFile();

    // Actualisation manuelle lente, puis decision : sa propre actualisation remplace la premiere.
    act(() => {
      fireEvent.click(screen.getByRole("button", { name: "Actualiser" }));
    });
    await cliquer("Approuver Game Boy DMG-01");
    expect(screen.getByRole("table")).not.toHaveTextContent("Game Boy DMG-01");

    // L'ancienne reponse (qui contient encore l'annonce approuvee) arrive en dernier.
    await act(async () => {
      lente.resoudre([GAME_BOY, VINYLE]);
      await lente.promesse;
    });

    expect(screen.getByRole("table")).not.toHaveTextContent("Game Boy DMG-01");
    expect(screen.getByRole("table")).toHaveTextContent("Vinyle Homework");
    expect(screen.getByTestId("total-en-attente")).toHaveTextContent("1");
  });

  it("ne réaffiche pas une annonce approuvée même si la file relue la contient encore", async () => {
    servir({
      files: [[GAME_BOY, VINYLE], [GAME_BOY, VINYLE]],
      decisions: { "/api/admin/annonces/7/approuver": { ...GAME_BOY, statut: "PUBLIEE" } },
    });
    await afficherFile();

    await cliquer("Approuver Game Boy DMG-01");

    expect(appelsFile()).toHaveLength(2);
    expect(screen.getByRole("table")).not.toHaveTextContent("Game Boy DMG-01");
  });

  it.each([
    ["401", new ErreurApi("non-authentifie", "Connexion requise ou session expirée.", 401), /reconnecte-toi/i, "Se reconnecter"],
    ["403", new ErreurApi("interdit", "Action non autorisée pour ce compte.", 403), /cette annonce t'appartient/, null],
    ["404", new ErreurApi("http", "Erreur du serveur Collector (404).", 404), /n'existe plus/, "Actualiser la file"],
    ["409", new ErreurApi("http", "Erreur du serveur Collector (409).", 409), /déjà été traitée/, "Actualiser la file"],
    ["réseau", new ErreurApi("reseau", "Le serveur Collector est injoignable."), /peut-être été enregistrée/, "Actualiser la file"],
    ["500", new ErreurApi("http", "Erreur du serveur Collector (500).", 500), /\(500\)/, "Actualiser la file"],
    ["inconnue", new TypeError("x is undefined at Admin.tsx:42"), /erreur inattendue/i, "Actualiser la file"],
  ])("erreur %s : message clair, annonce conservée", async (_cas, erreur, message, action) => {
    servir({ files: [[GAME_BOY]], decisions: { "/api/admin/annonces/7/approuver": erreur } });
    await afficherFile();

    await cliquer("Approuver Game Boy DMG-01");

    const alerte = screen.getByRole("alert");
    expect(alerte).toHaveTextContent(message);
    expect(alerte).not.toHaveTextContent(/Bearer|jeton|Admin\.tsx|undefined/);
    if (action) {
      expect(within(alerte).getByRole("button", { name: action })).toBeInTheDocument();
    }
    expect(screen.getByRole("table")).toHaveTextContent("Game Boy DMG-01");
    expect(screen.getByRole("button", { name: "Approuver Game Boy DMG-01" })).toBeEnabled();
    expect(screen.queryByRole("status")).not.toBeInTheDocument();
  });

  it("409 : propose d'actualiser la file, qui retire l'annonce déjà traitée", async () => {
    servir({
      files: [[GAME_BOY, VINYLE], [VINYLE]],
      decisions: { "/api/admin/annonces/7/refuser": new ErreurApi("http", "Erreur du serveur Collector (409).", 409) },
    });
    await afficherFile();

    await cliquer("Refuser Game Boy DMG-01");
    await act(async () => {
      fireEvent.click(within(screen.getByRole("alert")).getByRole("button", { name: "Actualiser la file" }));
    });

    expect(appelsFile()).toHaveLength(2);
    expect(screen.getByRole("table")).not.toHaveTextContent("Game Boy DMG-01");
    expect(screen.getByTestId("total-en-attente")).toHaveTextContent("1");
  });

  it("ne confirme pas une réponse JSON inattendue", async () => {
    servir({ files: [[GAME_BOY]], decisions: { "/api/admin/annonces/7/approuver": { ...GAME_BOY, statut: "EN_ATTENTE" } } });
    await afficherFile();

    await cliquer("Approuver Game Boy DMG-01");

    expect(screen.getByRole("alert")).toHaveTextContent(/la décision a peut-être été enregistrée/);
    expect(screen.queryByRole("status")).not.toBeInTheDocument();
    expect(screen.getByRole("table")).toHaveTextContent("Game Boy DMG-01");
  });

  it("permet une nouvelle tentative après une erreur", async () => {
    let appels = 0;
    servir({ files: [[GAME_BOY], []] });
    const fileEtDecision = requete.getMockImplementation();
    requete.mockImplementation((chemin, options) => {
      if (chemin === "/api/admin/annonces/7/refuser") {
        appels += 1;
        return appels === 1
          ? Promise.reject(new ErreurApi("http", "Erreur du serveur Collector (500).", 500))
          : Promise.resolve({ ...GAME_BOY, statut: "REFUSEE" });
      }
      return fileEtDecision ? fileEtDecision(chemin, options) : Promise.resolve([]);
    });
    await afficherFile();

    await cliquer("Refuser Game Boy DMG-01");
    expect(screen.getByRole("alert")).toBeInTheDocument();
    await cliquer("Refuser Game Boy DMG-01");

    expect(appels).toBe(2);
    expect(screen.getByRole("status")).toHaveTextContent(/refusée/);
  });
});

describe("Photos des annonces en attente", () => {
  const creerUrl = vi.fn<(objet: Blob) => string>();
  const revoquerUrl = vi.fn<(url: string) => void>();
  const PNG = () => new Blob([new Uint8Array([0x89, 0x50, 0x4e, 0x47])], { type: "image/png" });

  function photo(id: number, ordre: number, annonceId = 7) {
    return { id, annonceId, ordre, typeMime: "image/png", taille: 4, largeur: 64, hauteur: 48, contenu: `/api/annonces/${annonceId}/photos/${id}/contenu` };
  }

  const PHOTOS_GAME_BOY = {
    "/api/annonces/7/photos": [photo(71, 1), photo(72, 2)],
    "/api/annonces/7/photos/71/contenu": PNG(),
    "/api/annonces/7/photos/72/contenu": PNG(),
  };

  function appelsPhotos() {
    return requete.mock.calls.filter(([chemin]) => chemin.includes("/photos"));
  }

  beforeEach(() => {
    let numero = 0;
    creerUrl.mockReset().mockImplementation(() => `blob:moderation-${++numero}`);
    revoquerUrl.mockReset();
    Object.defineProperty(URL, "createObjectURL", { configurable: true, writable: true, value: creerUrl });
    Object.defineProperty(URL, "revokeObjectURL", { configurable: true, writable: true, value: revoquerUrl });
  });

  it("montre les photos privées dans l'aperçu, lues avec le jeton, avant toute décision", async () => {
    servir({ files: [[GAME_BOY, VINYLE]], decisions: PHOTOS_GAME_BOY });
    await afficherFile();
    // Aucune photo lue tant que l'administrateur n'ouvre pas un aperçu.
    expect(appelsPhotos()).toHaveLength(0);

    await cliquer("Voir l'aperçu de Game Boy DMG-01");

    const apercu = screen.getByRole("region", { name: "Aperçu de Game Boy DMG-01" });
    const image = await within(apercu).findByRole("img", { name: "Photo 1 sur 2 : Game Boy DMG-01" });
    expect(image.getAttribute("src")).toMatch(/^blob:moderation-/);
    expect(within(apercu).getByRole("region", { name: "Photos de « Game Boy DMG-01 »" })).toBeInTheDocument();
    expect(appelsPhotos().length).toBeGreaterThan(0);
    expect(appelsPhotos().every(([, options]) => options?.authentifie === true)).toBe(true);
    expect(requete).toHaveBeenCalledWith("/api/annonces/7/photos/71/contenu", expect.objectContaining({ authentifie: true, reponse: "blob" }));
    // Aucune adresse d'API ni de stockage dans une balise img.
    expect(document.querySelector('img[src*="/api/"], img[src^="http"]')).toBeNull();
    expect(appelsDecision().filter(([chemin]) => chemin.startsWith("/api/admin"))).toHaveLength(0);

    await act(async () => {
      fireEvent.click(within(apercu).getByRole("button", { name: "Photo suivante" }));
    });
    expect(within(apercu).getByRole("img", { name: "Photo 2 sur 2 : Game Boy DMG-01" })).toBeInTheDocument();
  });

  it("approuve après examen ; l'aperçu disparaît et ses URL sont libérées", async () => {
    servir({
      files: [[GAME_BOY], []],
      decisions: { ...PHOTOS_GAME_BOY, "/api/admin/annonces/7/approuver": { ...GAME_BOY, statut: "PUBLIEE" } },
    });
    await afficherFile();
    await cliquer("Voir l'aperçu de Game Boy DMG-01");
    await screen.findByRole("img", { name: "Photo 1 sur 2 : Game Boy DMG-01" });

    await cliquer("Approuver Game Boy DMG-01");

    expect(screen.getByRole("status")).toHaveTextContent("« Game Boy DMG-01 » est approuvée");
    expect(screen.queryByRole("region", { name: "Aperçu de Game Boy DMG-01" })).not.toBeInTheDocument();
    expect(revoquerUrl.mock.calls.map(([url]) => url).sort()).toEqual(["blob:moderation-1", "blob:moderation-2"]);
  });

  it("libère les URL quand l'aperçu est masqué", async () => {
    servir({ files: [[GAME_BOY]], decisions: PHOTOS_GAME_BOY });
    await afficherFile();
    await cliquer("Voir l'aperçu de Game Boy DMG-01");
    await screen.findByRole("img", { name: "Photo 1 sur 2 : Game Boy DMG-01" });

    await cliquer("Masquer l'aperçu de Game Boy DMG-01");

    expect(revoquerUrl).toHaveBeenCalledTimes(2);
    expect(screen.queryByRole("img")).not.toBeInTheDocument();
  });

  it("permet de décider même si les photos sont indisponibles", async () => {
    servir({
      files: [[GAME_BOY], []],
      decisions: {
        "/api/annonces/7/photos": new ErreurApi("interdit", "Action non autorisée pour ce compte.", 403),
        "/api/admin/annonces/7/refuser": { ...GAME_BOY, statut: "REFUSEE" },
      },
    });
    await afficherFile();
    await cliquer("Voir l'aperçu de Game Boy DMG-01");

    expect(await screen.findByText("Accès refusé : ton compte ne peut pas consulter ces photos.")).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
    await cliquer("Refuser Game Boy DMG-01");
    expect(screen.getByRole("status")).toHaveTextContent("« Game Boy DMG-01 » est refusée");
  });

  it("présente une annonce en attente sans photo", async () => {
    servir({ files: [[GAME_BOY]], decisions: { "/api/annonces/7/photos": [] } });
    await afficherFile();
    await cliquer("Voir l'aperçu de Game Boy DMG-01");

    expect(await screen.findByText("Aucune photo pour cette annonce.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Approuver Game Boy DMG-01" })).toBeEnabled();
  });
});

describe("Accès au back-office", () => {
  const authentifieInitial = keycloak.authenticated;

  afterEach(() => {
    window.location.hash = "";
    keycloak.authenticated = authentifieInitial;
  });

  function ouvrirAdmin(roles: string[]) {
    keycloak.authenticated = true;
    vi.spyOn(keycloak, "hasRealmRole").mockImplementation((role) => roles.includes(role));
    window.location.hash = "#/admin";
    render(<App />);
  }

  it.each([[["SELLER"]], [["BUYER"]]])("refuse un compte sans rôle ADMIN (%s) sans appeler l'API", (roles) => {
    ouvrirAdmin(roles);

    expect(screen.getByRole("heading", { name: "Accès interdit" })).toBeInTheDocument();
    expect(appelsFile()).toHaveLength(0);
  });

  it("ouvre la file au rôle ADMIN", async () => {
    servir({ files: [[GAME_BOY]] });
    ouvrirAdmin(["ADMIN"]);

    expect(await screen.findByRole("table")).toHaveTextContent("Game Boy DMG-01");
  });

  it("demande une connexion à un visiteur", () => {
    window.location.hash = "#/admin";
    render(<App />);

    expect(screen.getByRole("heading", { name: /connexion nécessaire/i })).toBeInTheDocument();
    expect(requete).not.toHaveBeenCalled();
  });
});
