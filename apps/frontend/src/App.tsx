import { useEffect, type ComponentType } from "react";
import { useRoute, type Route } from "./lib/router";
import { keycloak } from "./lib/keycloak";
import { Accueil } from "./pages/Accueil";
import { Admin } from "./pages/Admin";
import { ArticlePage } from "./pages/Article";
import { Connexion } from "./pages/Connexion";
import { Espace } from "./pages/Espace";
import { Messagerie } from "./pages/Messagerie";
import { Paiement } from "./pages/Paiement";
import { Preferences } from "./pages/Preferences";
import { Vendre } from "./pages/Vendre";

const PAGES: Record<Route, ComponentType> = {
  accueil: Accueil,
  article: ArticlePage,
  paiement: Paiement,
  espace: Espace,
  messagerie: Messagerie,
  preferences: Preferences,
  vendre: Vendre,
  admin: Admin,
  connexion: Connexion,
};

const TITRES: Record<Route, string> = {
  accueil: "Catalogue",
  article: "Boba Fett Kenner 1979",
  paiement: "Paiement",
  espace: "Mon espace",
  messagerie: "Messagerie",
  preferences: "Intérêts et alertes",
  vendre: "Mettre en vente",
  admin: "Back-office",
  connexion: "Connexion",
};

// Pages nécessitant une authentification.
const PAGES_PRIVEES: Route[] = [
  "espace",
  "messagerie",
  "preferences",
  "paiement",
  "vendre",
  "admin",
];

function App() {
  const route = useRoute();
  const PageCourante = PAGES[route];

  useEffect(() => {
    document.title = `${TITRES[route]} · Collector.shop`;
  }, [route]);

  // Vérifie si l'utilisateur est connecté à Keycloak.
  const estConnecte = keycloak.authenticated === true;

  // Récupère les rôles attribués à l'utilisateur.
  const peutVendre =
    keycloak.hasRealmRole("SELLER") || keycloak.hasRealmRole("ADMIN");

  const estAdmin = keycloak.hasRealmRole("ADMIN");

  // Vérifie si la page nécessite une connexion.
  const connexionNecessaire = PAGES_PRIVEES.includes(route) && !estConnecte;

  // Vérifie si l'utilisateur possède les autorisations requises.
  const accesInterdit =
    estConnecte &&
    ((route === "vendre" && !peutVendre) || (route === "admin" && !estAdmin));

  // Refuse l'accès lorsque les conditions ne sont pas remplies.
  const accesRefuse = connexionNecessaire || accesInterdit;

  return (
    <>
      <a className="skip-link" href="#contenu">
        Aller au contenu principal
      </a>

      {accesRefuse ? (
        <main id="contenu" className="wrap stack" style={{ padding: 48 }}>
          <h1>{accesInterdit ? "Accès interdit" : "Connexion nécessaire"}</h1>

          <p>
            {accesInterdit
              ? "Ton compte ne possède pas les autorisations nécessaires pour accéder à cette page."
              : "Tu dois être connecté pour accéder à cette page Collector."}
          </p>

          {/* Propose la connexion uniquement aux visiteurs déconnectés. */}
          {!estConnecte && (
            <button
              type="button"
              className="btn"
              onClick={() => {
                void keycloak.login({
                  redirectUri: `${window.location.origin}${window.location.pathname}#/${route}`,
                });
              }}
            >
              Se connecter
            </button>
          )}

          {/* Permet de revenir au catalogue en cas d'accès interdit. */}
          {accesInterdit && (
            <a href="#/" className="btn">
              Retour au catalogue
            </a>
          )}
        </main>
      ) : (
        <PageCourante />
      )}
    </>
  );
}

export default App;
