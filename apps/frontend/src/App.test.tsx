// @vitest-environment jsdom

import { act, cleanup, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom/vitest";
import { afterEach, describe, expect, it, vi } from "vitest";
import App from "./App";

// Catalogue vide : aucun appel reseau pendant les tests de navigation.
vi.mock("./lib/api", async (importOriginal) => {
  const original = await importOriginal<typeof import("./lib/api")>();
  return { ...original, api: { requete: vi.fn().mockResolvedValue([]) } };
});

function allerA(hash: string) {
  act(() => {
    window.location.hash = hash;
    window.dispatchEvent(new HashChangeEvent("hashchange"));
  });
}

describe("App", () => {
  afterEach(() => {
    cleanup();
    window.location.hash = "";
  });

  it("affiche l'accueil Collector par défaut", () => {
    render(<App />);

    // Le titre principal de la DA Fanzine est présent.
    expect(
      screen.getByRole("heading", {
        level: 1,
        name: /ton grenier vaut de l'or/i,
      }),
    ).toBeInTheDocument();

    // Le rayon unique et la grille du catalogue sont affichés.
    expect(screen.getByRole("button", { name: /tout/i })).toBeInTheDocument();
    expect(
      screen.getByRole("heading", { name: /frais du jour/i }),
    ).toBeInTheDocument();
  });

  it("propose un lien d'évitement vers le contenu (accessibilité)", () => {
    render(<App />);
    expect(
      screen.getByRole("link", { name: "Aller au contenu principal" }),
    ).toHaveAttribute("href", "#contenu");
  });

  it("protege les pages privees pour un visiteur", () => {
    render(<App />);

    // Un visiteur ne peut pas acceder a la mise en vente.
    allerA("#/vendre");
    expect(
      screen.getByRole("heading", { name: /connexion nécessaire/i }),
    ).toBeInTheDocument();

    // La messagerie necessite aussi une connexion.
    allerA("#/messagerie");
    expect(
      screen.getByRole("heading", { name: /connexion nécessaire/i }),
    ).toBeInTheDocument();

    // Le back-office est inaccessible aux visiteurs.
    allerA("#/admin");
    expect(
      screen.getByRole("heading", { name: /connexion nécessaire/i }),
    ).toBeInTheDocument();
  });

  it("revient à l'accueil pour une route inconnue", () => {
    window.location.hash = "#/nimporte-quoi";
    render(<App />);
    expect(
      screen.getByRole("heading", { level: 1, name: /ton grenier/i }),
    ).toBeInTheDocument();
  });
});
