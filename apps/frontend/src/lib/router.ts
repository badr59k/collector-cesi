import { useEffect, useRef, useState } from "react";

/**
 * Routeur minimal basé sur le hash (#/article/12, #/vendre…).
 * Aucune dépendance, et Nginx n'a pas besoin de règle de réécriture :
 * le serveur ne voit jamais la partie après le #.
 */

export const ROUTES = [
  "accueil",
  "article",
  "paiement",
  "espace",
  "messagerie",
  "preferences",
  "vendre",
  "admin",
  "connexion",
] as const;

export type Route = (typeof ROUTES)[number];

export function lireRoute(hash: string): Route {
  const nom = hash.replace(/^#\/?/, "").split(/[/?]/)[0];
  return (ROUTES as readonly string[]).includes(nom) ? (nom as Route) : "accueil";
}

export function lien(route: Route): string {
  return route === "accueil" ? "#/" : `#/${route}`;
}

/**
 * Identifiant d'annonce lu dans #/article/{id}. Entier strictement positif, exactement
 * representable en JavaScript (les identifiants viennent de PostgreSQL). Null sinon.
 */
export function lireIdArticle(hash: string): number | null {
  const correspondance = /^#\/?article\/([1-9][0-9]*)\/?$/.exec(hash);
  if (!correspondance) {
    return null;
  }
  const id = Number(correspondance[1]);
  return Number.isSafeInteger(id) ? id : null;
}

/** Lien vers la fiche d'une annonce : #/article/{id}. */
export function lienArticle(id: number): string {
  return `#/article/${id}`;
}

/** Hash courant, mis a jour a chaque navigation (liens, bouton retour, saisie d'URL). */
function useHash(): string {
  const [hash, setHash] = useState(() => window.location.hash);

  useEffect(() => {
    const surChangement = () => setHash(window.location.hash);
    window.addEventListener("hashchange", surChangement);
    return () => window.removeEventListener("hashchange", surChangement);
  }, []);

  return hash;
}

export function useRoute(): Route {
  const hash = useHash();
  const route = lireRoute(hash);

  // Chaque navigation (y compris d'une fiche a une autre) repart du haut de la page ;
  // pas au premier affichage, pour respecter un acces direct.
  const hashPrecedent = useRef(hash);
  useEffect(() => {
    if (hashPrecedent.current !== hash) {
      hashPrecedent.current = hash;
      window.scrollTo(0, 0);
    }
  }, [hash]);

  return route;
}

/** Identifiant de la fiche affichee ; change sans recharger la page quand le hash change. */
export function useIdArticle(): number | null {
  return lireIdArticle(useHash());
}
