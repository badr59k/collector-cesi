import { useState } from "react";
import { Icone } from "../components/Icone";
import { Page, Photo } from "../components/Layout";
import { ARTICLE_VEDETTE as A } from "../data/catalogue";
import { formaterPrix } from "../lib/regles";
import { lien } from "../lib/router";
import { ecart } from "../lib/style";

export function ArticlePage() {
  const [vue, setVue] = useState(0);
  const [suivi, setSuivi] = useState(false);

  return (
    <Page>
      <div className="wrap" style={{ paddingTop: 24 }}>
        <nav aria-label="Fil d'Ariane" className="mono-b" style={{ marginBottom: 24 }}>
          <ol className="row" style={{ listStyle: "none", margin: 0, padding: 0, ...ecart(8) }}>
            <li>
              <a href={lien("accueil")}>Catalogue</a> /
            </li>
            <li>
              <a href={lien("accueil")}>Figurines</a> /
            </li>
            <li aria-current="page">{A.titre}</li>
          </ol>
        </nav>

        <div className="split">
          <section aria-label="Photos de l'article" className="main stack">
            <div className="box tilt-g">
              <Photo libelle={`Photo ${vue + 1}/5 · ${A.vues[vue]}`} style={{ maxHeight: 640 }} />
            </div>
            <div style={{ display: "grid", gridTemplateColumns: "repeat(5, minmax(0, 1fr))", gap: 12 }}>
              {A.vues.map((v, i) => (
                <button
                  key={v}
                  type="button"
                  aria-label={`Photo ${i + 1} : ${v}`}
                  aria-pressed={vue === i}
                  onClick={() => setVue(i)}
                  style={{
                    padding: 0,
                    cursor: "pointer",
                    border: "var(--bord)",
                    background: "var(--blanc)",
                    boxShadow: vue === i ? "4px 4px 0 var(--rose)" : "none",
                    transform: vue === i ? "translate(-2px, -2px)" : "none",
                  }}
                >
                  <Photo />
                </button>
              ))}
            </div>
          </section>

          <section aria-labelledby="titre-article" className="side stack" style={ecart(20)}>
            <div className="row" style={ecart(8)}>
              <span className="tag">
                <Icone nom="coche" taille={14} />
                Contrôlé par Collector
              </span>
              <span className="tag tag-rose">Prix en baisse · −{A.ancienPrix - A.prix} €</span>
            </div>
            <div>
              <h1 id="titre-article" className="disp" style={{ fontSize: "clamp(48px, 5vw, 76px)" }}>
                {A.titre}
              </h1>
              <p className="mono-b" style={{ marginTop: 10 }}>
                {A.sousTitre}
              </p>
            </div>
            <div className="row baseline" style={ecart(14)}>
              <span className="disp bg-noir" style={{ fontSize: 72, padding: "4px 14px 0" }}>
                {formaterPrix(A.prix)}
              </span>
              <s className="disp" style={{ fontSize: 32 }}>
                {formaterPrix(A.ancienPrix)}
              </s>
            </div>
            <p className="mono-b">+ {formaterPrix(A.port)} de port · Colissimo suivi · expédié sous 3 jours</p>
            <a href={lien("paiement")} className="btn btn-xl">
              Acheter · paiement sécurisé
            </a>
            <div className="row">
              <button type="button" className={suivi ? "btn btn-rose" : "btn btn-blanc"} style={{ flex: "1 1 200px" }} aria-pressed={suivi} onClick={() => setSuivi(!suivi)}>
                <Icone nom="cloche" />
                {suivi ? "Prix suivi" : "Suivre le prix"}
              </button>
              <a href={lien("messagerie")} className="btn btn-blanc" style={{ flex: "1 1 200px" }}>
                <Icone nom="bulle" />
                Poser une question
              </a>
            </div>
            {suivi ? (
              <p role="status" className="flat mono-b" style={{ padding: "12px 14px" }}>
                Tu seras prévenu (espace + email) si le prix change. <a href={lien("preferences")}>Régler mes alertes</a>
              </p>
            ) : null}

            <div className="box pad-s stack" style={ecart(12)}>
              <div className="row" style={ecart(14)}>
                <span className="avatar bg-rose" style={{ width: 60, height: 60, fontSize: 24, color: "var(--noir)" }} aria-hidden="true">
                  {A.initiales}
                </span>
                <div style={{ flex: 1 }}>
                  <div className="row" style={ecart(8)}>
                    <span className="disp" style={{ fontSize: 26 }}>
                      {A.boutique}
                    </span>
                    <span className="tag tag-jaune">Vendeur particulier</span>
                  </div>
                  <p className="mono-b petit row" style={{ ...ecart(6), marginTop: 4 }}>
                    <Icone nom="etoile" taille={16} />
                    {A.note} · {A.avis} avis · {A.ventes} ventes · depuis 2021
                  </p>
                </div>
              </div>
              <div className="row mono-b" style={ecart(18)}>
                <a href={lien("article")}>Voir la boutique (48)</a>
                <a href={lien("article")}>Ses autres boutiques</a>
              </div>
            </div>

            <div className="bg-noir stack" style={{ padding: "16px 18px", fontSize: 14, ...ecart(10) }}>
              <p className="row" style={{ ...ecart(10), flexWrap: "nowrap", alignItems: "flex-start" }}>
                <Icone nom="bouclier" />
                <span>
                  <strong>GARANTIE COLLECTOR :</strong> le vendeur n'est payé qu'après ta confirmation de réception.
                </span>
              </p>
              <p className="row" style={{ ...ecart(10), flexWrap: "nowrap", alignItems: "flex-start" }}>
                <Icone nom="alerte" />
                <span>Jamais de paiement hors plateforme. Les coordonnées sont bloquées dans le chat.</span>
              </p>
            </div>
          </section>
        </div>

        <div className="split" style={{ marginTop: 64 }}>
          <section aria-labelledby="description" className="main">
            <h2 id="description" className="disp titre-m" style={{ marginBottom: 16 }}>
              Description
            </h2>
            <p style={{ maxWidth: "68ch", fontSize: 16, marginBottom: 24 }}>{A.description}</p>
            <dl className="flat" style={{ margin: 0, display: "grid", gridTemplateColumns: "minmax(120px, 200px) 1fr" }}>
              {[...A.caracteristiques, ["Réf. annonce", A.reference]].map(([cle, valeur], i, tout) => {
                const bas = i < tout.length - 1 ? "var(--bord)" : "0";
                return (
                  <div key={cle} style={{ display: "contents" }}>
                    <dt className="mono-b petit" style={{ padding: "10px 14px", borderBottom: bas, borderRight: "var(--bord)" }}>
                      {cle}
                    </dt>
                    <dd style={{ margin: 0, padding: "10px 14px", borderBottom: bas }}>{valeur}</dd>
                  </div>
                );
              })}
            </dl>
          </section>

          <aside className="side stack" style={ecart(28)}>
            <section aria-labelledby="historique" className="box bg-rose pad-s">
              <h2 id="historique" className="disp" style={{ fontSize: 28, marginBottom: 10 }}>
                Historique du prix
              </h2>
              <ol className="mono-b stack" style={{ listStyle: "none", margin: 0, padding: 0, ...ecart(8) }}>
                <li className="row between">
                  <span>28 oct. 2026</span>
                  <span>450 € → 420 €</span>
                </li>
                <li className="row between">
                  <span>12 oct. · mise en ligne</span>
                  <span>450 €</span>
                </li>
              </ol>
            </section>
            <section aria-labelledby="avis">
              <h2 id="avis" className="disp" style={{ fontSize: 28, marginBottom: 12 }}>
                Ils ont acheté chez lui
              </h2>
              <div className="stack" style={ecart(14)}>
                {[
                  ["Julien M.", "Oct. 2026", "Emballage impeccable, objet conforme aux photos."],
                  ["Sarah L.", "Sept. 2026", "Vendeur réactif dans la messagerie, je recommande."],
                ].map(([nom, date, texte]) => (
                  <div key={nom} className="flat" style={{ padding: "12px 14px" }}>
                    <p className="row between mono-b petit">
                      <span>{nom}</span>
                      <span>5/5 · {date}</span>
                    </p>
                    <p style={{ marginTop: 6 }}>{texte}</p>
                  </div>
                ))}
              </div>
            </section>
            <a href={lien("article")} className="mono-b petit">
              ⚑ Signaler cette annonce
            </a>
          </aside>
        </div>
      </div>
    </Page>
  );
}
