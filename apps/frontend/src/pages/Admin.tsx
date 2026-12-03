import { useState } from "react";
import { Photo } from "../components/Layout";
import { lien } from "../lib/router";
import { ecart } from "../lib/style";

type Signalement = {
  id: number;
  titre: string;
  reference: string;
  vendeur: string;
  infoVendeur: string;
  motif: string;
  classeMotif: string;
  detail: string;
  risque: number;
  prix: string;
};

const FILE: Signalement[] = [
  { id: 1, titre: "Air Jordan 1 « Chicago » 1985", reference: "CL-2026-0048311", vendeur: "Sneakers d'Antan", infoVendeur: "4,8 · 63 ventes", motif: "Prix anormal", classeMotif: "tag tag-rose", detail: "+240 % vs ventes similaires", risque: 82, prix: "3 900 €" },
  { id: 2, titre: "Lot cassettes VHS Disney", reference: "CL-2026-0048297", vendeur: "RetroDeal", infoVendeur: "Nouveau · 0 vente", motif: "Coordonnées", classeMotif: "tag", detail: "Numéro dans la description", risque: 64, prix: "45 €" },
  { id: 3, titre: "Poster signé Star Wars 1977", reference: "CL-2026-0048288", vendeur: "Ciné Mémoire", infoVendeur: "4,9 · 120 ventes", motif: "Photo suspecte", classeMotif: "tag", detail: "Image vue sur une autre annonce", risque: 47, prix: "650 €" },
  { id: 4, titre: "Walkman Sony WM-2 1981", reference: "CL-2026-0048270", vendeur: "Sillons", infoVendeur: "5,0 · 41 ventes", motif: "Rayon incertain", classeMotif: "tag tag-blanc", detail: "Pas de rayon « Audio »", risque: 12, prix: "210 €" },
];

const MENU = [
  { libelle: "Alertes fraude", badge: "4" },
  { libelle: "Signalements", badge: "7" },
  { libelle: "Modération chat" },
  { libelle: "Rayons" },
  { libelle: "Utilisateurs" },
  { libelle: "Transactions" },
  { libelle: "Charte" },
  { libelle: "Stats" },
];

function styleRisque(n: number) {
  const base = { display: "inline-flex", alignItems: "center", justifyContent: "center", width: 56, height: 36, fontSize: 22, border: "var(--bord)" };
  if (n >= 70) return { ...base, background: "var(--rose)" };
  if (n >= 40) return { ...base, background: "var(--noir)", color: "var(--jaune)" };
  return { ...base, background: "var(--blanc)" };
}

