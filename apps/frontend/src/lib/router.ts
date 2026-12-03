import { useEffect, useState } from "react";

/**
 * Routeur minimal basé sur le hash (#/article, #/vendre…).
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

export function useRoute(): Route {
  const [route, setRoute] = useState<Route>(() => lireRoute(window.location.hash));

  useEffect(() => {
    const surChangement = () => {
      setRoute(lireRoute(window.location.hash));
      window.scrollTo(0, 0);
    };
    window.addEventListener("hashchange", surChangement);
    return () => window.removeEventListener("hashchange", surChangement);
  }, []);

  return route;
}
