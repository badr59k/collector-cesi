// @vitest-environment jsdom

import { act, cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import "@testing-library/jest-dom/vitest";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { ErreurApi, type OptionsRequete } from "../lib/api";
import { GaleriePhotos, PremierePhoto } from "./Galerie";

// Client HTTP simule : le module photos reel l'utilise, aucune requete reseau.
const requete = vi.hoisted(() => vi.fn<(chemin: string, options?: OptionsRequete) => Promise<unknown>>());
vi.mock("../lib/api", async (importOriginal) => {
  const original = await importOriginal<typeof import("../lib/api")>();
  return { ...original, api: { requete } };
});

const creerUrl = vi.fn<(objet: Blob) => string>();
const revoquerUrl = vi.fn<(url: string) => void>();

function photo(id: number, ordre: number, annonceId = 7) {
  return { id, annonceId, ordre, typeMime: "image/png", taille: 4, largeur: 64, hauteur: 48, contenu: `/api/annonces/${annonceId}/photos/${id}/contenu` };
}

const PNG = () => new Blob([new Uint8Array([0x89, 0x50, 0x4e, 0x47])], { type: "image/png" });

function differee<T>() {
  let resoudre: (valeur: T) => void = () => undefined;
  const promesse = new Promise<T>((ok) => {
    resoudre = ok;
  });
  return { promesse, resoudre };
}

/** Reponses par chemin ; une Error est rejetee, une Promise renvoyee telle quelle. 404 sinon. */
function servir(reponses: Record<string, unknown>) {
  requete.mockImplementation((chemin) => {
    if (!(chemin in reponses)) return Promise.reject(new ErreurApi("http", "Erreur du serveur Collector (404).", 404));
    const reponse = reponses[chemin];
    if (reponse instanceof Promise) return reponse;
    return reponse instanceof Error ? Promise.reject(reponse) : Promise.resolve(reponse);
  });
}

/** Trois photos de l'annonce 7, servies avec leur contenu. */
function servirTroisPhotos(autres: Record<string, unknown> = {}) {
  servir({
    "/api/annonces/7/photos": [photo(73, 3), photo(71, 1), photo(72, 2)],
    "/api/annonces/7/photos/71/contenu": PNG(),
    "/api/annonces/7/photos/72/contenu": PNG(),
    "/api/annonces/7/photos/73/contenu": PNG(),
    ...autres,
  });
}

function appels(chemin: string) {
  return requete.mock.calls.filter(([c]) => c === chemin);
}

/** URL locale de chaque photo, dans l'ordre de creation (une par photo). */
function urlDe(photoId: number): string {
  const index = requete.mock.calls
    .filter(([c]) => c.endsWith("/contenu"))
    .findIndex(([c]) => c.endsWith(`/${photoId}/contenu`));
  return `blob:test-${index + 1}`;
}

function principale() {
  return within(screen.getByRole("figure")).getByRole("img");
}

beforeEach(() => {
  requete.mockReset();
  let numero = 0;
  creerUrl.mockReset().mockImplementation(() => `blob:test-${++numero}`);
  revoquerUrl.mockReset();
  // jsdom ne fournit pas les URL d'objets : simulees pour suivre creation et revocation.
  Object.defineProperty(URL, "createObjectURL", { configurable: true, writable: true, value: creerUrl });
  Object.defineProperty(URL, "revokeObjectURL", { configurable: true, writable: true, value: revoquerUrl });
});

afterEach(() => {
  cleanup();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe("Galerie de la fiche", () => {
  it("affiche la première photo en grand, lue sans jeton, puis navigue avec les boutons", async () => {
    servirTroisPhotos();
    render(<GaleriePhotos annonceId={7} titre="Game Boy DMG-01" />);

    expect(await screen.findByRole("img", { name: "Photo 1 sur 3 : Game Boy DMG-01" })).toBeInTheDocument();
    expect(requete.mock.calls.every(([, options]) => options?.authentifie === false)).toBe(true);
    expect(principale()).toHaveAttribute("src", urlDe(71));
    expect(screen.getByRole("button", { name: "Afficher la photo 1 sur 3" })).toHaveAttribute("aria-current", "true");

    fireEvent.click(screen.getByRole("button", { name: "Photo suivante" }));
    expect(principale()).toHaveAccessibleName("Photo 2 sur 3 : Game Boy DMG-01");
    expect(principale()).toHaveAttribute("src", urlDe(72));
    expect(screen.getByText("Photo 2 sur 3")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Afficher la photo 2 sur 3" })).toHaveAttribute("aria-current", "true");
    expect(screen.getByRole("button", { name: "Afficher la photo 1 sur 3" })).not.toHaveAttribute("aria-current");

    // Boucle : avant la premiere photo vient la derniere.
    fireEvent.click(screen.getByRole("button", { name: "Photo précédente" }));
    fireEvent.click(screen.getByRole("button", { name: "Photo précédente" }));
    expect(principale()).toHaveAccessibleName("Photo 3 sur 3 : Game Boy DMG-01");
  });

  it("lit chaque photo une seule fois, pour la grande image et sa miniature", async () => {
    servirTroisPhotos();
    render(<GaleriePhotos annonceId={7} titre="Game Boy DMG-01" />);
    await screen.findByRole("img", { name: "Photo 1 sur 3 : Game Boy DMG-01" });

    fireEvent.click(screen.getByRole("button", { name: "Afficher la photo 3 sur 3" }));

    expect(principale()).toHaveAccessibleName("Photo 3 sur 3 : Game Boy DMG-01");
    expect(appels("/api/annonces/7/photos")).toHaveLength(1);
    for (const id of [71, 72, 73]) {
      expect(appels(`/api/annonces/7/photos/${id}/contenu`)).toHaveLength(1);
    }
    expect(creerUrl).toHaveBeenCalledTimes(3);
  });

  it("se pilote au clavier : flèches, Début et Fin", async () => {
    servirTroisPhotos();
    render(<GaleriePhotos annonceId={7} titre="Game Boy DMG-01" />);
    await screen.findByRole("img", { name: "Photo 1 sur 3 : Game Boy DMG-01" });
    const miniature = screen.getByRole("button", { name: "Afficher la photo 1 sur 3" });
    miniature.focus();

    fireEvent.keyDown(miniature, { key: "ArrowRight" });
    expect(principale()).toHaveAccessibleName("Photo 2 sur 3 : Game Boy DMG-01");
    fireEvent.keyDown(miniature, { key: "End" });
    expect(principale()).toHaveAccessibleName("Photo 3 sur 3 : Game Boy DMG-01");
    fireEvent.keyDown(miniature, { key: "ArrowRight" });
    expect(principale()).toHaveAccessibleName("Photo 1 sur 3 : Game Boy DMG-01");
    fireEvent.keyDown(miniature, { key: "ArrowLeft" });
    expect(principale()).toHaveAccessibleName("Photo 3 sur 3 : Game Boy DMG-01");
    fireEvent.keyDown(miniature, { key: "Home" });
    expect(principale()).toHaveAccessibleName("Photo 1 sur 3 : Game Boy DMG-01");
  });

  it("n'affiche aucune navigation pour une seule photo", async () => {
    servir({ "/api/annonces/7/photos": [photo(71, 1)], "/api/annonces/7/photos/71/contenu": PNG() });
    render(<GaleriePhotos annonceId={7} titre="Game Boy DMG-01" />);

    const image = await screen.findByRole("img", { name: "Photo 1 sur 1 : Game Boy DMG-01" });
    fireEvent.keyDown(image, { key: "ArrowRight" });

    expect(screen.queryByRole("button")).not.toBeInTheDocument();
    expect(screen.queryByText(/sur 1$/)).not.toBeInTheDocument();
    expect(principale()).toHaveAccessibleName("Photo 1 sur 1 : Game Boy DMG-01");
  });

  it("présente une annonce sans photo avec une image de remplacement", async () => {
    servir({ "/api/annonces/7/photos": [] });
    render(<GaleriePhotos annonceId={7} titre="Game Boy DMG-01" />);

    expect(await screen.findByText("Aucune photo pour cette annonce.")).toBeInTheDocument();
    expect(screen.getByText("Sans photo")).toBeInTheDocument();
    expect(screen.queryByRole("img")).not.toBeInTheDocument();
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
  });

  it("affiche le chargement puis permet de recharger après une erreur", async () => {
    const liste = differee<unknown>();
    servir({ "/api/annonces/7/photos": liste.promesse });
    render(<GaleriePhotos annonceId={7} titre="Game Boy DMG-01" />);

    expect(screen.getByText("Chargement des photos…")).toBeInTheDocument();
    expect(screen.getByRole("region", { name: "Photos de l'annonce" })).toHaveAttribute("aria-busy", "true");

    servir({ "/api/annonces/7/photos": new ErreurApi("http", "Erreur du serveur Collector (503).", 503) });
    await act(async () => {
      liste.resoudre(Promise.reject(new ErreurApi("http", "Erreur du serveur Collector (503).", 503)));
    });
    expect(await screen.findByText("Le stockage des photos est momentanément indisponible. Réessaie dans quelques instants.")).toBeInTheDocument();
    expect(screen.getByText("Photos indisponibles")).toBeInTheDocument();

    servir({ "/api/annonces/7/photos": [photo(71, 1)], "/api/annonces/7/photos/71/contenu": PNG() });
    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: "Recharger les photos" }));
    });
    expect(await screen.findByRole("img", { name: "Photo 1 sur 1 : Game Boy DMG-01" })).toBeInTheDocument();
  });

  it("remplace une image illisible ou d'un type inattendu sans bloquer les autres", async () => {
    servirTroisPhotos({
      "/api/annonces/7/photos/71/contenu": new Blob(["<script>"], { type: "text/html" }),
      "/api/annonces/7/photos/72/contenu": new ErreurApi("reseau", "Le serveur Collector est injoignable."),
    });
    render(<GaleriePhotos annonceId={7} titre="Game Boy DMG-01" />);

    expect(await screen.findByText("Photo indisponible")).toBeInTheDocument();
    expect(screen.queryByRole("img", { name: "Photo 1 sur 3 : Game Boy DMG-01" })).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Afficher la photo 3 sur 3" }));
    expect(principale()).toHaveAccessibleName("Photo 3 sur 3 : Game Boy DMG-01");
    // Seule l'image valide a recu une URL locale.
    expect(creerUrl).toHaveBeenCalledTimes(1);
  });

  it("refuse une liste de photos inattendue", async () => {
    servir({ "/api/annonces/7/photos": [{ ...photo(71, 1), contenu: "https://minio.example/annonces/7/a.png" }] });
    render(<GaleriePhotos annonceId={7} titre="Game Boy DMG-01" />);

    expect(await screen.findByText("Réponse inattendue du serveur Collector.")).toBeInTheDocument();
    expect(appels("/api/annonces/7/photos/71/contenu")).toHaveLength(0);
  });

  it("repart de la première photo et libère les URL quand l'annonce change", async () => {
    servirTroisPhotos({ "/api/annonces/8/photos": [photo(81, 1, 8)], "/api/annonces/8/photos/81/contenu": PNG() });
    const { rerender } = render(<GaleriePhotos annonceId={7} titre="Game Boy DMG-01" />);
    await screen.findByRole("img", { name: "Photo 1 sur 3 : Game Boy DMG-01" });
    fireEvent.click(screen.getByRole("button", { name: "Photo suivante" }));

    rerender(<GaleriePhotos annonceId={8} titre="Vinyle Homework" />);

    expect(await screen.findByRole("img", { name: "Photo 1 sur 1 : Vinyle Homework" })).toBeInTheDocument();
    expect(revoquerUrl.mock.calls.map(([url]) => url).sort()).toEqual(["blob:test-1", "blob:test-2", "blob:test-3"]);
  });

  it("libère toutes les URL au démontage et ignore une image arrivée trop tard", async () => {
    const tardive = differee<unknown>();
    servirTroisPhotos({ "/api/annonces/7/photos/73/contenu": tardive.promesse });
    const { unmount } = render(<GaleriePhotos annonceId={7} titre="Game Boy DMG-01" />);
    await screen.findByRole("img", { name: "Photo 1 sur 3 : Game Boy DMG-01" });

    unmount();

    expect(revoquerUrl).toHaveBeenCalledTimes(2);
    expect(appels("/api/annonces/7/photos/73/contenu")[0][1]?.signal?.aborted).toBe(true);
    await act(async () => {
      tardive.resoudre(PNG());
      await tardive.promesse;
    });
    expect(creerUrl).toHaveBeenCalledTimes(2);
  });

  it("lit les photos privées avec le jeton quand elle est authentifiée", async () => {
    servir({ "/api/annonces/7/photos": [photo(71, 1)], "/api/annonces/7/photos/71/contenu": PNG() });
    render(<GaleriePhotos annonceId={7} titre="Game Boy DMG-01" authentifie etiquette="Photos de « Game Boy DMG-01 »" />);

    expect(await screen.findByRole("img", { name: "Photo 1 sur 1 : Game Boy DMG-01" })).toBeInTheDocument();
    expect(screen.getByRole("region", { name: "Photos de « Game Boy DMG-01 »" })).toBeInTheDocument();
    expect(requete).toHaveBeenCalledWith("/api/annonces/7/photos", expect.objectContaining({ authentifie: true }));
    expect(requete).toHaveBeenCalledWith("/api/annonces/7/photos/71/contenu", expect.objectContaining({ authentifie: true, reponse: "blob" }));
  });
});

