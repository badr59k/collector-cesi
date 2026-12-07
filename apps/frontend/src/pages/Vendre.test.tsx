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

  it("ne propose plus de boutique, rayon, état ni frais de port fictifs", () => {
    render(<Vendre />);

    expect(screen.queryByLabelText(/boutique|rayon|état|frais de port/i)).not.toBeInTheDocument();
    expect(screen.queryByRole("button", { name: /nouvelle boutique/i })).not.toBeInTheDocument();
    const bientot = screen.getByRole("heading", { name: "Bientôt disponible" }).closest("section") as HTMLElement;
    // Les photos sont desormais disponibles : elles ne figurent plus dans la liste a venir.
    expect(bientot).not.toHaveTextContent(/photos/i);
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

/* ---------- Photos ---------- */

describe("Photos de l'annonce", () => {
  const creerUrl = vi.fn<(objet: Blob) => string>();
  const revoquerUrl = vi.fn<(url: string) => void>();

  beforeEach(() => {
    let numero = 0;
    creerUrl.mockReset().mockImplementation(() => `blob:apercu-${++numero}`);
    revoquerUrl.mockReset();
    // jsdom ne fournit pas les URL d'objets : simulees pour suivre creation et revocation.
    Object.defineProperty(URL, "createObjectURL", { configurable: true, writable: true, value: creerUrl });
    Object.defineProperty(URL, "revokeObjectURL", { configurable: true, writable: true, value: revoquerUrl });
  });

  function image(nom: string, type = "image/png", taille = 10): File {
    return new File([new Uint8Array(taille)], nom, { type });
  }

  function choisir(...fichiers: File[]) {
    fireEvent.change(screen.getByLabelText("Photos de l'annonce"), { target: { files: fichiers } });
  }

  function reponsePhoto(id: number, ordre: number) {
    return {
      id,
      annonceId: 42,
      ordre,
      typeMime: "image/png",
      taille: 10,
      largeur: 64,
      hauteur: 48,
      contenu: `/api/annonces/42/photos/${id}/contenu`,
    };
  }

  /**
   * Reponses par "METHODE chemin", servies dans l'ordre (la derniere est reutilisee).
   * Une Error est rejetee, une Promise renvoyee telle quelle.
   */
  function servir(reponses: Record<string, unknown[]>) {
    const files = Object.fromEntries(Object.entries(reponses).map(([cle, valeurs]) => [cle, [...valeurs]]));
    requete.mockImplementation((chemin, options) => {
      const file = files[`${options?.methode ?? "GET"} ${chemin}`];
      if (!file) return Promise.reject(new Error(`Requête inattendue : ${chemin}`));
      const reponse = file.length > 1 ? file.shift() : file[0];
      if (reponse instanceof Promise) return reponse;
      return reponse instanceof Error ? Promise.reject(reponse) : Promise.resolve(reponse);
    });
  }

  const CREATION = "POST /api/annonces";
  const ENVOI_PHOTO = "POST /api/annonces/42/photos";
  const LISTE_PHOTOS = "GET /api/annonces/42/photos";

  function appels(cle: string) {
    return requete.mock.calls.filter(([chemin, options]) => `${options?.methode ?? "GET"} ${chemin}` === cle);
  }

  /** Fichier transmis dans la partie « fichier » de chaque envoi de photo. */
  function fichiersEnvoyes() {
    return appels(ENVOI_PHOTO).map(([, options]) => options?.formulaire?.get("fichier") as File);
  }

  async function soumettre() {
    await act(async () => {
      fireEvent.click(boutonEnvoi());
    });
  }

  it("affiche un aperçu de chaque photo et la retire avant l'envoi en libérant son URL", () => {
    render(<Vendre />);
    choisir(image("console.png"), image("boite.webp", "image/webp"));

    expect(screen.getByRole("img", { name: "Aperçu de la photo 1 : console.png" })).toHaveAttribute("src", "blob:apercu-1");
    expect(screen.getByRole("img", { name: "Aperçu de la photo 2 : boite.webp" })).toHaveAttribute("src", "blob:apercu-2");
    expect(screen.getByRole("img", { name: "Première photo de ton annonce" })).toHaveAttribute("src", "blob:apercu-1");
    expect(screen.getByText("2 / 5 photos")).toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Retirer console.png" }));

    expect(revoquerUrl).toHaveBeenCalledWith("blob:apercu-1");
    expect(screen.queryByRole("img", { name: /console\.png/ })).not.toBeInTheDocument();
    expect(screen.getByText("1 / 5 photos")).toBeInTheDocument();
    expect(requete).not.toHaveBeenCalled();
  });

  it("refuse les formats, tailles et photos au-delà de 5, avec un message pour chacun", () => {
    render(<Vendre />);
    choisir(
      image("anim.gif", "image/gif"),
      image("enorme.jpg", "image/jpeg", 5 * 1024 * 1024 + 1),
      ...["1", "2", "3", "4", "5", "6"].map((n) => image(`${n}.png`)),
    );

    expect(screen.getByText("« anim.gif » n'est pas une image JPEG, PNG ou WebP.")).toBeInTheDocument();
    expect(screen.getByText("« enorme.jpg » dépasse 5 Mo (5,0 Mo).")).toBeInTheDocument();
    expect(screen.getByText("5 photos maximum par annonce : 1 fichier n'a pas été ajouté.")).toBeInTheDocument();
    expect(screen.getAllByRole("img", { name: /^Aperçu de la photo/ })).toHaveLength(5);
    expect(screen.getByRole("button", { name: "Choisir des photos" })).toBeDisabled();
    // Seuls les fichiers retenus ont une URL d'apercu.
    expect(creerUrl).toHaveBeenCalledTimes(5);
  });

  it("crée l'annonce, puis envoie les photos une par une avant de confirmer", async () => {
    servir({ [CREATION]: [CREEE], [ENVOI_PHOTO]: [reponsePhoto(1, 1), reponsePhoto(2, 2)] });
    render(<Vendre />);
    remplir();
    choisir(image("console.png"), image("boite.png"));

    await soumettre();

    expect(requete.mock.calls.map(([chemin, options]) => `${options?.methode ?? "GET"} ${chemin}`)).toEqual([CREATION, ENVOI_PHOTO, ENVOI_PHOTO]);
    expect(fichiersEnvoyes().map((f) => f.size)).toEqual([10, 10]);
    expect(appels(ENVOI_PHOTO).every(([, options]) => options?.authentifie === true)).toBe(true);
    const confirmation = screen.getByRole("status", { name: /annonce envoyée/i });
    expect(within(confirmation).getByTestId("photos-confirmees")).toHaveTextContent("2 envoyées");
    expect(confirmation).not.toHaveTextContent(/pas été ajoutée/);
  });

  it("confirme une annonce sans photo comme avant", async () => {
    servir({ [CREATION]: [CREEE] });
    render(<Vendre />);
    remplir();

    await soumettre();

    expect(appels(ENVOI_PHOTO)).toHaveLength(0);
    expect(screen.getByTestId("photos-confirmees")).toHaveTextContent("Aucune");
  });

  it("upload partiel : n'annonce pas de réussite, reprend sans recréer l'annonce et sans doublon", async () => {
    const coupure = new ErreurApi("reseau", "Le serveur Collector est injoignable.");
    servir({
      [CREATION]: [CREEE],
      [ENVOI_PHOTO]: [reponsePhoto(1, 1), coupure, reponsePhoto(3, 2), reponsePhoto(4, 3)],
      // La photo coupee n'est pas sur le serveur : une seule photo enregistree.
      [LISTE_PHOTOS]: [[reponsePhoto(1, 1)]],
    });
    render(<Vendre />);
    remplir();
    choisir(image("a.png"), image("b.png", "image/png", 20), image("c.png", "image/png", 30));

    await soumettre();

    expect(screen.queryByRole("status", { name: /annonce envoyée/i })).not.toBeInTheDocument();
    expect(screen.getByRole("heading", { name: /annonce n° 42 créée/i })).toBeInTheDocument();
    expect(screen.getByTestId("photos-envoyees")).toHaveTextContent("1 sur 3");
    const alerte = screen.getByRole("alert");
    expect(alerte).toHaveTextContent("Impossible de confirmer l'envoi de la photo : elle a peut-être été ajoutée.");
    expect(alerte).toHaveTextContent(/sans créer de nouvelle annonce/);
    expect(screen.getByText("Envoi non confirmé")).toBeInTheDocument();
    // c.png n'a pas ete tentee apres la coupure.
    expect(fichiersEnvoyes().map((f) => f.size)).toEqual([10, 20]);

    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: "Reprendre l'envoi des photos" }));
    });

    expect(appels(CREATION)).toHaveLength(1);
    expect(appels(LISTE_PHOTOS)).toHaveLength(1);
    expect(appels(LISTE_PHOTOS)[0][1]).toMatchObject({ authentifie: true });
    expect(fichiersEnvoyes().map((f) => f.size)).toEqual([10, 20, 20, 30]);
    expect(screen.getByTestId("photos-confirmees")).toHaveTextContent("3 envoyées");
  });

  it("ne renvoie pas une photo coupée que le serveur a en fait enregistrée", async () => {
    servir({
      [CREATION]: [CREEE],
      [ENVOI_PHOTO]: [new ErreurApi("reseau", "Le serveur Collector est injoignable."), reponsePhoto(2, 2)],
      [LISTE_PHOTOS]: [[reponsePhoto(1, 1)]],
    });
    render(<Vendre />);
    remplir();
    choisir(image("a.png"), image("b.png", "image/png", 20));
    await soumettre();

    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: "Reprendre l'envoi des photos" }));
    });

    expect(fichiersEnvoyes().map((f) => f.size)).toEqual([10, 20]);
    expect(screen.getByTestId("photos-confirmees")).toHaveTextContent("2 envoyées");
  });

  it("ne relance rien si la vérification des photos déjà envoyées échoue", async () => {
    servir({
      [CREATION]: [CREEE],
      [ENVOI_PHOTO]: [new ErreurApi("reseau", "Le serveur Collector est injoignable.")],
      [LISTE_PHOTOS]: [new ErreurApi("reseau", "Le serveur Collector est injoignable.")],
    });
    render(<Vendre />);
    remplir();
    choisir(image("a.png"));
    await soumettre();

    await act(async () => {
      fireEvent.click(screen.getByRole("button", { name: "Reprendre l'envoi des photos" }));
    });

    expect(appels(ENVOI_PHOTO)).toHaveLength(1);
    expect(screen.getByRole("alert")).toHaveTextContent(/Vérification des photos déjà envoyées impossible/);
    expect(screen.getByRole("button", { name: "Reprendre l'envoi des photos" })).toBeEnabled();
  });

  it("403 sur une photo : explique le refus et termine honnêtement sans les photos", async () => {
    servir({ [CREATION]: [CREEE], [ENVOI_PHOTO]: [new ErreurApi("interdit", "Action non autorisée pour ce compte.", 403)] });
    render(<Vendre />);
    remplir();
    choisir(image("a.png"));

    await soumettre();

    expect(screen.getByRole("alert")).toHaveTextContent(/droits de vendeur/);
    expect(screen.queryByRole("button", { name: "Se reconnecter" })).not.toBeInTheDocument();
    fireEvent.click(screen.getByRole("button", { name: "Terminer sans les photos restantes" }));

    const confirmation = screen.getByRole("status", { name: /annonce envoyée/i });
    expect(within(confirmation).getByTestId("photos-confirmees")).toHaveTextContent("Aucune");
    expect(confirmation).toHaveTextContent("1 photo n'a pas été ajoutée.");
  });

  it("401 sur une photo : propose de se reconnecter", async () => {
    servir({ [CREATION]: [CREEE], [ENVOI_PHOTO]: [new ErreurApi("non-authentifie", "Connexion requise ou session expirée.", 401)] });
    render(<Vendre />);
    remplir();
    choisir(image("a.png"));

    await soumettre();

    expect(within(screen.getByRole("alert")).getByRole("button", { name: "Se reconnecter" })).toBeInTheDocument();
  });

  it("un fichier refusé par le serveur n'empêche pas les suivants ; il peut être retiré", async () => {
    servir({
      [CREATION]: [CREEE],
      [ENVOI_PHOTO]: [new ErreurApi("http", "Erreur du serveur Collector (415).", 415), reponsePhoto(2, 1)],
    });
    render(<Vendre />);
    remplir();
    choisir(image("faux.png"), image("vraie.png", "image/png", 20));

    await soumettre();

    expect(fichiersEnvoyes().map((f) => f.size)).toEqual([10, 20]);
    expect(screen.getByRole("alert")).toHaveTextContent(/refusées par le serveur/);
    expect(screen.getByText("Photo refusée : seuls les formats JPEG, PNG et WebP sont acceptés.")).toBeInTheDocument();
    expect(screen.queryByRole("button", { name: "Reprendre l'envoi des photos" })).not.toBeInTheDocument();

    fireEvent.click(screen.getByRole("button", { name: "Retirer faux.png" }));
    expect(revoquerUrl).toHaveBeenCalledWith("blob:apercu-1");
    fireEvent.click(screen.getByRole("button", { name: "Terminer" }));

    const confirmation = screen.getByRole("status", { name: /annonce envoyée/i });
    expect(within(confirmation).getByTestId("photos-confirmees")).toHaveTextContent("1 envoyée");
    expect(confirmation).not.toHaveTextContent(/pas été ajoutée/);
  });

  it("empêche les doubles clics et les envois concurrents pendant l'upload", async () => {
    const envoi = differee<unknown>();
    servir({ [CREATION]: [CREEE], [ENVOI_PHOTO]: [envoi.promesse, reponsePhoto(2, 2)] });
    render(<Vendre />);
    remplir();
    choisir(image("a.png"), image("b.png"));

    await act(async () => {
      fireEvent.click(boutonEnvoi());
      fireEvent.click(boutonEnvoi());
    });

    // Annonce creee une fois ; seconde photo en attente de la premiere.
    expect(appels(CREATION)).toHaveLength(1);
    expect(appels(ENVOI_PHOTO)).toHaveLength(1);
    expect(screen.getByText("Envoi de la photo 1 sur 2…")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Terminer sans les photos restantes" })).toBeDisabled();
    expect(screen.queryByRole("button", { name: "Retirer b.png" })).toBeDisabled();

    await act(async () => {
      envoi.resoudre(reponsePhoto(1, 1));
      await envoi.promesse;
    });

    expect(appels(ENVOI_PHOTO)).toHaveLength(2);
    expect(screen.getByTestId("photos-confirmees")).toHaveTextContent("2 envoyées");
  });

  it("libère toutes les URL d'aperçu au démontage et pour une nouvelle annonce", async () => {
    servir({ [CREATION]: [CREEE], [ENVOI_PHOTO]: [reponsePhoto(1, 1)] });
    const { unmount } = render(<Vendre />);
    remplir();
    choisir(image("a.png"));
    await soumettre();

    fireEvent.click(screen.getByRole("button", { name: "Créer une autre annonce" }));
    expect(revoquerUrl).toHaveBeenCalledWith("blob:apercu-1");
    expect(screen.getByText("0 / 5 photos")).toBeInTheDocument();

    choisir(image("b.png"), image("c.png"));
    unmount();

    expect(revoquerUrl.mock.calls.map(([url]) => url).sort()).toEqual(["blob:apercu-1", "blob:apercu-2", "blob:apercu-3"]);
  });
});
