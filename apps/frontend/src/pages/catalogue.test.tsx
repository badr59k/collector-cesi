// @vitest-environment jsdom

import { act, cleanup, fireEvent, render, screen, waitFor, within } from "@testing-library/react";
import "@testing-library/jest-dom/vitest";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import App from "../App";
import { ErreurApi, type OptionsRequete } from "../lib/api";
import type { Annonce } from "../lib/annonces";
import { Accueil } from "./Accueil";

// Client HTTP simule : le module d'annonces reel l'utilise, aucune requete reseau.
const requete = vi.hoisted(() => vi.fn<(chemin: string, options?: OptionsRequete) => Promise<unknown>>());
vi.mock("../lib/api", async (importOriginal) => {
  const original = await importOriginal<typeof import("../lib/api")>();
  return { ...original, api: { requete } };
});

const GAME_BOY: Annonce = { id: 3, titre: "Game Boy DMG-01", description: "Console de 1989, écran intact.", prix: 140, statut: "PUBLIEE" };
const VINYLE: Annonce = { id: 5, titre: "Vinyle Homework", description: "Pressage original 1997.", prix: 80, statut: "PUBLIEE" };
const AFFICHE: Annonce = { id: 4, titre: "Affiche Blade Runner", description: "Affiche cinéma 120 × 160.", prix: 290, statut: "PUBLIEE" };

const INTROUVABLE = () => new ErreurApi("http", "Erreur du serveur Collector (404).", 404);

/** Repond selon le chemin demande ; 404 pour une fiche inconnue. */
function servir(reponses: Record<string, unknown>) {
  requete.mockImplementation((chemin) => {
    if (!(chemin in reponses)) {
      return Promise.reject(INTROUVABLE());
    }
    const reponse = reponses[chemin];
    return reponse instanceof Error ? Promise.reject(reponse) : Promise.resolve(reponse);
  });
}

/** Promesse resolue a la demande, pour controler l'ordre d'arrivee des reponses. */
function differee<T>() {
  let resoudre: (valeur: T) => void = () => undefined;
  const promesse = new Promise<T>((r) => {
    resoudre = r;
  });
  return { promesse, resoudre };
}

function allerA(hash: string) {
  act(() => {
    window.location.hash = hash;
    window.dispatchEvent(new HashChangeEvent("hashchange"));
  });
}

function titresDesCartes(): string[] {
  return within(screen.getByRole("region", { name: /frais du jour/i }))
    .getAllByRole("heading", { level: 3 })
    .map((titre) => titre.textContent ?? "");
}

beforeEach(() => {
  requete.mockReset();
  vi.spyOn(window, "scrollTo").mockImplementation(() => undefined);
});

afterEach(() => {
  cleanup();
  window.location.hash = "";
  vi.restoreAllMocks();
});

