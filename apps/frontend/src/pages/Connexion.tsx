import { useState } from "react";
import { Logo } from "../components/Layout";
import { lien } from "../lib/router";
import { ecart } from "../lib/style";
import { keycloak } from "../lib/keycloak";

export function Connexion() {
  const [mode, setMode] = useState<"connexion" | "inscription">("connexion");
  const onglet = (m: typeof mode, texte: string) => (
    <button
      type="button"
      role="tab"
      aria-selected={mode === m}
      onClick={() => setMode(m)}
      className={mode === m ? "bg-noir mono-b" : "mono-b"}
      style={{
        flex: 1,
        minHeight: 52,
        border: 0,
        cursor: "pointer",
        background: mode === m ? undefined : "var(--blanc)",
      }}
    >
      {texte}
    </button>
  );

  return (
    <div
      className="row"
      style={{ minHeight: "100vh", alignItems: "stretch", ...ecart(0) }}
    >
      <section
        aria-label="Présentation"
        className="bg-noir stack"
        style={{
          flex: "1 1 480px",
          padding: 48,
          justifyContent: "space-between",
          ...ecart(40),
        }}
      >
        <Logo taille={40} couleur="var(--jaune)" />
        <div>
          <p className="disp titre-l">
            Rejoins <br />
            la bande<span className="point">.</span>
          </p>
          <ul
            className="mono-b stack"
            style={{
              listStyle: "none",
              margin: "28px 0 0",
              padding: 0,
              fontSize: 14,
              ...ecart(12),
            }}
          >
            <li>01 / Annonces contrôlées avant publication</li>
            <li>02 / Paiement versé après réception</li>
            <li>03 / Alertes sur tes intérêts et les baisses de prix</li>
            <li>04 / Plusieurs boutiques par vendeur</li>
          </ul>
        </div>
        <p
          className="box bg-rose mono-b petit tilt-g"
          style={{
            alignSelf: "flex-start",
            color: "var(--noir)",
            padding: "12px 16px",
            boxShadow: "6px 6px 0 var(--jaune)",
          }}
        >
          Des salons depuis 2021, <br />
          maintenant en ligne.
        </p>
      </section>

      <main
        id="contenu"
        style={{
          flex: "1 1 480px",
          display: "flex",
          alignItems: "center",
          justifyContent: "center",
          padding: "48px 24px",
        }}
      >
        <div
          className="stack"
          style={{ width: "100%", maxWidth: 460, ...ecart(22) }}
        >
          <div
            role="tablist"
            aria-label="Connexion ou inscription"
            style={{ display: "flex", border: "var(--bord)" }}
          >
            {onglet("connexion", "Se connecter")}
            {onglet("inscription", "Créer un compte")}
          </div>

          {mode === "connexion" ? (
            <div role="tabpanel" className="box pad stack">
              <h1 className="disp" style={{ fontSize: 44 }}>
                Re-salut<span className="point">.</span>
              </h1>

              <p>
                Connecte-toi à Collector pour retrouver tes annonces, tes
                messages et ton espace personnel.
              </p>

              <button
                type="button"
                className="btn"
                style={{ minHeight: 56 }}
                onClick={() => {
                  void keycloak.login({
                    redirectUri: `${window.location.origin}/#/espace`,
                  });
                }}
              >
                Se connecter avec Keycloak
              </button>

              <p className="aide">
                Ton mot de passe est saisi directement sur Keycloak, jamais dans
                React.
              </p>
            </div>
          ) : (
            <form
              role="tabpanel"
              className="box pad stack"
              onSubmit={(e) => e.preventDefault()}
            >
              <h1 className="disp" style={{ fontSize: 44 }}>
                Bienvenue<span className="point">.</span>
              </h1>
              <div className="grid-2" style={{ gap: 12 }}>
                <div>
                  <label className="label" htmlFor="prenom">
                    Prénom
                  </label>
                  <input
                    id="prenom"
                    className="champ"
                    autoComplete="given-name"
                  />
                </div>
                <div>
                  <label className="label" htmlFor="nom">
                    Nom
                  </label>
                  <input
                    id="nom"
                    className="champ"
                    autoComplete="family-name"
                  />
                </div>
              </div>
              <div>
                <label className="label" htmlFor="email-inscription">
                  Email
                </label>
                <input
                  id="email-inscription"
                  className="champ"
                  type="email"
                  autoComplete="email"
                />
              </div>
              <div>
                <label className="label" htmlFor="mdp-inscription">
                  Mot de passe
                </label>
                <input
                  id="mdp-inscription"
                  className="champ"
                  type="password"
                  autoComplete="new-password"
                  minLength={12}
                  aria-describedby="aide-mdp"
                />
                <p id="aide-mdp" className="aide">
                  12 caractères minimum.
                </p>
              </div>
              <label className="case" style={{ alignItems: "flex-start" }}>
                <input type="checkbox" required />
                J'accepte les CGU et la charte (aucun paiement hors Collector).
              </label>
              <label className="case" style={{ alignItems: "flex-start" }}>
                <input type="checkbox" />
                Recevoir les alertes et nouveautés par email.
              </label>
              <a
                href={lien("preferences")}
                className="btn btn-rose"
                style={{ minHeight: 56 }}
              >
                Créer mon compte
              </a>
            </form>
          )}

          <p className="mono-b petit" style={{ textAlign: "center" }}>
            Juste pour mater ?{" "}
            <a href={lien("accueil")}>Parcourir le catalogue sans compte</a>
          </p>
        </div>
      </main>
    </div>
  );
}
