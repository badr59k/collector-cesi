import { useState } from "react";
import { NavEspace, Page } from "../components/Layout";
import { lien } from "../lib/router";
import { ecart } from "../lib/style";

const RAYONS = ["Sneakers", "Figurines", "Posters & autographes", "Vidéo & cassettes", "Jeux vidéo", "Vinyles", "BD & comics", "Jouets vintage"];
const UNIVERS = ["Star Wars", "Années 80", "Années 90", "Nintendo", "Nike", "Disney", "Retour vers le futur", "Kenner"];
const ALERTES: Array<{ libelle: string; espace: boolean; email: boolean; obligatoire?: boolean }> = [
  { libelle: "Nouvel article lié à un intérêt", espace: true, email: true },
  { libelle: "Nouvel article d'une boutique suivie", espace: true, email: false },
  { libelle: "Changement de prix d'un article suivi", espace: true, email: true },
  { libelle: "Nouveau message", espace: true, email: true },
  { libelle: "Suivi de commande", espace: true, email: true, obligatoire: true },
];
const FREQUENCES = ["Immédiatement", "Résumé quotidien", "Résumé hebdo"];

export function Preferences() {
  const [choix, setChoix] = useState<Set<string>>(() => new Set(["Figurines", "Sneakers", "Jeux vidéo", "Star Wars", "Années 80", "Nintendo"]));
  const [frequence, setFrequence] = useState(0);

  const basculer = (nom: string) => {
    const suivant = new Set(choix);
    if (suivant.has(nom)) suivant.delete(nom);
    else suivant.add(nom);
    setChoix(suivant);
  };

  const puces = (liste: string[]) => (
    <div className="row" style={ecart(8)}>
      {liste.map((nom) => (
        <button key={nom} type="button" className="chip" aria-pressed={choix.has(nom)} onClick={() => basculer(nom)}>
          {nom}
        </button>
      ))}
    </div>
  );

  const caseStyle = { width: 22, height: 22, accentColor: "var(--noir)" };

  return (
    <Page>
      <div className="wrap split page">
        <NavEspace actif="preferences" />

        <div className="main stack" style={ecart(28)}>
          <div>
            <h1 className="disp titre-l">
              Ce qui te fait
              {" "}
              <br />
              vibrer<span className="point">.</span>
            </h1>
            <p className="mono-b" style={{ marginTop: 12 }}>
              Tes intérêts nourrissent tes recommandations et tes alertes nouveautés.
            </p>
          </div>

          <section className="box pad" aria-labelledby="interets">
            <div className="row between baseline">
              <h2 id="interets" className="disp" style={{ fontSize: 32 }}>
                Mes intérêts
              </h2>
              <span className="tag">{choix.size} sélectionnés</span>
            </div>
            <h3 className="label" style={{ margin: "18px 0 10px" }}>
              Rayons
            </h3>
            {puces(RAYONS)}
            <h3 className="label" style={{ margin: "20px 0 10px" }}>
              Univers, marques, époques
            </h3>
            {puces(UNIVERS)}
            <div className="groupe-champ" style={{ marginTop: 16, maxWidth: 520 }}>
              <label htmlFor="ajout-interet" className="sr-only">
                Ajouter un centre d'intérêt
              </label>
              <input id="ajout-interet" className="champ" placeholder="Goldorak, Walkman Sony…" />
              <button type="button" className="btn">
                Ajouter
              </button>
            </div>
          </section>

          <section className="box pad" aria-labelledby="alertes">
            <h2 id="alertes" className="disp" style={{ fontSize: 32, marginBottom: 4 }}>
              Alertes
            </h2>
            <p className="mono-b petit" style={{ marginBottom: 14 }}>
              Choisis quoi, et où.
            </p>
            <div className="table-scroll">
              <table className="tableau" style={{ border: "var(--bord)", minWidth: 560 }}>
                <thead className="bg-noir">
                  <tr>
                    <th scope="col">Type d'alerte</th>
                    <th scope="col" style={{ width: 150, textAlign: "center" }}>
                      Dans mon espace
                    </th>
                    <th scope="col" style={{ width: 120, textAlign: "center" }}>
                      Par email
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {ALERTES.map((a) => (
                    <tr key={a.libelle}>
                      <th scope="row" style={{ fontWeight: 600 }}>
                        {a.libelle} {a.obligatoire ? <span className="tag tag-jaune">Obligatoire</span> : null}
                      </th>
                      <td style={{ textAlign: "center" }}>
                        <input type="checkbox" defaultChecked={a.espace} disabled={a.obligatoire} style={caseStyle} aria-label={`${a.libelle} : dans mon espace`} />
                      </td>
                      <td style={{ textAlign: "center" }}>
                        <input type="checkbox" defaultChecked={a.email} disabled={a.obligatoire} style={caseStyle} aria-label={`${a.libelle} : par email`} />
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>
            <fieldset style={{ marginTop: 20 }}>
              <legend className="label">Fréquence des emails</legend>
              <div role="radiogroup" className="row" style={ecart(8)}>
                {FREQUENCES.map((f, i) => (
                  <button key={f} type="button" role="radio" className="chip" aria-checked={frequence === i} onClick={() => setFrequence(i)}>
                    {f}
                  </button>
                ))}
              </div>
            </fieldset>
          </section>

          <section className="box bg-rose pad" aria-labelledby="langue-a11y">
            <h2 id="langue-a11y" className="disp" style={{ fontSize: 32, marginBottom: 14 }}>
              Langue &amp; accessibilité
            </h2>
            <div style={{ display: "grid", gridTemplateColumns: "repeat(auto-fit, minmax(200px, 1fr))", gap: 16 }}>
              <div>
                <label htmlFor="pref-langue" className="label">
                  Langue
                </label>
                <select id="pref-langue" className="champ">
                  <option>Français</option>
                  <option>English</option>
                  <option>Español</option>
                  <option>Deutsch</option>
                </select>
              </div>
              <div>
                <label htmlFor="pref-devise" className="label">
                  Devise
                </label>
                <select id="pref-devise" className="champ">
                  <option>Euro (€)</option>
                  <option>Livre (£)</option>
                  <option>Franc suisse (CHF)</option>
                </select>
              </div>
              <div>
                <label htmlFor="pref-texte" className="label">
                  Taille du texte
                </label>
                <select id="pref-texte" className="champ">
                  <option>Normale</option>
                  <option>Grande</option>
                  <option>Très grande</option>
                </select>
              </div>
            </div>
            <div className="row" style={{ marginTop: 12, ...ecart(28) }}>
              <label className="case">
                <input type="checkbox" />
                Réduire les animations (bandeau défilant figé)
              </label>
              <label className="case">
                <input type="checkbox" />
                Désactiver les cartes inclinées
              </label>
            </div>
          </section>

          <div className="row end">
            <a href={lien("espace")} className="btn btn-blanc">
              Annuler
            </a>
            <button type="button" className="btn">
              Enregistrer
            </button>
          </div>
        </div>
      </div>
    </Page>
  );
}
