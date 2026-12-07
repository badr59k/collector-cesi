import { describe, expect, it, vi } from "vitest";
import { partagerRequete, requetesPartageesEnCours } from "./partage";

function differee<T>() {
  let resoudre: (valeur: T) => void = () => undefined;
  let rejeter: (erreur: unknown) => void = () => undefined;
  const promesse = new Promise<T>((ok, ko) => {
    resoudre = ok;
    rejeter = ko;
  });
  return { promesse, resoudre, rejeter };
}

describe("partagerRequete", () => {
  it("ne lance qu'une requête pour deux lectures simultanées de la même clé", async () => {
    const reponse = differee<string>();
    const lancer = vi.fn(() => reponse.promesse);

    const a = partagerRequete("photo:7/1", lancer);
    const b = partagerRequete("photo:7/1", lancer);
    reponse.resoudre("contenu");

    await expect(Promise.all([a, b])).resolves.toEqual(["contenu", "contenu"]);
    expect(lancer).toHaveBeenCalledTimes(1);
  });

  it("ne conserve rien après la réponse : une lecture suivante repart du serveur", async () => {
    const lancer = vi.fn().mockResolvedValueOnce("v1").mockResolvedValueOnce("v2");

    await expect(partagerRequete("photos:7", lancer)).resolves.toBe("v1");
    await expect(partagerRequete("photos:7", lancer)).resolves.toBe("v2");
    expect(requetesPartageesEnCours()).toBe(0);
  });

  it("garde des clés différentes séparées", async () => {
    const lancer = vi.fn((signal: AbortSignal) => Promise.resolve(signal.aborted));

    await Promise.all([partagerRequete("photo:7/1", lancer), partagerRequete("photo:7/2", lancer)]);
    expect(lancer).toHaveBeenCalledTimes(2);
  });

  it("un abonné qui part n'annule pas la requête des autres", async () => {
    const reponse = differee<string>();
    let signalCommun: AbortSignal | undefined;
    const lancer = (signal: AbortSignal) => {
      signalCommun = signal;
      return reponse.promesse;
    };
    const depart = new AbortController();

    const parti = partagerRequete("photo:7/1", lancer, depart.signal);
    const reste = partagerRequete("photo:7/1", lancer);
    depart.abort();

    await expect(parti).rejects.toMatchObject({ name: "AbortError" });
    expect(signalCommun?.aborted).toBe(false);
    reponse.resoudre("contenu");
    await expect(reste).resolves.toBe("contenu");
  });

  it("annule la requête commune quand plus personne ne l'attend", async () => {
    let signalCommun: AbortSignal | undefined;
    const lancer = (signal: AbortSignal) => {
      signalCommun = signal;
      return new Promise<string>(() => undefined);
    };
    const premier = new AbortController();
    const second = new AbortController();

    const a = partagerRequete("photo:7/9", lancer, premier.signal);
    const b = partagerRequete("photo:7/9", lancer, second.signal);
    premier.abort();
    second.abort();

    await expect(a).rejects.toMatchObject({ name: "AbortError" });
    await expect(b).rejects.toMatchObject({ name: "AbortError" });
    expect(signalCommun?.aborted).toBe(true);
    expect(requetesPartageesEnCours()).toBe(0);
  });

  it("transmet l'erreur à chaque abonné", async () => {
    const erreur = new Error("404");
    const lancer = vi.fn(() => Promise.reject(erreur));

    await expect(Promise.allSettled([partagerRequete("photos:8", lancer), partagerRequete("photos:8", lancer)])).resolves.toEqual([
      { status: "rejected", reason: erreur },
      { status: "rejected", reason: erreur },
    ]);
    expect(lancer).toHaveBeenCalledTimes(1);
  });

  it("refuse immédiatement un signal déjà annulé, sans requête", async () => {
    const lancer = vi.fn(() => Promise.resolve("x"));
    const annule = new AbortController();
    annule.abort();

    await expect(partagerRequete("photo:7/1", lancer, annule.signal)).rejects.toMatchObject({ name: "AbortError" });
    expect(lancer).not.toHaveBeenCalled();
  });
});
