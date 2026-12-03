import { useState } from "react";
import { Icone } from "../components/Icone";
import { Page, Photo } from "../components/Layout";
import { calculerCommission, controlerAnnonce, formaterPrix, lireMontant } from "../lib/regles";
import { ecart } from "../lib/style";

const DESCRIPTION_INITIALE =
  "Console Super Nintendo PAL de 1992 en très bon état, testée et fonctionnelle. Livrée avec ses 2 manettes d'origine, câble péritel et alimentation.";

export function Vendre() {
  const [photos, setPhotos] = useState(2);
  const [description, setDescription] = useState(DESCRIPTION_INITIALE);
  const [prix, setPrix] = useState("120");
  const [port, setPort] = useState("9,90");

  const montant = lireMontant(prix);
  const { commission, net } = calculerCommission(montant);
  const controles = controlerAnnonce({ photos, description, prix: montant, fourchetteMarche: [80, 160] });
  const toutEstOk = controles.every((c) => c.ok);

  return (
    <Page>
      <div className="wrap page">
        <h1 className="disp" style={{ fontSize: "clamp(56px, 7vw, 110px)" }}>
          Vide ton
          {" "}
          <br />
          grenier<span className="point">.</span>
        </h1>
        <p className="mono-b" style={{ margin: "14px 0 32px" }}>
          Ton annonce est contrôlée automatiquement avant d'être publiée.
        </p>

        <div className="split">
          <form className="main stack" style={ecart(28)} onSubmit={(e) => e.preventDefault()}>
            <section className="box pad grid-2" aria-labelledby="etape-boutique">
              <h2 id="etape-boutique" className="disp titre-s full">
                1. Boutique
              </h2>
              <div>
                <label className="label" htmlFor="boutique">
                  Publier dans
                </label>
                <select id="boutique" className="champ">
                  <option>Pixel Grenier · jeux vidéo</option>
                  <option>Vignettes &amp; Cie · albums</option>
                </select>
              </div>
              <div style={{ display: "flex", alignItems: "flex-end" }}>
                <button type="button" className="btn btn-blanc" style={{ minHeight: 52 }}>
                  + Nouvelle boutique
                </button>
              </div>
              <p className="aide full" style={{ margin: 0 }}>
                Tu apparais comme <strong>vendeur particulier</strong> sur toutes tes boutiques.
              </p>
            </section>

            <section className="box pad" aria-labelledby="etape-photos">
              <div className="row between baseline" style={{ marginBottom: 14 }}>
                <h2 id="etape-photos" className="disp titre-s">
                  2. Photos
                </h2>
                <span className="tag">{photos}/10 · min. 3</span>
              </div>
              <div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fill, minmax(130px, 1fr))", gap: 14 }}>
                {Array.from({ length: photos }, (_, i) => (
                  <Photo key={i} libelle={i === 0 ? "Photo 1 · principale" : `Photo ${i + 1}`} style={{ border: "var(--bord)" }} />
                ))}
                <button
                  type="button"
                  onClick={() => setPhotos(Math.min(10, photos + 1))}
                  className="stack mono-b"
                  style={{ aspectRatio: "1 / 1", border: "3px dashed var(--noir)", background: "var(--jaune)", cursor: "pointer", alignItems: "center", justifyContent: "center", ...ecart(6) }}
                >
                  <span className="disp" style={{ fontSize: 44 }} aria-hidden="true">
                    +
                  </span>
                  Ajouter une photo
                </button>
              </div>
              <p className="aide">Sans filigrane, sans coordonnées, fond neutre conseillé.</p>
            </section>

            <section className="box pad grid-2" aria-labelledby="etape-description">
              <h2 id="etape-description" className="disp titre-s full">
                3. Description
              </h2>
              <div className="full">
                <label className="label" htmlFor="titre">
                  Titre
                </label>
                <input id="titre" className="champ" defaultValue="Super Nintendo PAL + 2 manettes d'origine" />
              </div>
              <div>
                <label className="label" htmlFor="rayon">
                  Rayon
                </label>
                <select id="rayon" className="champ">
                  <option>Jeux vidéo</option>
                  <option>Jouets vintage</option>
                  <option>Figurines</option>
                </select>
                <p className="aide">Rayons définis par Collector.</p>
              </div>
              <div>
                <label className="label" htmlFor="etat">
                  État
                </label>
                <select id="etat" className="champ">
                  <option>Très bon état</option>
                  <option>Neuf / sous blister</option>
                  <option>Bon état</option>
                  <option>Pour pièces</option>
                </select>
              </div>
              <div className="full">
                <label className="label" htmlFor="description">
                  Description détaillée
                </label>
                <textarea id="description" className="champ" rows={5} value={description} onChange={(e) => setDescription(e.target.value)} aria-describedby="aide-description" />
                <p id="aide-description" className="aide">
                  {description.length} caractères · 150 minimum. Emails et numéros refusés.
                </p>
              </div>
            </section>

            <section className="box pad grid-2" aria-labelledby="etape-prix">
              <h2 id="etape-prix" className="disp titre-s full">
                4. Prix &amp; port
              </h2>
              <div>
                <label className="label" htmlFor="prix">
                  Prix de vente (€)
                </label>
                <input id="prix" className="champ" inputMode="decimal" value={prix} onChange={(e) => setPrix(e.target.value)} style={{ fontSize: 20 }} />
              </div>
              <div>
                <label className="label" htmlFor="port">
                  Frais de port (€)
                </label>
                <input id="port" className="champ" inputMode="decimal" value={port} onChange={(e) => setPort(e.target.value)} style={{ fontSize: 20 }} />
              </div>
              <dl className="full bg-noir" style={{ margin: 0, padding: "16px 18px", display: "grid", gridTemplateColumns: "1fr auto", gap: "6px 16px", alignItems: "baseline" }}>
                <dt className="mono-b">Prix affiché</dt>
                <dd className="mono" style={{ margin: 0 }}>
                  {formaterPrix(montant)}
                </dd>
                <dt className="mono-b">Commission Collector 5 %</dt>
                <dd className="mono" style={{ margin: 0 }}>
                  − {formaterPrix(commission)}
                </dd>
                <dt className="disp" style={{ fontSize: 28 }}>
                  Tu touches
                </dt>
                <dd className="disp point" style={{ margin: 0, fontSize: 44 }} data-testid="net-vendeur">
                  {formaterPrix(net)}
                </dd>
              </dl>
              <p className="aide full" style={{ margin: 0 }}>
                Frais de port reversés à 100 %. Un changement de prix ultérieur est notifié aux acheteurs qui suivent l'article.
              </p>
            </section>
          </form>

          <aside className="side stack" style={ecart(28)}>
            <section className="box bg-rose pad-s" aria-labelledby="controle">
              <h2 id="controle" className="disp titre-s">
                Contrôle auto
              </h2>
              <p className="mono-b petit" style={{ margin: "4px 0 10px" }}>
                Vérifié en direct pendant que tu remplis
              </p>
              <ul className="stack" style={{ listStyle: "none", margin: 0, padding: 0, ...ecart(8) }} aria-live="polite">
                {controles.map((c) => (
                  <li
                    key={c.libelle}
                    className={c.ok ? "row" : "row bg-noir"}
                    style={{ ...ecart(8), flexWrap: "nowrap", alignItems: "flex-start", padding: "8px 10px", border: "var(--bord)", background: c.ok ? "var(--blanc)" : undefined, fontSize: 14 }}
                  >
                    <span className="mono" style={{ fontWeight: 700, width: 34, flex: "none" }}>
                      {c.ok ? "[OK]" : "[!!]"}
                    </span>
                    <span>
                      <span className="sr-only">{c.ok ? "Validé : " : "À corriger : "}</span>
                      {c.libelle}
                    </span>
                  </li>
                ))}
              </ul>
              <button type="button" className="btn btn-plein" style={{ marginTop: 14, minHeight: 56 }} aria-disabled={!toutEstOk}>
                Soumettre l'annonce
              </button>
              <p className="mono" style={{ fontSize: 11, marginTop: 10, textTransform: "uppercase" }}>
                Tout est OK ? En ligne en quelques minutes. Sinon, un modérateur vérifie sous 24 h.
              </p>
            </section>

            <section className="box pad-s tilt-d" aria-labelledby="apercu">
              <h2 id="apercu" className="mono-b petit" style={{ marginBottom: 10 }}>
                Aperçu dans le catalogue
              </h2>
              <Photo libelle="Photo principale" format="4 / 3" style={{ border: "var(--bord)" }} />
              <div className="stack" style={{ paddingTop: 10, ...ecart(6) }}>
                <span className="tag" style={{ alignSelf: "flex-start" }}>
                  <Icone nom="coche" taille={14} />
                  Vérifié
                </span>
                <strong>Super Nintendo PAL + 2 manettes d'origine</strong>
                <div className="row between baseline">
                  <span className="disp" style={{ fontSize: 30 }}>
                    {formaterPrix(montant)}
                  </span>
                  <span className="mono-b" style={{ fontSize: 11 }}>
                    Pixel Grenier
                  </span>
                </div>
              </div>
            </section>
          </aside>
        </div>
      </div>
    </Page>
  );
}
