import { useEffect, type ComponentType } from "react";
import { useRoute, type Route } from "./lib/router";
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

function App() {
  const route = useRoute();
  const PageCourante = PAGES[route];

  useEffect(() => {
    document.title = `${TITRES[route]} · Collector.shop`;
  }, [route]);

  return (
    <>
      <a className="skip-link" href="#contenu">
        Aller au contenu principal
      </a>
      <PageCourante />
    </>
  );
}

export default App;
