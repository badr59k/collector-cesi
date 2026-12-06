// @vitest-environment jsdom

import { act, cleanup, fireEvent, render, screen, within } from "@testing-library/react";
import "@testing-library/jest-dom/vitest";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import App from "../App";
import { ErreurApi, type OptionsRequete } from "../lib/api";
import type { Annonce } from "../lib/annonces";
import { keycloak } from "../lib/keycloak";
import { Vendre } from "./Vendre";

// Client HTTP simule : le module d'annonces reel l'utilise, aucune requete reseau.
const requete = vi.hoisted(() => vi.fn<(chemin: string, options?: OptionsRequete) => Promise<unknown>>());
vi.mock("../lib/api", async (importOriginal) => {
  const original = await importOriginal<typeof import("../lib/api")>();
  return { ...original, api: { requete } };
});

const CREEE: Annonce = { id: 42, titre: "Game Boy DMG-01", description: "Console de 1989, testée.", prix: 1250.5, statut: "EN_ATTENTE" };

function champ(nom: RegExp | string) {
  return screen.getByLabelText(nom);
}

function saisir(nom: RegExp | string, valeur: string) {
  const element = champ(nom);
  fireEvent.change(element, { target: { value: valeur } });
  fireEvent.blur(element);
}

function remplir(valeurs: { titre?: string; description?: string; prix?: string } = {}) {
  saisir("Titre", valeurs.titre ?? "  Game Boy DMG-01 ");
  saisir("Description", valeurs.description ?? "Console de 1989, testée.");
  saisir("Prix de vente (€)", valeurs.prix ?? "1 250,50");
}

function boutonEnvoi() {
  return screen.getByRole("button", { name: /soumettre l'annonce|envoi en cours/i });
}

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

beforeEach(() => {
  requete.mockReset();
});

afterEach(() => {
  cleanup();
  vi.restoreAllMocks();
});

describe("Formulaire Vendre", () => {
  it("s'ouvre vide, sans valeur fictive, avec le bouton désactivé", () => {
    render(<Vendre />);

    expect(champ("Titre")).toHaveValue("");
    expect(champ("Description")).toHaveValue("");
    expect(champ("Prix de vente (€)")).toHaveValue("");
    expect(champ("Titre")).toHaveAttribute("placeholder", expect.stringMatching(/^Ex\. :/));
    expect(boutonEnvoi()).toBeDisabled();
    // Aucune erreur affichee avant que l'utilisateur ait quitte un champ.
    expect(screen.queryByText("Le titre est obligatoire.")).not.toBeInTheDocument();
  });

  it("ne propose plus de boutique, rayon, état, photos ni frais de port fictifs", () => {
    render(<Vendre />);

    expect(screen.queryByLabelText(/boutique|rayon|état|frais de port/i)).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /ajouter une photo|nouvelle boutique/i })).not.toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Bientôt disponible" })).toBeInTheDocument();
    expect(screen.queryByText(/en ligne en quelques minutes/i)).not.toBeInTheDocument();
  });

  it("signale les champs vides une fois quittés", () => {
    render(<Vendre />);
    fireEvent.blur(champ("Titre"));
    fireEvent.blur(champ("Description"));
    fireEvent.blur(champ("Prix de vente (€)"));

    expect(screen.getByText("Le titre est obligatoire.")).toBeInTheDocument();
    expect(screen.getByText("La description est obligatoire.")).toBeInTheDocument();
    expect(screen.getByText("Le prix est obligatoire.")).toBeInTheDocument();
    expect(champ("Titre")).toHaveAttribute("aria-invalid", "true");
    expect(champ("Titre")).toHaveAccessibleDescription(/le titre est obligatoire/i);
  });

  it("refuse un titre et une description trop longs", () => {
    render(<Vendre />);
    remplir({ titre: "T".repeat(121), description: "D".repeat(256) });

    expect(screen.getByText("Le titre ne doit pas dépasser 120 caractères (actuellement 121).")).toBeInTheDocument();
    expect(screen.getByText("La description ne doit pas dépasser 255 caractères (actuellement 256).")).toBeInTheDocument();
    expect(boutonEnvoi()).toBeDisabled();
  });

  it.each([
    ["0", "Le prix doit être supérieur à 0 €."],
    ["-12", "Saisis un montant positif en euros, par exemple 120 ou 79,90."],
    ["douze", "Saisis un montant positif en euros, par exemple 120 ou 79,90."],
    ["12,999", "Le prix ne peut pas avoir plus de 2 décimales."],
    ["123456789", "Le prix ne peut pas dépasser 99 999 999,99 €."],
  ])("refuse le prix « %s »", (prix, message) => {
    render(<Vendre />);
    remplir({ prix });

    expect(screen.getByText(message)).toBeInTheDocument();
    expect(boutonEnvoi()).toBeDisabled();
  });

  it("lit un prix français avec virgule et espaces", () => {
    render(<Vendre />);
    saisir("Prix de vente (€)", "1 250,50");

    expect(screen.getByTestId("prix-affiche")).toHaveTextContent("1 250,50 €");
    // Commission indicative de 5 % : 62,53 €, net estime 1 187,97 €.
    expect(screen.getByTestId("net-vendeur")).toHaveTextContent("1 187,97 €");
  });

  it("recalcule le net estimé quand le prix change", () => {
    render(<Vendre />);
    saisir("Prix de vente (€)", "200");
    expect(screen.getByTestId("net-vendeur")).toHaveTextContent("190,00 €");
  });
});

