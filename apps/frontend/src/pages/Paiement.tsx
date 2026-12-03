import { useState } from "react";
import { Icone } from "../components/Icone";
import { Logo, Photo } from "../components/Layout";
import { ARTICLE_VEDETTE } from "../data/catalogue";
import { formaterPrix } from "../lib/regles";
import { lien } from "../lib/router";
import { ecart } from "../lib/style";

const LIVRAISONS = [
  { nom: "Colissimo suivi", detail: "À domicile · 2 à 3 jours", prix: 8.9 },
  { nom: "Point relais", detail: "Retrait près de chez toi · 3 à 5 jours", prix: 5.4 },
  { nom: "Main propre", detail: "Au prochain salon Collector à Lyon", prix: 0 },
];

export function Paiement() {
  const [choix, setChoix] = useState(0);
  const livraison = LIVRAISONS[choix];
  const total = ARTICLE_VEDETTE.prix + livraison.prix;
  const etape = { border: "var(--bord)", padding: "8px 14px" };

  return (
    <>
      <header className="entete">
        <div className="wrap row between entete-in">
          <Logo />
          <ol aria-label="Étapes de commande" className="mono-b" style={{ listStyle: "none", margin: 0, padding: 0, display: "flex" }}>
            <li style={{ ...etape, background: "var(--blanc)" }}>01 Livraison ✓</li>
            <li aria-current="step" className="bg-noir" style={{ ...etape, borderLeft: 0 }}>
              02 Paiement
            </li>
            <li style={{ ...etape, borderLeft: 0 }}>03 Confirmation</li>
          </ol>
          <span className="mono-b petit row" style={ecart(6)}>
            <Icone nom="cadenas" taille={18} />
            Connexion chiffrée · HTTPS
          </span>
        </div>
      </header>

      <main id="contenu" className="wrap split page" style={{ paddingBottom: 64 }}>
        <div className="main stack" style={ecart(28)}>
          <h1 className="disp titre-l">
            Passe à la caisse<span className="point">.</span>
          </h1>

          <section className="box pad" aria-labelledby="livraison">
            <h2 id="livraison" className="disp titre-s" style={{ marginBottom: 14 }}>
              1. Livraison
            </h2>
            <div role="radiogroup" aria-labelledby="livraison" className="stack" style={ecart(10)}>
              {LIVRAISONS.map((l, i) => (
                <label
                  key={l.nom}
                  className="row"
                  style={{
                    ...ecart(14),
                    flexWrap: "nowrap",
                    padding: "14px 16px",
                    border: "var(--bord)",
                    cursor: "pointer",
                    background: choix === i ? "var(--jaune)" : "var(--blanc)",
                    boxShadow: choix === i ? "4px 4px 0 var(--noir)" : "none",
                  }}
                >
                  <input type="radio" name="livraison" checked={choix === i} onChange={() => setChoix(i)} style={{ width: 22, height: 22, accentColor: "var(--noir)", margin: 0 }} />
                  <span style={{ flex: 1 }}>
                    <strong>{l.nom}</strong>
                    {" "}
                    <br />
                    <span className="mono-b petit">{l.detail}</span>
                  </span>
                  <span className="disp" style={{ fontSize: 26 }}>
                    {l.prix ? formaterPrix(l.prix) : "Gratuit"}
                  </span>
                </label>
              ))}
            </div>
            <p className="mono-b petit" style={{ marginTop: 14 }}>
              Livraison à : Badr K., 12 rue des Collectionneurs, 69003 Lyon · <a href={lien("paiement")}>Modifier</a>
            </p>
          </section>

          <section className="box pad" aria-labelledby="carte">
            <div className="row between" style={{ marginBottom: 16 }}>
              <h2 id="carte" className="disp titre-s">
                2. Carte bancaire
              </h2>
              <span className="mono-b petit">CB · Visa · Mastercard</span>
            </div>
            <div className="grid-2">
              <div className="full">
                <label className="label" htmlFor="cc">
                  Numéro de carte
                </label>
                <input id="cc" className="champ" inputMode="numeric" autoComplete="cc-number" placeholder="1234 5678 9012 3456" />
              </div>
              <div>
                <label className="label" htmlFor="exp">
                  Expiration
                </label>
                <input id="exp" className="champ" autoComplete="cc-exp" placeholder="MM / AA" />
              </div>
              <div>
                <label className="label" htmlFor="cvc">
                  Cryptogramme
                </label>
                <input id="cvc" className="champ" inputMode="numeric" autoComplete="cc-csc" placeholder="123" />
              </div>
              <div className="full">
                <label className="label" htmlFor="titulaire">
                  Titulaire
                </label>
                <input id="titulaire" className="champ" autoComplete="cc-name" placeholder="Nom sur la carte" />
              </div>
            </div>
            <p className="bg-noir row" style={{ marginTop: 18, padding: "14px 16px", fontSize: 14, flexWrap: "nowrap", alignItems: "flex-start", ...ecart(10) }}>
              <Icone nom="bouclier" />
              <span>
                Champs hébergés par notre prestataire de paiement certifié PCI-DSS. Collector ne stocke aucune donnée bancaire. 3-D Secure demandé par ta banque.
              </span>
            </p>
          </section>
        </div>

        <aside className="side stack" style={ecart(24)}>
          <section className="box pad-s tilt-d" aria-labelledby="ticket">
            <h2 id="ticket" className="disp titre-s" style={{ marginBottom: 14 }}>
              Ton ticket
            </h2>
            <div className="row" style={{ ...ecart(12), flexWrap: "nowrap", paddingBottom: 14, borderBottom: "3px dashed var(--noir)" }}>
              <Photo style={{ width: 80, height: 80, flex: "none", border: "2px solid var(--noir)" }} />
              <div>
                <strong>Figurine {ARTICLE_VEDETTE.titre}</strong>
                {" "}
                <br />
                <span className="mono-b petit">Galaxie 80 · particulier</span>
              </div>
            </div>
            <dl className="mono" style={{ margin: "14px 0 0", display: "grid", gridTemplateColumns: "1fr auto", gap: 8, fontSize: 13, textTransform: "uppercase" }}>
              <dt>Article</dt>
              <dd style={{ margin: 0 }}>{formaterPrix(ARTICLE_VEDETTE.prix)}</dd>
              <dt>{livraison.nom}</dt>
              <dd style={{ margin: 0 }}>{livraison.prix ? formaterPrix(livraison.prix) : "Gratuit"}</dd>
              <dt>Frais acheteur</dt>
              <dd style={{ margin: 0 }}>{formaterPrix(0)}</dd>
            </dl>
            <div className="row between baseline" style={{ borderTop: "var(--bord)", marginTop: 14, paddingTop: 12 }}>
              <span className="disp" style={{ fontSize: 28 }}>
                Total
              </span>
              <span className="disp" style={{ fontSize: 44 }} data-testid="total">
                {formaterPrix(total)}
              </span>
            </div>
            <a href={lien("espace")} className="btn btn-rose btn-xl btn-plein" style={{ marginTop: 16 }}>
              Payer {formaterPrix(total)}
            </a>
            <p className="mono" style={{ fontSize: 11, marginTop: 10, textTransform: "uppercase" }}>
              En payant, tu acceptes les CGV. La commission de 5 % est prélevée côté vendeur.
            </p>
          </section>
          <section className="bg-noir" style={{ padding: "18px 20px" }} aria-labelledby="fonctionnement">
            <h2 id="fonctionnement" className="disp" style={{ fontSize: 24, marginBottom: 10 }}>
              Comment ça marche
            </h2>
            <ol className="mono stack" style={{ margin: 0, paddingLeft: 20, fontSize: 13, ...ecart(6) }}>
              <li>Ton paiement est bloqué par Collector.</li>
              <li>Le vendeur expédie, tu suis le colis.</li>
              <li>Tu confirmes la réception : il est payé.</li>
            </ol>
          </section>
        </aside>
      </main>
    </>
  );
}
