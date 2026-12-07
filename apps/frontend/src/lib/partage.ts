/**
 * Partage d'une requete en cours entre plusieurs composants (par exemple la meme photo dans le
 * bandeau et dans la grille du catalogue) : un seul appel reseau pour une meme cle.
 *
 * - Chaque abonne a son propre signal : s'il se desabonne (demontage), seule sa promesse est
 *   rejetee (AbortError). La requete commune n'est annulee que lorsque plus personne ne l'attend.
 * - Rien n'est conserve apres la reponse : ce n'est pas un cache, une lecture suivante repart
 *   du serveur.
 */

type Entree = { promesse: Promise<unknown>; controleur: AbortController; abonnes: number };

const enCours = new Map<string, Entree>();

function annulation(): DOMException {
  return new DOMException("Requête annulée.", "AbortError");
}

export function partagerRequete<T>(cle: string, lancer: (signal: AbortSignal) => Promise<T>, signal?: AbortSignal): Promise<T> {
  if (signal?.aborted) {
    return Promise.reject(annulation());
  }
  let entree = enCours.get(cle);
  if (!entree) {
    const controleur = new AbortController();
    const nouvelle: Entree = { promesse: lancer(controleur.signal), controleur, abonnes: 0 };
    const retirer = () => {
      if (enCours.get(cle) === nouvelle) enCours.delete(cle);
    };
    nouvelle.promesse.then(retirer, retirer);
    enCours.set(cle, nouvelle);
    entree = nouvelle;
  }
  const commune = entree;
  commune.abonnes++;

  return new Promise<T>((resoudre, rejeter) => {
    let termine = false;
    const terminer = () => {
      termine = true;
      commune.abonnes--;
      signal?.removeEventListener("abort", quitter);
    };
    function quitter() {
      if (termine) return;
      terminer();
      if (commune.abonnes === 0 && enCours.get(cle) === commune) {
        enCours.delete(cle);
        commune.controleur.abort();
      }
      rejeter(annulation());
    }
    signal?.addEventListener("abort", quitter, { once: true });
    (commune.promesse as Promise<T>).then(
      (valeur) => {
        if (termine) return;
        terminer();
        resoudre(valeur);
      },
      (erreur: unknown) => {
        if (termine) return;
        terminer();
        rejeter(erreur);
      },
    );
  });
}

/** Nombre de requetes partagees en cours (tests). */
export function requetesPartageesEnCours(): number {
  return enCours.size;
}
