import { describe, expect, it } from "vitest";
import { calculerCommission, controlerAnnonce, detecterCoordonnees, formaterPrix, lireMontant } from "./regles";
import { lireRoute } from "./router";

describe("calculerCommission", () => {
  it("prélève 5 % et arrondit au centime", () => {
    expect(calculerCommission(120)).toEqual({ commission: 6, net: 114 });
    expect(calculerCommission(75)).toEqual({ commission: 3.75, net: 71.25 });
    expect(calculerCommission(19.99)).toEqual({ commission: 1, net: 18.99 });
  });

  it("renvoie zéro pour un prix nul", () => {
    expect(calculerCommission(0)).toEqual({ commission: 0, net: 0 });
  });
});

describe("lireMontant", () => {
  it("accepte la virgule française et les espaces", () => {
    expect(lireMontant("9,90")).toBe(9.9);
    expect(lireMontant("1 150")).toBe(1150);
  });

  it("refuse les saisies invalides ou négatives", () => {
    expect(lireMontant("abc")).toBe(0);
    expect(lireMontant("-12")).toBe(0);
    expect(lireMontant("")).toBe(0);
  });
});

describe("formaterPrix", () => {
  it("formate en euros à la française", () => {
    expect(formaterPrix(1150)).toBe("1 150,00 €");
    expect(formaterPrix(8.9)).toBe("8,90 €");
  });
});

describe("detecterCoordonnees", () => {
  it.each([
    ["écris-moi sur jean.dupont@gmail.com", "email"],
    ["jean.dupont (at) gmail.com", "email"],
    ["appelle au 06 12 34 56 78", "telephone"],
    ["mon num : 0612345678", "telephone"],
    ["+33 6 12 34 56 78", "telephone"],
    ["je préfère un virement direct", "paiement-externe"],
    ["paye-moi par PayPal", "paiement-externe"],
  ])("bloque « %s »", (texte, attendu) => {
    expect(detecterCoordonnees(texte)).toBe(attendu);
  });

  it.each(["La cape est d'origine ?", "Je l'achète 420 €", "Envoi sous 3 jours, colis de 2 kg", "Boîte de 1979"])(
    "laisse passer « %s »",
    (texte) => {
      expect(detecterCoordonnees(texte)).toBeNull();
    },
  );
});

describe("controlerAnnonce", () => {
  const annonceValide = {
    photos: 3,
    description: "x".repeat(150),
    prix: 120,
    fourchetteMarche: [80, 160] as [number, number],
  };

  it("valide une annonce conforme", () => {
    expect(controlerAnnonce(annonceValide).every((c) => c.ok)).toBe(true);
  });

  it("signale les photos manquantes, une description courte et un prix hors marché", () => {
    const resultats = controlerAnnonce({ ...annonceValide, photos: 1, description: "trop court", prix: 900 });
    const echecs = resultats.filter((c) => !c.ok).map((c) => c.libelle);
    expect(echecs).toEqual([
      "Au moins 3 photos (1)",
      "Description de 150 caractères minimum",
      "Prix cohérent avec le marché (80 – 160 €)",
    ]);
  });

  it("refuse une description contenant un numéro de téléphone", () => {
    const resultats = controlerAnnonce({ ...annonceValide, description: `${"x".repeat(150)} 06 12 34 56 78` });
    expect(resultats.find((c) => c.libelle === "Aucune coordonnée personnelle")?.ok).toBe(false);
  });
});

describe("lireRoute", () => {
  it("lit la page depuis le hash", () => {
    expect(lireRoute("#/vendre")).toBe("vendre");
    expect(lireRoute("#/article?id=3")).toBe("article");
  });

  it("retombe sur l'accueil sinon", () => {
    expect(lireRoute("")).toBe("accueil");
    expect(lireRoute("#/inconnue")).toBe("accueil");
  });
});