describe("Catalogue public", () => {
  it("affiche les vraies annonces avec un lien vers leur fiche", async () => {
    servir({ "/api/annonces": [GAME_BOY, VINYLE] });
    render(<Accueil />);

    const titre = await screen.findByRole("heading", { level: 3, name: "Game Boy DMG-01" });
    expect(titre.closest("a")).toHaveAttribute("href", "#/article/3");
    expect(screen.getByRole("heading", { level: 3, name: "Vinyle Homework" }).closest("a")).toHaveAttribute("href", "#/article/5");
    expect(screen.getByText("2 annonces en ligne")).toBeInTheDocument();
    // Les nouveautés fictives du POC ont disparu.
    expect(screen.queryByText(/Air Jordan/)).not.toBeInTheDocument();
    expect(screen.queryByText(/Boba Fett/)).not.toBeInTheDocument();
  });

  it("lit le catalogue sans jeton", async () => {
    servir({ "/api/annonces": [GAME_BOY] });
    render(<Accueil />);
    await screen.findByRole("heading", { level: 3, name: "Game Boy DMG-01" });

    expect(requete).toHaveBeenCalledWith("/api/annonces", expect.objectContaining({ signal: expect.any(AbortSignal) }));
    expect(requete.mock.calls.every(([, options]) => options?.authentifie !== true)).toBe(true);
  });

  it("affiche le chargement", () => {
    requete.mockReturnValue(new Promise(() => undefined));
    render(<Accueil />);

    expect(screen.getByRole("status")).toHaveTextContent("Chargement des annonces…");
    const grille = screen.getByRole("region", { name: /frais du jour/i });
    expect(grille).toHaveAttribute("aria-busy", "true");
    expect(within(grille).queryByRole("heading", { level: 3 })).not.toBeInTheDocument();
  });

  it("affiche un catalogue vide", async () => {
    servir({ "/api/annonces": [] });
    render(<Accueil />);

    expect(await screen.findByRole("heading", { name: "Aucune annonce pour le moment" })).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });

  it("signale une panne réseau puis réessaie", async () => {
    requete
      .mockRejectedValueOnce(new ErreurApi("reseau", "Le serveur Collector est injoignable."))
      .mockResolvedValueOnce([GAME_BOY]);
    render(<Accueil />);

    const alerte = await screen.findByRole("alert");
    expect(alerte).toHaveTextContent("Catalogue indisponible");
    expect(alerte).toHaveTextContent(/injoignable/);

    fireEvent.click(within(alerte).getByRole("button", { name: "Réessayer" }));

    expect(await screen.findByRole("heading", { level: 3, name: "Game Boy DMG-01" })).toBeInTheDocument();
    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
    expect(requete).toHaveBeenCalledTimes(2);
  });

  it("trie par prix côté navigateur", async () => {
    servir({ "/api/annonces": [GAME_BOY, VINYLE, AFFICHE] });
    render(<Accueil />);
    await screen.findByRole("heading", { level: 3, name: "Game Boy DMG-01" });

    expect(titresDesCartes()).toEqual(["Vinyle Homework", "Affiche Blade Runner", "Game Boy DMG-01"]);

    fireEvent.change(screen.getByLabelText("Trier"), { target: { value: "prix-croissant" } });
    expect(titresDesCartes()).toEqual(["Vinyle Homework", "Game Boy DMG-01", "Affiche Blade Runner"]);

    fireEvent.change(screen.getByLabelText("Trier"), { target: { value: "prix-decroissant" } });
    expect(titresDesCartes()).toEqual(["Affiche Blade Runner", "Game Boy DMG-01", "Vinyle Homework"]);
  });

  it("désactive clairement ce qui n'est pas encore disponible", async () => {
    servir({ "/api/annonces": [GAME_BOY] });
    render(<Accueil />);
    await screen.findByRole("heading", { level: 3, name: "Game Boy DMG-01" });

    expect(screen.getByLabelText(/rechercher \(bientôt disponible\)/i)).toBeDisabled();
    expect(screen.getByLabelText("Prix min")).toBeDisabled();
    expect(screen.getByText("Filtres bientôt disponibles.")).toBeInTheDocument();
    expect(screen.getByText("Rayons thématiques bientôt disponibles.")).toBeInTheDocument();
    // Un seul rayon, avec le vrai nombre d'annonces : aucune catégorie inventée.
    expect(screen.getByRole("button", { name: /tout/i })).toHaveTextContent("1");
    expect(screen.queryByRole("button", { name: /figurines/i })).not.toBeInTheDocument();
  });
});

