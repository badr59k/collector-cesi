// @vitest-environment jsdom

import { act, cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import "@testing-library/jest-dom/vitest";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import App from "../App";
import { ErreurApi, type OptionsRequete } from "../lib/api";
import type { Annonce } from "../lib/annonces";
import { keycloak } from "../lib/keycloak";
import { Espace } from "./Espace";

// Client HTTP simule : le module d'annonces reel l'utilise, aucune requete reseau.
const requete = vi.hoisted(() => vi.fn<(chemin: string, options?: OptionsRequete) => Promise<unknown>>());
vi.mock("../lib/api", async (importOriginal) => {
  const original = await importOriginal<typeof import("../lib/api")>();
  return { ...original, api: { requete } };
});

const MES_ANNONCES = "GET /api/annonces/mes-annonces";
const REFUSEE: Annonce = { id: 9, titre: "Affiche Blade Runner", description: "Affiche cinéma 120 × 160.", prix: 290, statut: "REFUSEE" };
const PUBLIEE: Annonce = { id: 8, titre: "Vinyle Homework", description: "Pressage original 1997.", prix: 79.9, statut: "PUBLIEE" };
const EN_ATTENTE: Annonce = { id: 7, titre: "Game Boy DMG-01", description: "Console de 1989, testée.", prix: 140, statut: "EN_ATTENTE" };
const TOUTES = [REFUSEE, PUBLIEE, EN_ATTENTE];

/** Promesse resolue a la demande, pour controler l'ordre des reponses. */
function differee<T>() {
  let resoudre: (valeur: T) => void = () => undefined;
  const promesse = new Promise<T>((ok) => {
    resoudre = ok;
  });
  return { promesse, resoudre };
}

/**
 * Reponses par "METHODE chemin". Pour la liste, les reponses sont servies dans l'ordre
 * (la derniere est reutilisee). Une Error est rejetee, une Promise renvoyee telle quelle.
 */
function servir(reponses: Record<string, unknown[]>) {
  const files = Object.fromEntries(Object.entries(reponses).map(([cle, valeurs]) => [cle, [...valeurs]]));
  requete.mockImplementation((chemin, options) => {
    const file = files[`${options?.methode ?? "GET"} ${chemin}`];
    // Photos non precisees par le test : aucune.
    if (!file && (options?.methode ?? "GET") === "GET" && /^\/api\/annonces\/\d+\/photos$/.test(chemin)) return Promise.resolve([]);
    if (!file) return Promise.reject(new Error(`Requête inattendue : ${chemin}`));
    const reponse = file.length > 1 ? file.shift() : file[0];
    if (reponse instanceof Promise) return reponse;
    return reponse instanceof Error ? Promise.reject(reponse) : Promise.resolve(reponse);
  });
}

function appels(cle: string) {
  return requete.mock.calls.filter(([chemin, options]) => `${options?.methode ?? "GET"} ${chemin}` === cle);
}

function definirRoles(roles: string[]) {
  vi.spyOn(keycloak, "hasRealmRole").mockImplementation((role) => roles.includes(role));
}

async function afficherEspace() {
  render(<Espace />);
  await screen.findByRole("list");
}

async function cliquer(element: HTMLElement) {
  await act(async () => {
    fireEvent.click(element);
  });
}

function ligne(titre: string) {
  return screen.getByText(titre, { selector: "strong" }).closest("li") as HTMLElement;
}

function saisir(libelle: string, valeur: string) {
  const champ = screen.getByLabelText(libelle);
  fireEvent.change(champ, { target: { value: valeur } });
  fireEvent.blur(champ);
}

beforeEach(() => {
  requete.mockReset();
  definirRoles(["SELLER"]);
  // Le diagnostic developpeur (mode DEV de Vitest) a ses propres messages : hors sujet ici.
  vi.stubEnv("DEV", false);
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
  vi.unstubAllEnvs();
});

describe("Mes annonces", () => {
  it("lit mes annonces avec le jeton", async () => {
    servir({ [MES_ANNONCES]: [TOUTES] });
    await afficherEspace();

    expect(requete).toHaveBeenCalledWith("/api/annonces/mes-annonces", expect.objectContaining({ authentifie: true, signal: expect.any(AbortSignal) }));
  });

  it("affiche toutes mes annonces, tous statuts, et les vrais chiffres", async () => {
    servir({ [MES_ANNONCES]: [TOUTES] });
    await afficherEspace();

    const blade = ligne("Affiche Blade Runner");
    expect(blade).toHaveTextContent("Refusée");
    expect(blade).toHaveTextContent("Annonce n° 9");
    expect(blade).toHaveTextContent("Affiche cinéma 120 × 160.");
    expect(blade).toHaveTextContent("290,00 €");
    expect(ligne("Vinyle Homework")).toHaveTextContent("Publiée");
    expect(ligne("Vinyle Homework")).toHaveTextContent("79,90 €");
    expect(ligne("Game Boy DMG-01")).toHaveTextContent("En attente de validation");

    expect(screen.getByTestId("total")).toHaveTextContent("3");
    expect(screen.getByTestId("en-attente")).toHaveTextContent("1");
    expect(screen.getByTestId("publiees")).toHaveTextContent("1");
    expect(screen.getByTestId("refusees")).toHaveTextContent("1");
    expect(screen.getByRole("link", { name: "+ Mettre en vente" })).toHaveAttribute("href", "#/vendre");
  });

  it("n'affiche aucune donnée inventée", async () => {
    servir({ [MES_ANNONCES]: [TOUTES] });
    await afficherEspace();

    expect(
      screen.queryByText(/Salut Badr|Boba Fett|Gains dispo|Léa P\.|Colissimo|Note le vendeur|Baisse de prix|Fonds versés|Achats en cours|Ventes en cours/),
    ).not.toBeInTheDocument();
    expect(screen.queryByRole("tab")).not.toBeInTheDocument();
    expect(screen.queryByRole("radiogroup")).not.toBeInTheDocument();
    // Aucun lien vers la fiche publique, qui repondrait 404 pour une annonce non publiee.
    expect(document.querySelector('a[href^="#/article"]')).toBeNull();
  });

  it("utilise un accueil neutre sans identité dans le jeton", async () => {
    servir({ [MES_ANNONCES]: [[]] });
    render(<Espace />);

    expect(await screen.findByText("Bienvenue")).toBeInTheDocument();
  });

  it("affiche le chargement", () => {
    requete.mockReturnValue(new Promise(() => undefined));
    render(<Espace />);

    expect(screen.getByRole("status")).toHaveTextContent("Chargement de tes annonces…");
    expect(screen.getByTestId("total")).toHaveTextContent("—");
  });

  it("affiche une liste vide", async () => {
    servir({ [MES_ANNONCES]: [[]] });
    render(<Espace />);

    expect(await screen.findByText("Aucune annonce pour le moment")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Mettre en vente" })).toHaveAttribute("href", "#/vendre");
    expect(screen.getByTestId("total")).toHaveTextContent("0");
  });

  it("signale une erreur puis réessaie", async () => {
    servir({ [MES_ANNONCES]: [new ErreurApi("reseau", "Le serveur Collector est injoignable."), TOUTES] });
    render(<Espace />);

    const alerte = await screen.findByRole("alert");
    expect(alerte).toHaveTextContent("Tes annonces sont indisponibles.");
    await cliquer(within(alerte).getByRole("button", { name: "Réessayer" }));

    expect(screen.getByRole("list")).toHaveTextContent("Game Boy DMG-01");
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it.each([
    [new ErreurApi("non-authentifie", "Connexion requise ou session expirée.", 401), /reconnecte-toi/i],
    [new ErreurApi("interdit", "Action non autorisée pour ce compte.", 403), /droits de vendeur/],
    [new ErreurApi("http", "Réponse inattendue du serveur Collector.")],
  ])("explique un refus de la liste", async (erreur, message = /réponse inattendue/i) => {
    servir({ [MES_ANNONCES]: [erreur] });
    render(<Espace />);

    expect(await screen.findByRole("alert")).toHaveTextContent(message);
  });

  it("ne montre aucun contrôle d'édition à un compte non vendeur", () => {
    definirRoles(["BUYER"]);
    render(<Espace />);

    expect(screen.getByText("La gestion des annonces est réservée aux comptes vendeurs.")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /modifier|supprimer/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("link", { name: /mettre en vente/i })).not.toBeInTheDocument();
    expect(requete).not.toHaveBeenCalled();
  });

  it.each([[true], [false]])("garde le diagnostic réservé au développement (DEV=%s)", (dev) => {
    vi.stubEnv("DEV", dev);
    servir({ [MES_ANNONCES]: [[]] });
    render(<Espace />);

    expect(screen.queryByRole("button", { name: "Tester la connexion API" }) !== null).toBe(dev);
  });
});

describe("Modification", () => {
  const MODIFIEE: Annonce = { ...PUBLIEE, titre: "Vinyle Homework 1re édition", prix: 95.5, statut: "EN_ATTENTE" };

  async function ouvrirEdition(titre = "Vinyle Homework") {
    await cliquer(screen.getByRole("button", { name: `Modifier ${titre}` }));
    return screen.getByRole("form", { name: /modifier l'annonce/i });
  }

  it("préremplit le formulaire avec l'annonce", async () => {
    servir({ [MES_ANNONCES]: [TOUTES] });
    await afficherEspace();

    const formulaire = await ouvrirEdition();

    expect(within(formulaire).getByLabelText("Titre")).toHaveValue("Vinyle Homework");
    expect(within(formulaire).getByLabelText("Description")).toHaveValue("Pressage original 1997.");
    expect(within(formulaire).getByLabelText("Prix (€)")).toHaveValue("79,90");
    expect(formulaire).toHaveTextContent(/quitte le catalogue jusqu'à sa nouvelle approbation/);
  });

  it.each([
    ["Titre", "", "Le titre est obligatoire."],
    ["Titre", "T".repeat(121), "Le titre ne doit pas dépasser 120 caractères (actuellement 121)."],
    ["Description", "D".repeat(256), "La description ne doit pas dépasser 255 caractères (actuellement 256)."],
    ["Prix (€)", "0", "Le prix doit être supérieur à 0 €."],
    ["Prix (€)", "12,345", "Le prix ne peut pas avoir plus de 2 décimales."],
  ])("valide le champ %s comme le serveur (%s)", async (libelle, valeur, message) => {
    servir({ [MES_ANNONCES]: [TOUTES] });
    await afficherEspace();
    await ouvrirEdition();

    saisir(libelle, valeur);

    expect(screen.getByText(message)).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Enregistrer" })).toBeDisabled();
  });

  it("envoie un PUT correct et remet l'annonce publiée en attente après confirmation", async () => {
    const reponse = differee<Annonce>();
    servir({ [MES_ANNONCES]: [TOUTES, [REFUSEE, MODIFIEE, EN_ATTENTE]], "PUT /api/annonces/8": [reponse.promesse] });
    await afficherEspace();
    await ouvrirEdition();
    saisir("Titre", "  Vinyle Homework 1re édition ");
    saisir("Prix (€)", "95,50");

    await cliquer(screen.getByRole("button", { name: "Enregistrer" }));

    const [[chemin, options]] = appels("PUT /api/annonces/8");
    expect(chemin).toBe("/api/annonces/8");
    expect(options).toEqual({
      methode: "PUT",
      authentifie: true,
      corps: { titre: "Vinyle Homework 1re édition", description: "Pressage original 1997.", prix: 95.5 },
    });
    expect(Object.keys(options?.corps as object).sort()).toEqual(["description", "prix", "titre"]);

    // Aucun changement local avant la confirmation du serveur.
    expect(screen.getByRole("button", { name: "Enregistrement…" })).toBeDisabled();
    expect(screen.getByTestId("publiees")).toHaveTextContent("1");
    expect(screen.getByTestId("en-attente")).toHaveTextContent("1");

    await act(async () => {
      reponse.resoudre(MODIFIEE);
      await reponse.promesse;
    });

    expect(screen.queryByRole("form")).not.toBeInTheDocument();
    expect(ligne("Vinyle Homework 1re édition")).toHaveTextContent("En attente de validation");
    expect(ligne("Vinyle Homework 1re édition")).toHaveTextContent("95,50 €");
    expect(screen.getByTestId("publiees")).toHaveTextContent("0");
    expect(screen.getByTestId("en-attente")).toHaveTextContent("2");
    expect(screen.getByRole("status")).toHaveTextContent(/en attente de validation par un administrateur/);
    // La liste est relue apres la modification.
    expect(appels(MES_ANNONCES)).toHaveLength(2);
  });

  it("annule une modification sans rien envoyer", async () => {
    servir({ [MES_ANNONCES]: [TOUTES] });
    await afficherEspace();
    await ouvrirEdition();
    saisir("Titre", "Titre abandonné");

    await cliquer(screen.getByRole("button", { name: "Annuler" }));

    expect(screen.queryByRole("form")).not.toBeInTheDocument();
    expect(ligne("Vinyle Homework")).toHaveTextContent("Publiée");
    expect(appels("PUT /api/annonces/8")).toHaveLength(0);
  });

  it("empêche le double envoi", async () => {
    const reponse = differee<Annonce>();
    servir({ [MES_ANNONCES]: [TOUTES], "PUT /api/annonces/8": [reponse.promesse] });
    await afficherEspace();
    const formulaire = await ouvrirEdition();

    const enregistrer = screen.getByRole("button", { name: "Enregistrer" });
    act(() => {
      fireEvent.click(enregistrer);
      fireEvent.click(enregistrer);
      fireEvent.submit(formulaire);
    });

    expect(appels("PUT /api/annonces/8")).toHaveLength(1);
    // Pendant l'envoi, la suppression de la meme annonce est impossible.
    expect(screen.queryByRole("button", { name: "Supprimer Vinyle Homework" })).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Modifier Game Boy DMG-01" })).toBeDisabled();

    await act(async () => {
      reponse.resoudre(MODIFIEE);
      await reponse.promesse;
    });
    expect(appels("PUT /api/annonces/8")).toHaveLength(1);
  });

  it.each([
    ["400", new ErreurApi("http", "Erreur du serveur Collector (400).", 400), /refusé les données/],
    ["401", new ErreurApi("non-authentifie", "Connexion requise ou session expirée.", 401), /reconnecte-toi/i],
    ["403", new ErreurApi("interdit", "Action non autorisée pour ce compte.", 403), /droits nécessaires/],
    ["404", new ErreurApi("http", "Erreur du serveur Collector (404).", 404), /introuvable ou n'est plus accessible/],
    ["500", new ErreurApi("http", "Erreur du serveur Collector (500).", 500), /erreur du serveur collector \(500\)/i],
    ["réseau", new ErreurApi("reseau", "Le serveur Collector est injoignable."), /impossible de confirmer la modification : elle a peut-être été enregistrée/i],
    ["réponse inattendue", { ...PUBLIEE, statut: "PUBLIEE" }, /la modification a peut-être été enregistrée/],
    ["inconnue", new TypeError("x is undefined at Espace.tsx:12"), /erreur inattendue/i],
  ])("erreur %s : message clair, saisie conservée, aucun faux succès", async (_cas, reponse, message) => {
    servir({ [MES_ANNONCES]: [TOUTES], "PUT /api/annonces/8": [reponse] });
    await afficherEspace();
    await ouvrirEdition();
    saisir("Titre", "Vinyle Homework 1re édition");

    await cliquer(screen.getByRole("button", { name: "Enregistrer" }));

    const alerte = screen.getByRole("alert");
    expect(alerte).toHaveTextContent(message);
    expect(alerte).not.toHaveTextContent(/Bearer|jeton|Espace\.tsx|undefined/);
    expect(screen.getByLabelText("Titre")).toHaveValue("Vinyle Homework 1re édition");
    expect(screen.getByRole("button", { name: "Enregistrer" })).toBeEnabled();
    expect(screen.queryByRole("status")).not.toBeInTheDocument();
    expect(screen.getByTestId("publiees")).toHaveTextContent("1");
  });

  it("n'écrase pas une édition en cours lors d'une actualisation", async () => {
    servir({ [MES_ANNONCES]: [TOUTES, [{ ...REFUSEE }, { ...PUBLIEE, titre: "Titre relu" }, EN_ATTENTE]] });
    await afficherEspace();
    await ouvrirEdition();
    saisir("Titre", "Ma saisie en cours");

    await cliquer(screen.getByRole("button", { name: "Actualiser" }));

    expect(appels(MES_ANNONCES)).toHaveLength(2);
    expect(screen.getByLabelText("Titre")).toHaveValue("Ma saisie en cours");
  });

  it("ignore une ancienne lecture revenue après la modification", async () => {
    const lente = differee<Annonce[]>();
    servir({
      [MES_ANNONCES]: [TOUTES, lente.promesse, [REFUSEE, MODIFIEE, EN_ATTENTE]],
      "PUT /api/annonces/8": [MODIFIEE],
    });
    await afficherEspace();

    act(() => {
      fireEvent.click(screen.getByRole("button", { name: "Actualiser" }));
    });
    await ouvrirEdition();
    saisir("Titre", "Vinyle Homework 1re édition");
    await cliquer(screen.getByRole("button", { name: "Enregistrer" }));

    // L'ancienne reponse (annonce encore PUBLIEE) arrive en dernier : elle est ignoree.
    await act(async () => {
      lente.resoudre(TOUTES);
      await lente.promesse;
    });

    expect(ligne("Vinyle Homework 1re édition")).toHaveTextContent("En attente de validation");
    expect(screen.getByTestId("publiees")).toHaveTextContent("0");
  });
});

describe("Suppression", () => {
  it("demande une confirmation explicite et permet d'annuler sans requête", async () => {
    servir({ [MES_ANNONCES]: [TOUTES] });
    await afficherEspace();

    await cliquer(screen.getByRole("button", { name: "Supprimer Game Boy DMG-01" }));

    const confirmation = screen.getByRole("group", { name: /supprimer définitivement « Game Boy DMG-01 »/i });
    expect(confirmation).toHaveTextContent("irréversible");
    expect(appels("DELETE /api/annonces/7")).toHaveLength(0);

    await cliquer(within(confirmation).getByRole("button", { name: "Annuler" }));

    expect(screen.queryByRole("group")).not.toBeInTheDocument();
    expect(ligne("Game Boy DMG-01")).toBeInTheDocument();
    expect(appels("DELETE /api/annonces/7")).toHaveLength(0);
  });

  it("supprime après confirmation et retire l'annonce seulement après le 204", async () => {
    const reponse = differee<undefined>();
    servir({ [MES_ANNONCES]: [TOUTES, [REFUSEE, PUBLIEE]], "DELETE /api/annonces/7": [reponse.promesse] });
    await afficherEspace();
    await cliquer(screen.getByRole("button", { name: "Supprimer Game Boy DMG-01" }));

    const confirmer = screen.getByRole("button", { name: "Confirmer la suppression" });
    act(() => {
      fireEvent.click(confirmer);
      fireEvent.click(confirmer);
    });

    expect(appels("DELETE /api/annonces/7")).toEqual([["/api/annonces/7", { methode: "DELETE", authentifie: true }]]);
    // Pas de suppression optimiste : l'annonce reste affichee et verrouillee.
    expect(ligne("Game Boy DMG-01")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Suppression…" })).toBeDisabled();
    expect(screen.getByTestId("total")).toHaveTextContent("3");

    await act(async () => {
      reponse.resoudre(undefined);
      await reponse.promesse;
    });

    expect(screen.queryByText("Game Boy DMG-01", { selector: "strong" })).not.toBeInTheDocument();
    expect(screen.getByRole("status")).toHaveTextContent("« Game Boy DMG-01 » est supprimée définitivement.");
    expect(screen.getByTestId("total")).toHaveTextContent("2");
    expect(appels("DELETE /api/annonces/7")).toHaveLength(1);
  });

  it.each([
    ["réseau", new ErreurApi("reseau", "Le serveur Collector est injoignable."), /impossible de confirmer la suppression : elle a peut-être été appliquée/i, true],
    ["404", new ErreurApi("http", "Erreur du serveur Collector (404).", 404), /introuvable ou n'est plus accessible/, true],
    ["403", new ErreurApi("interdit", "Action non autorisée pour ce compte.", 403), /droits nécessaires/, false],
    ["500", new ErreurApi("http", "Erreur du serveur Collector (500).", 500), /\(500\)/, true],
    ["réponse inattendue", "", /la suppression a peut-être été appliquée/, true],
  ])("erreur %s : annonce conservée, état expliqué", async (_cas, reponse, message, actualiser) => {
    servir({ [MES_ANNONCES]: [TOUTES], "DELETE /api/annonces/7": [reponse] });
    await afficherEspace();
    await cliquer(screen.getByRole("button", { name: "Supprimer Game Boy DMG-01" }));

    await cliquer(screen.getByRole("button", { name: "Confirmer la suppression" }));

    const alerte = screen.getByRole("alert");
    expect(alerte).toHaveTextContent(message);
    expect(within(alerte).queryByRole("button", { name: "Actualiser mes annonces" }) !== null).toBe(actualiser);
    expect(ligne("Game Boy DMG-01")).toBeInTheDocument();
    expect(screen.queryByRole("status")).not.toBeInTheDocument();
  });

  it("réseau : propose d'actualiser avant de retenter", async () => {
    servir({
      [MES_ANNONCES]: [TOUTES, [REFUSEE, PUBLIEE]],
      "DELETE /api/annonces/7": [new ErreurApi("reseau", "Le serveur Collector est injoignable.")],
    });
    await afficherEspace();
    await cliquer(screen.getByRole("button", { name: "Supprimer Game Boy DMG-01" }));
    await cliquer(screen.getByRole("button", { name: "Confirmer la suppression" }));

    await cliquer(within(screen.getByRole("alert")).getByRole("button", { name: "Actualiser mes annonces" }));

    // La suppression avait bien ete appliquee : l'annonce disparait apres relecture.
    expect(screen.queryByText("Game Boy DMG-01", { selector: "strong" })).not.toBeInTheDocument();
    expect(appels("DELETE /api/annonces/7")).toHaveLength(1);
  });
});

describe("Accès à Mon espace", () => {
  const authentifieInitial = keycloak.authenticated;

  afterEach(() => {
    window.location.hash = "";
    keycloak.authenticated = authentifieInitial;
  });

  it("demande une connexion à un visiteur", () => {
    window.location.hash = "#/espace";
    render(<App />);

    expect(screen.getByRole("heading", { name: /connexion nécessaire/i })).toBeInTheDocument();
    expect(requete).not.toHaveBeenCalled();
  });

  it("ouvre mes annonces à un vendeur connecté", async () => {
    keycloak.authenticated = true;
    servir({ [MES_ANNONCES]: [TOUTES] });
    window.location.hash = "#/espace";
    render(<App />);

    expect(await screen.findByRole("list")).toHaveTextContent("Game Boy DMG-01");
  });
});

/* ---------- Photos ---------- */

describe("Photos de mes annonces", () => {
  const creerUrl = vi.fn<(objet: Blob) => string>();
  const revoquerUrl = vi.fn<(url: string) => void>();

  beforeEach(() => {
    let numero = 0;
    creerUrl.mockReset().mockImplementation(() => `blob:photo-${++numero}`);
    revoquerUrl.mockReset();
    // jsdom ne fournit pas les URL d'objets : simulees pour suivre creation et revocation.
    Object.defineProperty(URL, "createObjectURL", { configurable: true, writable: true, value: creerUrl });
    Object.defineProperty(URL, "revokeObjectURL", { configurable: true, writable: true, value: revoquerUrl });
  });

  function photo(id: number, ordre: number, annonceId = 7) {
    return {
      id,
      annonceId,
      ordre,
      typeMime: "image/png",
      taille: 10,
      largeur: 64,
      hauteur: 48,
      contenu: `/api/annonces/${annonceId}/photos/${id}/contenu`,
    };
  }

  const PNG = () => new Blob([new Uint8Array([0x89, 0x50, 0x4e, 0x47])], { type: "image/png" });

  function image(nom: string, type = "image/png", taille = 10): File {
    return new File([new Uint8Array(taille)], nom, { type });
  }

  async function choisir(titre: string, ...fichiers: File[]) {
    // L'ajout n'est possible qu'une fois les photos existantes connues (places restantes).
    await within(ligne(titre)).findByText(/^Photos \d \/ 5$/);
    await act(async () => {
      fireEvent.change(screen.getByLabelText(`Photos à ajouter à ${titre}`), { target: { files: fichiers } });
    });
  }

  it("affiche les photos privées, lues avec le jeton et affichées par une URL locale", async () => {
    servir({
      [MES_ANNONCES]: [[EN_ATTENTE]],
      "GET /api/annonces/7/photos": [[photo(72, 2), photo(71, 1)]],
      "GET /api/annonces/7/photos/71/contenu": [PNG()],
      "GET /api/annonces/7/photos/72/contenu": [PNG()],
    });
    await afficherEspace();

    const premiere = await screen.findByRole("img", { name: "Photo 1 de « Game Boy DMG-01 »" });
    expect(premiere.getAttribute("src")).toMatch(/^blob:photo-/);
    expect(await screen.findByRole("img", { name: "Photo 2 de « Game Boy DMG-01 »" })).toBeInTheDocument();
    expect(requete).toHaveBeenCalledWith("/api/annonces/7/photos", expect.objectContaining({ authentifie: true }));
    expect(requete).toHaveBeenCalledWith(
      "/api/annonces/7/photos/71/contenu",
      expect.objectContaining({ authentifie: true, reponse: "blob", signal: expect.any(AbortSignal) }),
    );
    // Aucune image chargee directement depuis l'API (le navigateur n'y joindrait pas le jeton).
    expect(document.querySelector('img[src*="/api/"]')).toBeNull();
    expect(ligne("Game Boy DMG-01")).toHaveTextContent("Photos 2 / 5");
  });

  it("affiche les photos d'une annonce refusée à son vendeur", async () => {
    servir({
      [MES_ANNONCES]: [[REFUSEE]],
      "GET /api/annonces/9/photos": [[photo(91, 1, 9)]],
      "GET /api/annonces/9/photos/91/contenu": [PNG()],
    });
    await afficherEspace();

    expect(await screen.findByRole("img", { name: "Photo 1 de « Affiche Blade Runner »" })).toBeInTheDocument();
  });

  it("signale une image illisible sans casser la liste", async () => {
    servir({
      [MES_ANNONCES]: [[EN_ATTENTE]],
      "GET /api/annonces/7/photos": [[photo(71, 1)]],
      "GET /api/annonces/7/photos/71/contenu": [new Blob(["<html>"], { type: "text/html" })],
    });
    await afficherEspace();

    expect(await screen.findByRole("img", { name: "Photo 1 de « Game Boy DMG-01 » : image indisponible" })).toBeInTheDocument();
    expect(creerUrl).not.toHaveBeenCalled();
  });

  it("propose de recharger des photos indisponibles", async () => {
    servir({
      [MES_ANNONCES]: [[EN_ATTENTE]],
      "GET /api/annonces/7/photos": [new ErreurApi("http", "Erreur du serveur Collector (503).", 503), [photo(71, 1)]],
      "GET /api/annonces/7/photos/71/contenu": [PNG()],
    });
    await afficherEspace();

    expect(await screen.findByText(/Photos indisponibles : Le stockage des photos est momentanément indisponible/)).toBeInTheDocument();
    await cliquer(screen.getByRole("button", { name: "Recharger les photos de Game Boy DMG-01" }));

    expect(await screen.findByRole("img", { name: "Photo 1 de « Game Boy DMG-01 »" })).toBeInTheDocument();
  });

  it("ajoute une photo à une annonce publiée, rafraîchit et explique son retour en attente", async () => {
    const REPASSEE: Annonce = { ...PUBLIEE, statut: "EN_ATTENTE" };
    servir({
      [MES_ANNONCES]: [[PUBLIEE], [REPASSEE]],
      "GET /api/annonces/8/photos": [[], [photo(81, 1, 8)]],
      "POST /api/annonces/8/photos": [photo(81, 1, 8)],
      "GET /api/annonces/8/photos/81/contenu": [PNG()],
    });
    await afficherEspace();
    expect(ligne("Vinyle Homework")).toHaveTextContent(/elle quitte le catalogue jusqu'à sa nouvelle approbation/);

    await choisir("Vinyle Homework", image("pochette.png"));

    const envoi = appels("POST /api/annonces/8/photos");
    expect(envoi).toHaveLength(1);
    expect(envoi[0][1]).toMatchObject({ authentifie: true });
    const formulaire = envoi[0][1]?.formulaire;
    expect(formulaire).toBeInstanceOf(FormData);
    expect(formulaire?.get("fichier")).toMatchObject({ type: "image/png" });
    const statut = screen.getByRole("status");
    expect(statut).toHaveTextContent("1 photo ajoutée à « Vinyle Homework ».");
    expect(statut).toHaveTextContent(/repasse en attente de validation : toute photo doit être vérifiée par un administrateur/);
    expect(statut).toHaveTextContent(/quitte le catalogue/);
    // Statut et photos relus depuis le serveur.
    expect(await screen.findByRole("img", { name: "Photo 1 de « Vinyle Homework »" })).toBeInTheDocument();
    expect(ligne("Vinyle Homework")).toHaveTextContent("En attente de validation");
    expect(appels(MES_ANNONCES)).toHaveLength(2);
    expect(appels("GET /api/annonces/8/photos")).toHaveLength(2);
  });

  it("limite l'ajout à 5 photos par annonce", async () => {
    servir({
      [MES_ANNONCES]: [[EN_ATTENTE, PUBLIEE]],
      "GET /api/annonces/7/photos": [[1, 2, 3, 4, 5].map((n) => photo(70 + n, n))],
      "GET /api/annonces/8/photos": [[1, 2, 3, 4].map((n) => photo(80 + n, n, 8))],
      "POST /api/annonces/8/photos": [photo(85, 5, 8)],
    });
    await afficherEspace();

    expect(await within(ligne("Game Boy DMG-01")).findByText("Photos 5 / 5")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Ajouter des photos à Game Boy DMG-01" })).toBeDisabled();

    await choisir("Vinyle Homework", image("a.png"), image("b.png"));

    expect(appels("POST /api/annonces/8/photos")).toHaveLength(1);
    expect(ligne("Vinyle Homework")).toHaveTextContent("5 photos maximum par annonce : 1 fichier n'a pas été ajouté.");
  });

  it("refuse un format non accepté sans requête", async () => {
    servir({ [MES_ANNONCES]: [[EN_ATTENTE]] });
    await afficherEspace();

    await choisir("Game Boy DMG-01", image("anim.gif", "image/gif"));

    expect(appels("POST /api/annonces/7/photos")).toHaveLength(0);
    expect(ligne("Game Boy DMG-01")).toHaveTextContent("« anim.gif » n'est pas une image JPEG, PNG ou WebP.");
  });

  it.each([
    ["403", new ErreurApi("interdit", "Action non autorisée pour ce compte.", 403), /droits de vendeur/, false],
    ["409", new ErreurApi("http", "Erreur du serveur Collector (409).", 409), /déjà 5 photos/, false],
    ["413", new ErreurApi("http", "Erreur du serveur Collector (413).", 413), /dépasse 5 Mo/, false],
    ["503", new ErreurApi("http", "Erreur du serveur Collector (503).", 503), /momentanément indisponible/, false],
    ["401", new ErreurApi("non-authentifie", "Connexion requise ou session expirée.", 401), /reconnecte-toi/i, true],
    ["réseau", new ErreurApi("reseau", "Le serveur Collector est injoignable."), /a peut-être été ajoutée.*Actualise/, false],
  ])("explique l'échec %s d'un ajout sans annoncer de réussite", async (_cas, erreur, message, reconnexion) => {
    servir({ [MES_ANNONCES]: [[EN_ATTENTE]], "POST /api/annonces/7/photos": [erreur] });
    await afficherEspace();

    await choisir("Game Boy DMG-01", image("a.png"));

    const alerte = screen.getByRole("alert");
    expect(alerte).toHaveTextContent(message);
    expect(alerte).not.toHaveTextContent(/Bearer|jeton/);
    expect(within(alerte).queryByRole("button", { name: "Se reconnecter" }) !== null).toBe(reconnexion);
    expect(screen.queryByRole("status")).not.toBeInTheDocument();
  });

  it("indique les photos déjà ajoutées quand un envoi multiple s'interrompt", async () => {
    servir({
      [MES_ANNONCES]: [[EN_ATTENTE]],
      "POST /api/annonces/7/photos": [photo(71, 1), new ErreurApi("reseau", "Le serveur Collector est injoignable.")],
    });
    await afficherEspace();

    await choisir("Game Boy DMG-01", image("a.png"), image("b.png"), image("c.png"));

    // Arret a la coupure : c.png n'est pas tentee.
    expect(appels("POST /api/annonces/7/photos")).toHaveLength(2);
    expect(screen.getByRole("alert")).toHaveTextContent(/^1 photo ajoutée ; un envoi a échoué : Impossible de confirmer l'envoi/);
  });

  it("retire une photo après confirmation et rafraîchit l'annonce", async () => {
    servir({
      [MES_ANNONCES]: [[PUBLIEE], [{ ...PUBLIEE, statut: "EN_ATTENTE" }]],
      "GET /api/annonces/8/photos": [[photo(81, 1, 8)], []],
      "GET /api/annonces/8/photos/81/contenu": [PNG()],
      "DELETE /api/annonces/8/photos/81": [undefined],
    });
    await afficherEspace();
    await screen.findByRole("img", { name: "Photo 1 de « Vinyle Homework »" });

    await cliquer(screen.getByRole("button", { name: "Retirer la photo 1 de Vinyle Homework" }));
    await cliquer(screen.getByRole("button", { name: "Garder" }));
    expect(appels("DELETE /api/annonces/8/photos/81")).toHaveLength(0);

    await cliquer(screen.getByRole("button", { name: "Retirer la photo 1 de Vinyle Homework" }));
    await cliquer(screen.getByRole("button", { name: "Confirmer le retrait" }));

    expect(appels("DELETE /api/annonces/8/photos/81")[0][1]).toEqual({ methode: "DELETE", authentifie: true });
    expect(screen.getByRole("status")).toHaveTextContent("Photo 1 retirée de « Vinyle Homework ». Ton annonce repasse en attente de validation");
    expect(await within(ligne("Vinyle Homework")).findByText("Aucune photo pour le moment.")).toBeInTheDocument();
    expect(ligne("Vinyle Homework")).toHaveTextContent("En attente de validation");
    // L'image retiree n'est plus affichee : son URL locale est liberee.
    expect(revoquerUrl).toHaveBeenCalledWith("blob:photo-1");
  });

  it("ne promet rien quand le retrait est coupé par le réseau", async () => {
    servir({
      [MES_ANNONCES]: [[EN_ATTENTE]],
      "GET /api/annonces/7/photos": [[photo(71, 1)]],
      "GET /api/annonces/7/photos/71/contenu": [PNG()],
      "DELETE /api/annonces/7/photos/71": [new ErreurApi("reseau", "Le serveur Collector est injoignable.")],
    });
    await afficherEspace();

    await cliquer(await screen.findByRole("button", { name: "Retirer la photo 1 de Game Boy DMG-01" }));
    await cliquer(screen.getByRole("button", { name: "Confirmer le retrait" }));

    const alerte = screen.getByRole("alert");
    expect(alerte).toHaveTextContent(/il a peut-être été appliqué/);
    expect(within(alerte).getByRole("button", { name: "Actualiser mes annonces" })).toBeInTheDocument();
  });

  it("bloque modification et suppression de l'annonce pendant l'envoi d'une photo", async () => {
    const envoi = differee<unknown>();
    servir({ [MES_ANNONCES]: [[EN_ATTENTE]], "POST /api/annonces/7/photos": [envoi.promesse] });
    await afficherEspace();

    await choisir("Game Boy DMG-01", image("a.png"));

    expect(screen.getByRole("button", { name: "Modifier Game Boy DMG-01" })).toBeDisabled();
    expect(screen.getByRole("button", { name: "Supprimer Game Boy DMG-01" })).toBeDisabled();
    expect(screen.getByRole("button", { name: "Ajouter des photos à Game Boy DMG-01" })).toBeDisabled();
    expect(ligne("Game Boy DMG-01")).toHaveTextContent("Envoi de la photo 1 sur 1…");

    await act(async () => {
      envoi.resoudre(photo(71, 1));
      await envoi.promesse;
    });
    expect(screen.getByRole("button", { name: "Modifier Game Boy DMG-01" })).toBeEnabled();
  });

  it("libère les URL au démontage et ignore une image arrivée trop tard", async () => {
    const tardive = differee<unknown>();
    servir({
      [MES_ANNONCES]: [[EN_ATTENTE]],
      "GET /api/annonces/7/photos": [[photo(71, 1), photo(72, 2)]],
      "GET /api/annonces/7/photos/71/contenu": [PNG()],
      "GET /api/annonces/7/photos/72/contenu": [tardive.promesse],
    });
    const { unmount } = render(<Espace />);
    await screen.findByRole("img", { name: "Photo 1 de « Game Boy DMG-01 »" });

    unmount();
    expect(revoquerUrl).toHaveBeenCalledWith("blob:photo-1");
    // Lecture annulee au demontage.
    const lecture = appels("GET /api/annonces/7/photos/72/contenu")[0][1];
    expect(lecture?.signal?.aborted).toBe(true);

    await act(async () => {
      tardive.resoudre(PNG());
      await tardive.promesse;
    });
    expect(creerUrl).toHaveBeenCalledTimes(1);
  });

  it("continue après un fichier refusé par le serveur et compte les photos ajoutées", async () => {
    servir({
      [MES_ANNONCES]: [[EN_ATTENTE]],
      "POST /api/annonces/7/photos": [new ErreurApi("http", "Erreur du serveur Collector (422).", 422), photo(71, 1)],
    });
    await afficherEspace();

    await choisir("Game Boy DMG-01", image("abimee.png"), image("nette.png"));

    expect(appels("POST /api/annonces/7/photos")).toHaveLength(2);
    expect(screen.getByRole("alert")).toHaveTextContent(/^1 photo ajoutée ; un envoi a échoué : Photo refusée : l'image est illisible/);
  });
});
