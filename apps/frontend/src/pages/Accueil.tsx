import { useState } from "react";
import { ChoixLangue, CarteArticle, Logo, NavCompte, Pied, Photo } from "../components/Layout";
import { NOUVEAUTES, RAYONS, RECOMMANDATIONS } from "../data/catalogue";
import { lien } from "../lib/router";
import { ecart } from "../lib/style";

export function Accueil({ connecte = true }: { connecte?: boolean }) {
  const [rayon, setRayon] = useState("Tout");

  return (
    <>
      <div className="ticker" aria-label="Dernières mises en ligne">
        <p>
          ★ VIENT D'ARRIVER : BOBA FETT KENNER 1979 — 420 € ★ AIR JORDAN 1 1985 — 1 150 € ★ BAISSE DE PRIX : CASSETTE V2000
          BLADE RUNNER 80 → 65 € ★ GAME BOY DMG-01 — 140 € ★ VINYLE HOMEWORK 1997 — 180 € ★
        </p>
      </div>

      <header className="entete">
        <div className="wrap row between entete-in">
          <nav aria-label="Principal" className="row mono-b" style={ecart(20)}>
            <a href={lien("accueil")}>Catalogue</a>
            <a href={lien("accueil")}>Boutiques</a>
            <a href={lien("accueil")}>Salons</a>
          </nav>
          <Logo taille={46} />
          {connecte ? (
            <NavCompte />
          ) : (
            <nav aria-label="Compte" className="row">
              <a href={lien("connexion")} className="btn btn-blanc">
                Se connecter
              </a>
              <a href={lien("vendre")} className="btn">
                Vendre
              </a>
              <ChoixLangue />
            </nav>
          )}
        </div>
      </header>

      <main id="contenu">
        <section className="wrap row" style={{ ...ecart(32), alignItems: "stretch", paddingTop: 40, paddingBottom: 48 }}>
          <div className="stack" style={{ flex: "999 1 640px", minWidth: 0, justifyContent: "space-between", ...ecart(28) }}>
            <h1 className="disp titre-xl">
              Ton grenier
              {" "}
              <br />
              vaut <span className="bg-noir" style={{ display: "inline-block", lineHeight: 1, padding: "4px 12px 0" }}>de l'or</span>
              <span className="point">.</span>
            </h1>
            <form role="search" className="groupe-champ" style={{ maxWidth: 680 }} onSubmit={(e) => e.preventDefault()}>
              <label htmlFor="recherche-accueil" className="sr-only">
                Rechercher
              </label>
              <input id="recherche-accueil" className="champ" type="search" placeholder="Boba Fett, Jordan 1, VHS Disney…" />
              <button type="submit" className="btn">
                Fouiller
              </button>
            </form>
          </div>
          <div style={{ flex: "1 1 360px", position: "relative", minHeight: 460 }}>
            <a href={lien("article")} className="box card-tilt" style={{ position: "absolute", inset: "0 40px 60px 0", transform: "rotate(-3deg)" }} aria-label="Voir l'objet de la semaine">
              <Photo libelle="Photo · Boba Fett 1979" style={{ height: "100%", aspectRatio: "auto" }} />
            </a>
            <div className="box bg-rose card-tilt" style={{ position: "absolute", right: 0, bottom: 0, width: 230, padding: 14, transform: "rotate(4deg)" }}>
              <p className="mono-b petit">Objet de la semaine</p>
              <p className="disp" style={{ fontSize: 30, marginTop: 6 }}>
                Boba Fett Kenner 1979
              </p>
              <p className="disp" style={{ fontSize: 44, marginTop: 6 }}>
                420 €
              </p>
            </div>
          </div>
        </section>

        <section className="bg-noir" style={{ padding: "22px 0" }} aria-label="Nos garanties">
          <div className="wrap mono-b" style={{ display: "grid", gridTemplateColumns: "repeat(auto-fit, minmax(260px, 1fr))", gap: 24, fontSize: 14 }}>
            <p>01 / Annonces contrôlées avant mise en ligne</p>
            <p>02 / Paiement bloqué jusqu'à réception</p>
            <p>03 / Zéro arnaque : chat modéré</p>
          </div>
        </section>

        {connecte ? (
          <section className="wrap" style={{ paddingTop: 56 }} aria-labelledby="reco">
            <div className="row between" style={{ alignItems: "flex-end", marginBottom: 20 }}>
              <div>
                <h2 id="reco" className="disp titre-m">
                  Pour toi, Badr
                </h2>
                <p className="mono-b" style={{ marginTop: 8 }}>
                  D'après tes centres d'intérêt : Star Wars · Sneakers 80s · Jeux rétro
                </p>
              </div>
              <a href={lien("preferences")} className="mono-b">
                Modifier mes intérêts →
              </a>
            </div>
            <div className="grid-cards">
              {RECOMMANDATIONS.map((a) => (
                <CarteArticle key={a.id} article={a} etiquette={a.raison} />
              ))}
            </div>
          </section>
        ) : null}

        <section className="wrap row" style={{ ...ecart(40), alignItems: "flex-start", paddingTop: 64 }}>
          <aside className="stack" style={{ flex: "1 1 300px", maxWidth: 380, ...ecart(32) }}>
            <nav aria-labelledby="rayons">
              <h2 id="rayons" className="disp titre-m" style={{ marginBottom: 12 }}>
                Rayons
              </h2>
              <ul style={{ listStyle: "none", margin: 0, padding: 0 }}>
                {RAYONS.map((r) => (
                  <li key={r.nom}>
                    <button type="button" className="rayon" aria-pressed={rayon === r.nom} onClick={() => setRayon(r.nom)}>
                      <span className="disp" style={{ fontSize: 28 }}>
                        {r.nom}
                      </span>
                      <span className="mono" style={{ fontSize: 13 }}>
                        {r.total.toLocaleString("fr-FR")}
                      </span>
                    </button>
                  </li>
                ))}
              </ul>
            </nav>

            <div className="flat pad-s stack">
              <h3 className="disp" style={{ fontSize: 26 }}>
                Filtrer
              </h3>
              <div className="row" style={ecart(8)}>
                <div style={{ flex: 1 }}>
                  <label htmlFor="prix-min" className="label">
                    Prix min
                  </label>
                  <input id="prix-min" className="champ" style={{ height: 44 }} inputMode="numeric" placeholder="0 €" />
                </div>
                <div style={{ flex: 1 }}>
                  <label htmlFor="prix-max" className="label">
                    Prix max
                  </label>
                  <input id="prix-max" className="champ" style={{ height: 44 }} inputMode="numeric" placeholder="∞" />
                </div>
              </div>
              <fieldset>
                <legend className="label">État</legend>
                {["Neuf / sous blister", "Très bon état", "Bon état", "Pour pièces"].map((etat, i) => (
                  <label key={etat} className="case">
                    <input type="checkbox" defaultChecked={i < 2} />
                    {etat}
                  </label>
                ))}
              </fieldset>
              <label className="case">
                <input type="checkbox" />
                Remise en main propre (salons Collector)
              </label>
            </div>
          </aside>

          <div style={{ flex: "999 1 640px", minWidth: 0 }}>
            <div className="row between" style={{ alignItems: "flex-end", marginBottom: 20 }}>
              <h2 className="disp titre-m">
                Frais du jour <span className="mono-b">· {rayon}</span>
              </h2>
              <div className="row" style={ecart(8)}>
                <label htmlFor="tri" className="label" style={{ margin: 0 }}>
                  Trier
                </label>
                <select id="tri" className="select">
                  <option>Plus récents</option>
                  <option>Prix croissant</option>
                  <option>Prix décroissant</option>
                  <option>Baisse de prix</option>
                </select>
              </div>
            </div>
            <div className="grid-cards">
              {NOUVEAUTES.map((a) => (
                <CarteArticle key={a.id} article={a} />
              ))}
            </div>
          </div>
        </section>

        <section className="wrap" style={{ paddingTop: 72 }}>
          <div className="box bg-rose row between" style={{ padding: 36, ...ecart(24) }}>
            <h2 className="disp" style={{ fontSize: "clamp(44px, 5vw, 72px)" }}>
              Vends ta collec'.
              {" "}
              <br />
              On prend 5 %. C'est tout.
            </h2>
            <a href={lien("vendre")} className="btn btn-xl">
              Mettre en vente
            </a>
          </div>
        </section>
      </main>
      <Pied />
    </>
  );
}