describe("Fiche d'une annonce", () => {
  it("ouvre la bonne fiche au clic sur une carte", async () => {
    servir({ "/api/annonces": [GAME_BOY, VINYLE], "/api/annonces/5": VINYLE });
    render(<App />);

    const carte = await screen.findByRole("heading", { level: 3, name: "Vinyle Homework" });
    expect(carte.closest("a")).toHaveAttribute("href", "#/article/5");
    allerA("#/article/5");

    expect(await screen.findByRole("heading", { level: 1, name: "Vinyle Homework" })).toBeInTheDocument();
    expect(requete).toHaveBeenCalledWith("/api/annonces/5", expect.objectContaining({ signal: expect.any(AbortSignal) }));
    expect(requete.mock.calls.every(([, options]) => options?.authentifie !== true)).toBe(true);
    expect(screen.getByText("Pressage original 1997.")).toBeInTheDocument();
    expect(screen.getByText("n° 5")).toBeInTheDocument();
    expect(screen.getAllByText("80,00 €").length).toBeGreaterThan(0);
  });

  it("charge la fiche en accès direct", async () => {
    servir({ "/api/annonces/3": GAME_BOY });
    window.location.hash = "#/article/3";
    render(<App />);

    expect(await screen.findByRole("heading", { level: 1, name: "Game Boy DMG-01" })).toBeInTheDocument();
    await waitFor(() => expect(document.title).toBe("Game Boy DMG-01 · Collector.shop"));
  });

  it("n'affiche aucune donnée fictive ni action non disponible", async () => {
    servir({ "/api/annonces/3": GAME_BOY });
    window.location.hash = "#/article/3";
    render(<App />);
    await screen.findByRole("heading", { level: 1, name: "Game Boy DMG-01" });

    expect(screen.getByRole("button", { name: "Achat bientôt disponible" })).toBeDisabled();
    expect(screen.queryByRole("link", { name: /acheter/i })).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /suivre le prix/i })).not.toBeInTheDocument();
    expect(screen.queryByText(/avis ·|Boba Fett|Galaxie 80|Colissimo|450 €/)).not.toBeInTheDocument();
    // Les rubriques du POC ne sont plus presentees comme des donnees reelles.
    expect(screen.queryByRole("heading", { name: "Historique du prix" })).not.toBeInTheDocument();
    expect(screen.queryByRole("heading", { name: /ils ont acheté/i })).not.toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Bientôt sur la fiche" })).toBeInTheDocument();
  });

  it("affiche une fiche inexistante de façon lisible avec retour au catalogue", async () => {
    servir({});
    window.location.hash = "#/article/999";
    render(<App />);

    expect(await screen.findByRole("heading", { level: 1, name: "Annonce introuvable" })).toBeInTheDocument();
    expect(screen.getByText("Cette annonce n'existe pas ou n'est plus en ligne.")).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Retour au catalogue" })).toHaveAttribute("href", "#/");
  });

  it("refuse un identifiant invalide sans appeler l'API", () => {
    window.location.hash = "#/article/abc";
    render(<App />);

    expect(screen.getByRole("heading", { level: 1, name: "Annonce introuvable" })).toBeInTheDocument();
    expect(requete).not.toHaveBeenCalled();
  });

  it("propose de réessayer après une panne", async () => {
    requete
      .mockRejectedValueOnce(new ErreurApi("reseau", "Le serveur Collector est injoignable."))
      .mockResolvedValueOnce(GAME_BOY);
    window.location.hash = "#/article/3";
    render(<App />);

    fireEvent.click(await screen.findByRole("button", { name: "Réessayer" }));

    expect(await screen.findByRole("heading", { level: 1, name: "Game Boy DMG-01" })).toBeInTheDocument();
  });

  it("met à jour la fiche quand l'identifiant change, sans rechargement", async () => {
    servir({ "/api/annonces/3": GAME_BOY, "/api/annonces/5": VINYLE });
    window.location.hash = "#/article/3";
    render(<App />);
    await screen.findByRole("heading", { level: 1, name: "Game Boy DMG-01" });

    allerA("#/article/5");

    expect(await screen.findByRole("heading", { level: 1, name: "Vinyle Homework" })).toBeInTheDocument();
    expect(screen.queryByText("Console de 1989, écran intact.")).not.toBeInTheDocument();

    // Bouton retour du navigateur : le hash revient a la fiche precedente.
    allerA("#/article/3");
    expect(await screen.findByRole("heading", { level: 1, name: "Game Boy DMG-01" })).toBeInTheDocument();
  });

  it("annule la requête précédente et ignore une réponse obsolète", async () => {
    const lente = differee<Annonce>();
    const signaux: AbortSignal[] = [];
    requete.mockImplementation((chemin, options) => {
      if (options?.signal) signaux.push(options.signal);
      return chemin === "/api/annonces/3" ? lente.promesse : Promise.resolve(VINYLE);
    });
    window.location.hash = "#/article/3";
    render(<App />);

    allerA("#/article/5");
    expect(await screen.findByRole("heading", { level: 1, name: "Vinyle Homework" })).toBeInTheDocument();
    expect(signaux[0].aborted).toBe(true);

    // La reponse de l'ancienne fiche arrive en retard : elle n'est pas affichee.
    await act(async () => {
      lente.resoudre(GAME_BOY);
      await lente.promesse;
    });
    expect(screen.getByRole("heading", { level: 1, name: "Vinyle Homework" })).toBeInTheDocument();
    expect(screen.queryByText("Game Boy DMG-01")).not.toBeInTheDocument();
  });

  it("annule la requête du catalogue en quittant la page", async () => {
    let signal: AbortSignal | undefined;
    requete.mockImplementation((_chemin, options) => {
      signal = options?.signal;
      return new Promise(() => undefined);
    });
    render(<App />);
    expect(signal?.aborted).toBe(false);

    servir({ "/api/annonces/3": GAME_BOY });
    allerA("#/article/3");

    expect(signal?.aborted).toBe(true);
    expect(await screen.findByRole("heading", { level: 1, name: "Game Boy DMG-01" })).toBeInTheDocument();
  });
});
