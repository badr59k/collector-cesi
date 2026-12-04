import { StrictMode } from "react";
import { createRoot } from "react-dom/client";

// Polices auto-hebergees.
import "@fontsource/anton/400.css";
import "@fontsource/space-mono/400.css";
import "@fontsource/space-mono/700.css";
import "@fontsource/work-sans/400.css";
import "@fontsource/work-sans/600.css";
import "@fontsource/work-sans/700.css";
import "./styles/theme.css";

import App from "./App.tsx";
import { keycloak } from "./lib/keycloak";

const root = createRoot(document.getElementById("root")!);

/**
 * Initialise Keycloak avant de demarrer React.
 * Le catalogue reste accessible aux visiteurs non connectes.
 */
async function demarrerApplication() {
  try {
    const authentifie = await keycloak.init({
      onLoad: "check-sso",
      pkceMethod: "S256",
      checkLoginIframe: false,
      responseMode: "query",
    });

    console.info(
      authentifie
        ? "Collector : utilisateur authentifie"
        : "Collector : visiteur non connecte",
    );

    root.render(
      <StrictMode>
        <App />
      </StrictMode>,
    );
  } catch (erreur) {
    console.error("Erreur d'initialisation Keycloak :", erreur);

    root.render(
      <main style={{ padding: 32 }}>
        <h1>Connexion temporairement indisponible</h1>
        <p>Impossible de contacter le service d'authentification.</p>
        <button onClick={() => window.location.reload()}>Reessayer</button>
      </main>,
    );
  }
}

void demarrerApplication();