describe("Envoi de l'annonce", () => {
  it("envoie un POST authentifié avec uniquement titre, description et prix", async () => {
    requete.mockResolvedValue(CREEE);
    render(<Vendre />);
    remplir();

    await act(async () => {
      fireEvent.click(boutonEnvoi());
    });

    expect(requete).toHaveBeenCalledTimes(1);
    const [chemin, options] = requete.mock.calls[0];
    expect(chemin).toBe("/api/annonces");
    expect(options).toEqual({
      methode: "POST",
      authentifie: true,
      corps: { titre: "Game Boy DMG-01", description: "Console de 1989, testée.", prix: 1250.5 },
    });
    const corps = options?.corps as Record<string, unknown>;
    expect(Object.keys(corps).sort()).toEqual(["description", "prix", "titre"]);
    expect(corps).not.toHaveProperty("vendeurId");
    expect(corps).not.toHaveProperty("statut");
  });

  it("désactive le formulaire pendant l'envoi et empêche une double création", async () => {
    const reponse = differee<Annonce>();
    requete.mockReturnValue(reponse.promesse);
    render(<Vendre />);
    remplir();

    const bouton = boutonEnvoi();
    const formulaire = bouton.closest("form");
    act(() => {
      fireEvent.click(bouton);
      fireEvent.click(bouton);
      fireEvent.submit(formulaire as HTMLFormElement);
    });

    expect(requete).toHaveBeenCalledTimes(1);
    expect(boutonEnvoi()).toBeDisabled();
    expect(boutonEnvoi()).toHaveTextContent("Envoi en cours…");
    expect(champ("Titre")).toBeDisabled();
    expect(champ("Prix de vente (€)")).toBeDisabled();

    await act(async () => {
      reponse.resoudre(CREEE);
      await reponse.promesse;
    });
    expect(requete).toHaveBeenCalledTimes(1);
  });

  it("confirme la création EN_ATTENTE sans renvoyer vers la fiche publique", async () => {
    requete.mockResolvedValue(CREEE);
    render(<Vendre />);
    remplir();

    await act(async () => {
      fireEvent.click(boutonEnvoi());
    });

    const confirmation = screen.getByRole("status", { name: /annonce envoyée/i });
    expect(within(confirmation).getByText("n° 42")).toBeInTheDocument();
    expect(within(confirmation).getByText("EN_ATTENTE")).toBeInTheDocument();
    expect(confirmation).toHaveTextContent(/approuvée par un administrateur/);
    expect(confirmation).toHaveTextContent(/pas encore visible/);
    // La route publique /api/annonces/42 repondrait 404 avant approbation : aucun lien vers la fiche.
    expect(screen.queryByRole("link", { name: /voir/i })).not.toBeInTheDocument();
    expect(document.querySelector('a[href^="#/article"]')).toBeNull();

    // Nouvelle annonce : formulaire vide, pas de renvoi accidentel des memes donnees.
    fireEvent.click(within(confirmation).getByRole("button", { name: "Créer une autre annonce" }));
    expect(champ("Titre")).toHaveValue("");
    expect(boutonEnvoi()).toBeDisabled();
    expect(requete).toHaveBeenCalledTimes(1);
  });

  it.each([
    ["400", new ErreurApi("http", "Erreur du serveur Collector (400).", 400), /refusé l'annonce/, false],
    ["401", new ErreurApi("non-authentifie", "Connexion requise ou session expirée.", 401), /reconnecte-toi/i, true],
    ["403", new ErreurApi("interdit", "Action non autorisée pour ce compte.", 403), /droits de vendeur/, false],
    ["réseau", new ErreurApi("reseau", "Le serveur Collector est injoignable."), /impossible de confirmer/i, false],
    ["500", new ErreurApi("http", "Erreur du serveur Collector (500).", 500), /\(500\)/, false],
    ["inconnue", new TypeError("x is undefined at Vendre.tsx:12"), /erreur inattendue/i, false],
  ])("affiche l'erreur %s et permet de réessayer", async (_cas, erreur, message, reconnexion) => {
    requete.mockRejectedValueOnce(erreur).mockResolvedValueOnce(CREEE);
    render(<Vendre />);
    remplir();

    await act(async () => {
      fireEvent.click(boutonEnvoi());
    });

    const alerte = screen.getByRole("alert");
    expect(alerte).toHaveTextContent(message);
    expect(alerte).not.toHaveTextContent(/Bearer|jeton|Vendre\.tsx|undefined/);
    expect(within(alerte).queryByRole("button", { name: "Se reconnecter" }) !== null).toBe(reconnexion);
    // La saisie est conservee et l'envoi peut etre relance.
    expect(champ("Titre")).toHaveValue("  Game Boy DMG-01 ");
    expect(boutonEnvoi()).toBeEnabled();

    await act(async () => {
      fireEvent.click(boutonEnvoi());
    });

    expect(requete).toHaveBeenCalledTimes(2);
    expect(screen.getByRole("status", { name: /annonce envoyée/i })).toBeInTheDocument();
  });

  it("n'affirme pas l'échec d'une création coupée par le réseau et conserve la saisie", async () => {
    requete.mockRejectedValueOnce(new ErreurApi("reseau", "Le serveur Collector est injoignable."));
    render(<Vendre />);
    remplir();

    await act(async () => {
      fireEvent.click(boutonEnvoi());
    });

    const alerte = screen.getByRole("alert");
    expect(alerte).toHaveTextContent(
      "Impossible de confirmer l'enregistrement de ton annonce. Elle a peut-être été créée. Vérifie avant de réessayer.",
    );
    expect(alerte).not.toHaveTextContent(/n'a pas été envoyée|n'a pas été enregistrée/);
    expect(champ("Titre")).toHaveValue("  Game Boy DMG-01 ");
    expect(champ("Description")).toHaveValue("Console de 1989, testée.");
    expect(champ("Prix de vente (€)")).toHaveValue("1 250,50");
    expect(boutonEnvoi()).toBeEnabled();
    expect(screen.queryByRole("status", { name: /annonce envoyée/i })).not.toBeInTheDocument();
  });

  it("ne confirme pas une réponse au statut inattendu", async () => {
    requete.mockResolvedValueOnce({ ...CREEE, statut: "PUBLIEE" });
    render(<Vendre />);
    remplir();

    await act(async () => {
      fireEvent.click(boutonEnvoi());
    });

    expect(screen.getByRole("alert")).toHaveTextContent(/a peut-être été créée/);
    expect(screen.queryByRole("status", { name: /annonce envoyée/i })).not.toBeInTheDocument();
    expect(screen.queryByText("PUBLIEE")).not.toBeInTheDocument();
    expect(champ("Titre")).toHaveValue("  Game Boy DMG-01 ");
  });

  it("efface l'erreur dès que la saisie change", async () => {
    requete.mockRejectedValueOnce(new ErreurApi("reseau", "Le serveur Collector est injoignable."));
    render(<Vendre />);
    remplir();
    await act(async () => {
      fireEvent.click(boutonEnvoi());
    });
    expect(screen.getByRole("alert")).toBeInTheDocument();

    saisir("Titre", "Game Boy DMG-01 boîte");

    expect(screen.queryByRole("alert")).not.toBeInTheDocument();
  });
});

describe("Accès à la page Vendre", () => {
  const authentifieInitial = keycloak.authenticated;

  afterEach(() => {
    window.location.hash = "";
    keycloak.authenticated = authentifieInitial;
  });

  function ouvrirVendre(roles: string[]) {
    keycloak.authenticated = true;
    vi.spyOn(keycloak, "hasRealmRole").mockImplementation((role) => roles.includes(role));
    window.location.hash = "#/vendre";
    render(<App />);
  }

  it("refuse un acheteur connecté sans rôle vendeur", () => {
    requete.mockResolvedValue([]);
    ouvrirVendre(["BUYER"]);

    expect(screen.getByRole("heading", { name: "Accès interdit" })).toBeInTheDocument();
    expect(screen.queryByLabelText("Titre")).not.toBeInTheDocument();
  });

  it.each([["SELLER"], ["ADMIN"]])("ouvre le formulaire au rôle %s", (role) => {
    ouvrirVendre([role]);

    expect(screen.getByLabelText("Titre")).toBeInTheDocument();
    expect(requete).not.toHaveBeenCalled();
  });

  it("demande une connexion à un visiteur", () => {
    window.location.hash = "#/vendre";
    render(<App />);

    expect(screen.getByRole("heading", { name: /connexion nécessaire/i })).toBeInTheDocument();
    expect(screen.queryByLabelText("Titre")).not.toBeInTheDocument();
  });
});
