import Keycloak from "keycloak-js";

/**
 * Client OpenID Connect de Collector.
 *
 * Keycloak gere l'authentification des utilisateurs.
 * React ne stocke et ne manipule jamais leurs mots de passe.
 */
export const keycloak = new Keycloak({
  url: "http://localhost:8084",
  realm: "collector",
  clientId: "collector-frontend",
});
