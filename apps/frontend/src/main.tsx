import { StrictMode } from "react";
import { createRoot } from "react-dom/client";

// Polices auto-hébergées : aucun appel à Google Fonts (RGPD, CSP stricte possible).
import "@fontsource/anton/400.css";
import "@fontsource/space-mono/400.css";
import "@fontsource/space-mono/700.css";
import "@fontsource/work-sans/400.css";
import "@fontsource/work-sans/600.css";
import "@fontsource/work-sans/700.css";
import "./styles/theme.css";

import App from "./App.tsx";

createRoot(document.getElementById("root")!).render(
  <StrictMode>
    <App />
  </StrictMode>,
);