export function Admin() {
  const [traites, setTraites] = useState<number[]>([]);
  const [message, setMessage] = useState("");
  const file = FILE.filter((s) => !traites.includes(s.id));

  const traiter = (s: Signalement, verdict: string) => {
    setTraites([...traites, s.id]);
    setMessage(`« ${s.titre} » ${verdict}. Le vendeur est notifié.`);
  };

  const lienMenu = { display: "flex", justifyContent: "space-between", alignItems: "center", padding: "10px 20px", color: "var(--jaune)", textDecoration: "none", font: "400 20px var(--font-titre)", textTransform: "uppercase", borderBottom: "1px solid #333" } as const;

  return (
    <div className="row" style={{ minHeight: "100vh", alignItems: "stretch", ...ecart(0) }}>
      <nav aria-label="Back-office" className="bg-noir stack" style={{ flex: "1 1 240px", maxWidth: 270, padding: "24px 0", ...ecart(0) }}>
        <div style={{ padding: "0 20px 22px" }}>
          <a href={lien("accueil")} className="disp" style={{ fontSize: 30, color: "var(--jaune)", textDecoration: "none" }}>
            COLLECTOR<span className="point">.</span>
          </a>
          <p className="mono-b" style={{ fontSize: 11, marginTop: 4 }}>
            Back-office · admin
          </p>
        </div>
        <a href={lien("admin")} aria-current="page" style={{ ...lienMenu, background: "var(--jaune)", color: "var(--noir)", borderBottom: 0 }}>
          Modération <span className="tag">{file.length}</span>
        </a>
        {MENU.map((m) => (
          <a key={m.libelle} href={lien("admin")} style={lienMenu}>
            {m.libelle}
            {m.badge ? <span className="tag tag-rose">{m.badge}</span> : null}
          </a>
        ))}
        <p className="mono-b" style={{ marginTop: "auto", padding: 20, fontSize: 11 }}>
          Connectée : Camille (admin)
        </p>
      </nav>

      <main id="contenu" className="stack" style={{ flex: "999 1 760px", minWidth: 0, padding: 32, ...ecart(28) }}>
        <div>
          <h1 className="disp" style={{ fontSize: "clamp(48px, 5vw, 80px)" }}>
            Modération<span className="point">.</span>
          </h1>
          <p className="mono-b" style={{ marginTop: 8 }}>
            Annonces que le contrôle auto n'a pas pu valider seul
          </p>
        </div>

        <div className="grid-stats">
          <div className="box pad-s">
            <p className="mono-b petit">En attente</p>
            <p className="disp" style={{ fontSize: 56 }}>
              {file.length}
            </p>
          </div>
          <div className="box pad-s">
            <p className="mono-b petit">Auto-validées 24 h</p>
            <p className="disp" style={{ fontSize: 56 }}>
              [XX] %
            </p>
          </div>
          <div className="box pad-s bg-rose">
            <p className="mono-b petit">Alertes fraude</p>
            <p className="disp" style={{ fontSize: 56 }}>
              4
            </p>
          </div>
          <div className="box pad-s bg-noir">
            <p className="mono-b petit">Délai moyen</p>
            <p className="disp" style={{ fontSize: 56 }}>
              [XX] h
            </p>
          </div>
        </div>

        <section className="box" aria-labelledby="file">
          <div className="row between" style={{ padding: "14px 16px", borderBottom: "var(--bord)" }}>
            <h2 id="file" className="disp titre-s">
              File de modération
            </h2>
            <div>
              <label htmlFor="motif" className="sr-only">
                Filtrer par motif
              </label>
              <select id="motif" className="select">
                <option>Tous les motifs</option>
                <option>Prix anormal</option>
                <option>Coordonnées détectées</option>
                <option>Photo suspecte</option>
                <option>Rayon incertain</option>
              </select>
            </div>
          </div>
          {message ? (
            <p role="status" className="bg-noir mono-b" style={{ padding: "10px 16px" }}>
              {message}
            </p>
          ) : null}
          <div className="table-scroll">
            <table className="tableau" style={{ minWidth: 880 }}>
              <thead>
                <tr>
                  <th scope="col" style={{ paddingLeft: 16 }}>
                    Annonce
                  </th>
                  <th scope="col">Vendeur</th>
                  <th scope="col">Motif auto</th>
                  <th scope="col">Risque</th>
                  <th scope="col">Prix</th>
                  <th scope="col">
                    <span className="sr-only">Actions</span>
                  </th>
                </tr>
              </thead>
              <tbody>
                {file.map((s) => (
                  <tr key={s.id}>
                    <td style={{ paddingLeft: 16 }}>
                      <div className="row" style={{ ...ecart(10), flexWrap: "nowrap" }}>
                        <Photo style={{ width: 48, height: 48, flex: "none", border: "2px solid var(--noir)" }} />
                        <div>
                          <strong>{s.titre}</strong>
                          <p className="mono" style={{ fontSize: 11 }}>
                            {s.reference}
                          </p>
                        </div>
                      </div>
                    </td>
                    <td>
                      {s.vendeur}
                      <p className="mono-b" style={{ fontSize: 11 }}>
                        {s.infoVendeur}
                      </p>
                    </td>
                    <td>
                      <span className={s.classeMotif}>{s.motif}</span>
                      <p className="mono-b" style={{ fontSize: 11, marginTop: 4 }}>
                        {s.detail}
                      </p>
                    </td>
                    <td>
                      <span className="disp" style={styleRisque(s.risque)} aria-label={`Score de risque ${s.risque} sur 100`}>
                        {s.risque}
                      </span>
                    </td>
                    <td className="disp" style={{ fontSize: 22 }}>
                      {s.prix}
                    </td>
                    <td style={{ paddingRight: 16 }}>
                      <div className="row end" style={{ ...ecart(6), flexWrap: "nowrap" }}>
                        <button type="button" className="btn btn-s btn-blanc" aria-label={`Voir ${s.titre}`}>
                          Voir
                        </button>
                        <button type="button" className="btn btn-s" onClick={() => traiter(s, "approuvée et publiée")} aria-label={`Approuver ${s.titre}`}>
                          Approuver
                        </button>
                        <button type="button" className="btn btn-s btn-rose" onClick={() => traiter(s, "refusée")} aria-label={`Refuser ${s.titre}`}>
                          Refuser
                        </button>
                      </div>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        </section>

        <div className="split" style={ecart(28)}>
          <section className="box pad-s main" style={{ flexBasis: 440 }} aria-labelledby="fraude">
            <div className="row between" style={{ marginBottom: 10 }}>
              <h2 id="fraude" className="disp titre-s">
                Alertes fraude
              </h2>
              <span className="tag tag-jaune">Outil anti-fraude connecté</span>
            </div>
            <ul style={{ listStyle: "none", margin: 0, padding: 0, fontSize: 14 }}>
              {[
                ["Critique", "tag tag-rose", "Air Jordan 1 « Chicago » : 1 150 € → 3 900 € en 2 h"],
                ["Moyen", "tag", "Compte créé hier, 14 annonces publiées"],
                ["Moyen", "tag", "3 tentatives d'envoi de numéro dans le chat (RetroDeal)"],
              ].map(([niveau, classe, texte], i, tout) => (
                <li key={texte} className="row" style={{ ...ecart(12), padding: "10px 0", borderBottom: i < tout.length - 1 ? "2px solid var(--noir)" : 0 }}>
                  <span className={classe}>{niveau}</span>
                  <span style={{ flex: "1 1 240px" }}>{texte}</span>
                  <a href={lien("admin")} className="mono-b petit">
                    Examiner
                  </a>
                </li>
              ))}
            </ul>
          </section>
          <section className="box pad-s side" aria-labelledby="rayons-admin">
            <h2 id="rayons-admin" className="disp titre-s" style={{ marginBottom: 10 }}>
              Rayons
            </h2>
            <ul className="mono-b" style={{ listStyle: "none", margin: "0 0 14px", padding: 0 }}>
              {[
                ["Sneakers", 212],
                ["Figurines", 348],
                ["Posters & autographes", 97],
                ["Vidéo & cassettes", 64],
              ].map(([nom, total], i, tout) => (
                <li key={nom} className="row between" style={{ padding: "7px 0", borderBottom: i < tout.length - 1 ? "2px solid var(--noir)" : 0 }}>
                  <span>{nom}</span>
                  <span>{total}</span>
                </li>
              ))}
            </ul>
            <div className="groupe-champ">
              <label htmlFor="nouveau-rayon" className="sr-only">
                Nouveau rayon
              </label>
              <input id="nouveau-rayon" className="champ" style={{ height: 48 }} placeholder="Nouveau rayon" />
              <button type="button" className="btn">
                Créer
              </button>
            </div>
          </section>
        </div>
      </main>
    </div>
  );
}