describe("Première photo du catalogue", () => {
  it("affiche la photo de plus petite position, sans jeton et sans déformation", async () => {
    servir({ "/api/annonces/7/photos": [photo(72, 2), photo(71, 1)], "/api/annonces/7/photos/71/contenu": PNG() });
    const { container } = render(<PremierePhoto annonceId={7} alt="Photo de Game Boy" />);

    const image = await screen.findByRole("img", { name: "Photo de Game Boy" });
    expect(image).toHaveAttribute("src", "blob:test-1");
    expect(image).toHaveStyle({ objectFit: "cover" });
    expect(container.querySelector(".cadre-photo")).toHaveStyle({ aspectRatio: "4 / 3" });
    expect(appels("/api/annonces/7/photos/72/contenu")).toHaveLength(0);
    expect(requete.mock.calls.every(([, options]) => options?.authentifie === false)).toBe(true);
  });

  it.each([
    ["sans photo", [], "Sans photo"],
    ["en erreur", new ErreurApi("http", "Erreur du serveur Collector (404).", 404), "Photo indisponible"],
  ])("affiche une image de remplacement %s", async (_cas, reponse, libelle) => {
    servir({ "/api/annonces/7/photos": reponse });
    render(<PremierePhoto annonceId={7} alt="Photo de Game Boy" />);

    expect(await screen.findByText(libelle)).toBeInTheDocument();
    expect(screen.queryByRole("img")).not.toBeInTheDocument();
  });

  it("partage les lectures de deux affichages de la même annonce", async () => {
    servir({ "/api/annonces/7/photos": [photo(71, 1)], "/api/annonces/7/photos/71/contenu": PNG() });
    render(
      <>
        <PremierePhoto annonceId={7} alt="Bandeau" />
        <PremierePhoto annonceId={7} alt="Carte" />
      </>,
    );

    expect(await screen.findByRole("img", { name: "Bandeau" })).toBeInTheDocument();
    expect(await screen.findByRole("img", { name: "Carte" })).toBeInTheDocument();
    expect(appels("/api/annonces/7/photos")).toHaveLength(1);
    expect(appels("/api/annonces/7/photos/71/contenu")).toHaveLength(1);
    // Chaque affichage a sa propre URL locale, revoquee independamment.
    expect(creerUrl).toHaveBeenCalledTimes(2);
  });

  it("attend l'approche de l'écran avant de lire les photos d'une carte", async () => {
    const observes: Array<(entrees: Array<{ isIntersecting: boolean }>) => void> = [];
    const deconnecter = vi.fn();
    vi.stubGlobal(
      "IntersectionObserver",
      class {
        constructor(rappel: (entrees: Array<{ isIntersecting: boolean }>) => void) {
          observes.push(rappel);
        }
        observe() {}
        disconnect() {
          deconnecter();
        }
      },
    );
    servir({ "/api/annonces/7/photos": [photo(71, 1)], "/api/annonces/7/photos/71/contenu": PNG() });
    render(<PremierePhoto annonceId={7} alt="Carte" differer />);

    expect(requete).not.toHaveBeenCalled();
    await act(async () => {
      observes[0]([{ isIntersecting: true }]);
    });

    expect(await screen.findByRole("img", { name: "Carte" })).toBeInTheDocument();
    expect(deconnecter).toHaveBeenCalled();
    expect(appels("/api/annonces/7/photos")).toHaveLength(1);
  });
});
