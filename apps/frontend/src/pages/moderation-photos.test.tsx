// @vitest-environment jsdom

import { act, cleanup, fireEvent, render, screen } from "@testing-library/react";
import "@testing-library/jest-dom/vitest";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { URL_API_PAR_DEFAUT } from "../lib/api";
import { keycloak } from "../lib/keycloak";
import { Admin } from "./Admin";

/**
 * Moderation de bout en bout avec le vrai client HTTP (api.ts) : seul fetch est simule.
 * Verifie que les photos privees partent avec Authorization: Bearer, vers l'API seulement.
 */

const JETON = "jeton-admin-de-test";
const GAME_BOY = { id: 7, titre: "Game Boy DMG-01", description: "Console de 1989.", prix: 140, statut: "EN_ATTENTE" };
const PHOTO = { id: 71, annonceId: 7, ordre: 1, typeMime: "image/png", taille: 4, largeur: 64, hauteur: 48, contenu: "/api/annonces/7/photos/71/contenu" };

function json(corps: unknown): Response {
  return new Response(JSON.stringify(corps), { status: 200, headers: { "Content-Type": "application/json" } });
}

/** Reponse binaire ; le Blob est celui de la page (jsdom), comme dans un navigateur. */
function image(): Response {
  const reponse = new Response(null, { status: 200, headers: { "Content-Type": "image/png" } });
  return Object.assign(reponse, { blob: async () => new Blob([new Uint8Array([0x89, 0x50, 0x4e, 0x47])], { type: "image/png" }) });
}

const fetchSimule = vi.fn<typeof fetch>();
const etatKeycloak = { authenticated: keycloak.authenticated, token: keycloak.token };

beforeEach(() => {
  fetchSimule.mockReset().mockImplementation(async (entree) => {
    const url = String(entree);
    if (url === `${URL_API_PAR_DEFAUT}/api/admin/annonces/en-attente`) return json([GAME_BOY]);
    if (url === `${URL_API_PAR_DEFAUT}/api/annonces/7/photos`) return json([PHOTO]);
    if (url === `${URL_API_PAR_DEFAUT}/api/annonces/7/photos/71/contenu`) return image();
    return new Response("", { status: 404 });
  });
  vi.stubGlobal("fetch", fetchSimule);
  keycloak.authenticated = true;
  keycloak.token = JETON;
  vi.spyOn(keycloak, "updateToken").mockResolvedValue(true);
  vi.spyOn(keycloak, "hasRealmRole").mockImplementation((role) => role === "ADMIN");
  Object.defineProperty(URL, "createObjectURL", { configurable: true, writable: true, value: vi.fn(() => "blob:moderation-1") });
  Object.defineProperty(URL, "revokeObjectURL", { configurable: true, writable: true, value: vi.fn() });
});

afterEach(() => {
  cleanup();
  keycloak.authenticated = etatKeycloak.authenticated;
  keycloak.token = etatKeycloak.token;
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe("Photos privées en modération (client HTTP réel)", () => {
  it("lit la liste et le contenu avec Authorization: Bearer, sans cookie, vers l'API seulement", async () => {
    render(<Admin />);
    await screen.findByRole("table");
    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: "Voir l'aperçu de Game Boy DMG-01" }));
    });

    expect(await screen.findByRole("img", { name: "Photo 1 sur 1 : Game Boy DMG-01" })).toHaveAttribute("src", "blob:moderation-1");

    const lectures = fetchSimule.mock.calls.filter(([url]) => String(url).includes("/photos"));
    expect(lectures.map(([url]) => String(url))).toEqual([
      `${URL_API_PAR_DEFAUT}/api/annonces/7/photos`,
      `${URL_API_PAR_DEFAUT}/api/annonces/7/photos/71/contenu`,
    ]);
    for (const [, init] of lectures) {
      const enTetes = init?.headers as Headers;
      expect(enTetes.get("Authorization")).toBe(`Bearer ${JETON}`);
      expect(init?.credentials).toBe("omit");
    }
    const enTetesContenu = lectures[1][1]?.headers;
    expect(enTetesContenu).toBeInstanceOf(Headers);
    expect(new Headers(enTetesContenu).get("Accept")).toBe("image/jpeg, image/png, image/webp");
    expect(keycloak.updateToken).toHaveBeenCalledWith(30);
    // Toutes les requetes visent l'API Collector ; le jeton n'apparait jamais dans la page.
    expect(fetchSimule.mock.calls.every(([url]) => String(url).startsWith(`${URL_API_PAR_DEFAUT}/api/`))).toBe(true);
    expect(document.body.innerHTML).not.toContain(JETON);
  });
});
