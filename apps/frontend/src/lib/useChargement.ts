import { useEffect, useRef, useState } from "react";

export type EtatChargement<T> =
  | { statut: "chargement" }
  | { statut: "succes"; donnees: T }
  | { statut: "erreur"; erreur: unknown };

const CHARGEMENT = { statut: "chargement" } as const;

/**
 * Charge une ressource et suit son etat (chargement, succes, erreur).
 *
 * - `cle` identifie la ressource : quand elle change (autre fiche), la requete precedente est
 *   annulee (AbortController) et l'etat repart de "chargement", sans afficher l'ancienne donnee.
 * - Un resultat arrive trop tard (requete annulee, composant demonte) est ignore.
 * - `reessayer` relance la meme requete.
 */
export function useChargement<T>(
  charger: (signal: AbortSignal) => Promise<T>,
  cle: string,
): { etat: EtatChargement<T>; reessayer: () => void } {
  const [essai, setEssai] = useState(0);
  const requete = `${cle}#${essai}`;
  const [resultat, setResultat] = useState<{ requete: string; etat: EtatChargement<T> } | null>(null);

  // Derniere fonction de chargement fournie : la requete ne depend que de sa cle et de l'essai.
  const chargerCourant = useRef(charger);
  useEffect(() => {
    chargerCourant.current = charger;
  });

  useEffect(() => {
    const controleur = new AbortController();
    chargerCourant.current(controleur.signal).then(
      (donnees) => {
        if (!controleur.signal.aborted) {
          setResultat({ requete, etat: { statut: "succes", donnees } });
        }
      },
      (erreur: unknown) => {
        if (!controleur.signal.aborted) {
          setResultat({ requete, etat: { statut: "erreur", erreur } });
        }
      },
    );
    return () => controleur.abort();
  }, [requete]);

  return {
    etat: resultat?.requete === requete ? resultat.etat : CHARGEMENT,
    reessayer: () => setEssai((n) => n + 1),
  };
}
