import { useState } from "react";
import { api, type ClientApi } from "../lib/api";
import { interpreterDiagnostic, ROUTE_DIAGNOSTIC, type ResultatDiagnostic } from "../lib/diagnosticApi";

/** Bouton de diagnostic, affiche seulement en developpement (voir Espace.tsx). */
export function DiagnosticApi({ client = api }: { client?: ClientApi }) {
  const [enCours, setEnCours] = useState(false);
  const [resultat, setResultat] = useState<ResultatDiagnostic | null>(null);

  async function lancer() {
    setEnCours(true);
    setResultat(null);
    try {
      await client.requete(ROUTE_DIAGNOSTIC, { authentifie: true });
      setResultat({ reussi: false, message: `Réponse inattendue : ${ROUTE_DIAGNOSTIC} devrait être refusée (403).` });
    } catch (erreur) {
      setResultat(interpreterDiagnostic(erreur));
    } finally {
      setEnCours(false);
    }
  }

  return (
    <section className="flat pad-s stack" aria-labelledby="diagnostic-api" style={{ borderStyle: "dashed" }}>
      <h2 id="diagnostic-api" className="mono-b petit">
        Diagnostic développeur
      </h2>
      <button type="button" className="btn btn-blanc" onClick={() => void lancer()} disabled={enCours}>
        {enCours ? "Test en cours…" : "Tester la connexion API"}
      </button>
      <p role="status" aria-live="polite" className={resultat ? (resultat.reussi ? "tag" : "tag tag-rose") : undefined}>
        {resultat?.message}
      </p>
    </section>
  );
}
