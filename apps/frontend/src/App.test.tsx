// @vitest-environment jsdom

import { act, cleanup, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom/vitest";
import { afterEach, describe, expect, it } from "vitest";
import App from "./App";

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
    expect(screen.getByRole("heading", { level: 1, name: /ton grenier vaut de l'or/i })).toBeInTheDocument();

    // Les rayons et les nouveautés sont affichés.
    expect(screen.getByRole("button", { name: /figurines/i })).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: /frais du jour/i })).toBeInTheDocument();
  });

  it("propose un lien d'évitement vers le contenu (accessibilité)", () => {
    render(<App />);
    expect(screen.getByRole("link", { name: "Aller au contenu principal" })).toHaveAttribute("href", "#contenu");
  });

  it("navigue vers chaque page à partir du hash", () => {
    render(<App />);

    allerA("#/vendre");
    expect(screen.getByRole("heading", { level: 1, name: /vide ton grenier/i })).toBeInTheDocument();

    allerA("#/messagerie");
    expect(screen.getByRole("heading", { level: 1, name: /messages/i })).toBeInTheDocument();

    allerA("#/admin");
    expect(screen.getByRole("heading", { level: 1, name: /modération/i })).toBeInTheDocument();
  });

  it("revient à l'accueil pour une route inconnue", () => {
    window.location.hash = "#/nimporte-quoi";
    render(<App />);
    expect(screen.getByRole("heading", { level: 1, name: /ton grenier/i })).toBeInTheDocument();
  });
});
