// @vitest-environment jsdom

import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom/vitest";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ErreurApi, type ClientApi } from "../lib/api";
import { Espace } from "../pages/Espace";
import { interpreterDiagnostic, ROUTE_DIAGNOSTIC } from "../lib/diagnosticApi";
import { DiagnosticApi } from "./DiagnosticApi";

afterEach(() => {
  cleanup();
  vi.unstubAllEnvs();
});

function clientQuiRepond(resultat: unknown, echoue = true): ClientApi & { requete: ReturnType<typeof vi.fn> } {
  return { requete: echoue ? vi.fn().mockRejectedValue(resultat) : vi.fn().mockResolvedValue(resultat) };
}

async function lancerDiagnostic(client: ClientApi): Promise<HTMLElement> {
  render(<DiagnosticApi client={client} />);
  fireEvent.click(screen.getByRole("button", { name: "Tester la connexion API" }));
  const statut = screen.getByRole("status");
  await vi.waitFor(() => expect(statut).not.toBeEmptyDOMElement());
  return statut;
}

describe("interpreterDiagnostic", () => {
  it.each([
    [new ErreurApi("interdit", "", 403), true, /JWT accepté.*403/],
    [new ErreurApi("non-authentifie", "", 401), false, /authentification.*401/],
    [new ErreurApi("non-authentifie", ""), false, /non connecté ou session expirée/],
    [new ErreurApi("reseau", ""), false, /injoignable ou .*CORS/],
    [new ErreurApi("http", "", 500), false, /inattendue.*500/],
    [new Error("autre"), false, /erreur inattendue/],
  ])("%s → réussi=%s", (erreur, reussi, message) => {
    const resultat = interpreterDiagnostic(erreur);

    expect(resultat.reussi).toBe(reussi);
    expect(resultat.message).toMatch(message);
  });
});

describe("DiagnosticApi", () => {
  it("envoie un appel authentifié vers la route non autorisée", async () => {
    const client = clientQuiRepond(new ErreurApi("interdit", "", 403));

    await lancerDiagnostic(client);

    expect(client.requete).toHaveBeenCalledWith(ROUTE_DIAGNOSTIC, { authentifie: true });
    // Route non declaree cote backend : surtout pas un identifiant d'annonce, devenu public.
    expect(ROUTE_DIAGNOSTIC).toBe("/api/annonces/brouillons");
  });

  it("affiche un diagnostic réussi pour un 403", async () => {
    const statut = await lancerDiagnostic(clientQuiRepond(new ErreurApi("interdit", "", 403)));

    expect(statut).toHaveTextContent("Connexion API OK");
  });

  it("affiche un échec d'authentification pour un 401", async () => {
    const statut = await lancerDiagnostic(clientQuiRepond(new ErreurApi("non-authentifie", "", 401)));

    expect(statut).toHaveTextContent("Échec d'authentification");
  });

  it("affiche un échec de connexion pour une erreur réseau ou CORS", async () => {
    const statut = await lancerDiagnostic(clientQuiRepond(new ErreurApi("reseau", "")));

    expect(statut).toHaveTextContent("Échec de connexion");
  });

  it("signale une réponse 2xx comme anormale", async () => {
    const statut = await lancerDiagnostic(clientQuiRepond("ok", false));

    expect(statut).toHaveTextContent("Réponse inattendue");
  });

  it("n'affiche jamais de jeton", async () => {
    const statut = await lancerDiagnostic(clientQuiRepond(new ErreurApi("interdit", "", 403)));

    expect(statut.textContent).not.toMatch(/Bearer|eyJ/);
  });
});

describe("Espace", () => {
  it("affiche le diagnostic en mode développement", () => {
    vi.stubEnv("DEV", true);
    render(<Espace />);

    expect(screen.getByRole("button", { name: "Tester la connexion API" })).toBeInTheDocument();
  });

  it("n'affiche pas le diagnostic hors mode développement", () => {
    vi.stubEnv("DEV", false);
    render(<Espace />);

    expect(screen.queryByRole("button", { name: "Tester la connexion API" })).not.toBeInTheDocument();
  });
});
