import { useState, type ReactNode } from "react";
import { DiagnosticApi } from "../components/DiagnosticApi";
import { Icone } from "../components/Icone";
import { NavEspace, Page, Photo } from "../components/Layout";
import { calculerCommission, formaterPrix } from "../lib/regles";
import { lien } from "../lib/router";
import { ecart } from "../lib/style";

type Transaction = {
  titre: string;
  statut: string;
  rose?: boolean;
  blanc?: boolean;
  detail: string;
  montant: number;
  action: string;
  etape: 1 | 2 | 3 | 4;
};

const ACHATS: Transaction[] = [
  { titre: "Figurine Boba Fett Kenner 1979", statut: "Expédié", detail: "Galaxie 80 · Colissimo 6A1234567890", montant: 428.9, action: "Contacter", etape: 2 },
  { titre: "Vinyle Daft Punk « Homework »", statut: "Reçu · à noter", rose: true, detail: "Sillons · livré le 2 nov.", montant: 185.9, action: "Confirmer réception", etape: 3 },
];

const VENTES: Transaction[] = [
  { titre: "Game Boy DMG-01 + Tetris", statut: "Payé · à expédier", rose: true, detail: "Acheteuse : Léa P. · avant le 7 nov.", montant: 140, action: "Ajouter le suivi", etape: 1 },
  { titre: "Tamagotchi Bandai 1997", statut: "Expédié", detail: "Acheteur : Hugo R.", montant: 75, action: "Conversation", etape: 2 },
  { titre: "Album Panini Mexico 86", statut: "Fonds versés", blanc: true, detail: "Acheteuse : Nadia B.", montant: 95, action: "Détail", etape: 4 },
];

export function Espace() {
  const [onglet, setOnglet] = useState<"achats" | "ventes">("achats");
  const [note, setNote] = useState(0);
  const lignes = onglet === "achats" ? ACHATS : VENTES;

  return (
    <Page>
      <div className="wrap split page">
        <NavEspace actif="espace" />

        <div className="main stack" style={ecart(28)}>
          <div className="row between" style={{ alignItems: "flex-end" }}>
            <div>
              <p className="mono-b" style={{ marginBottom: 6 }}>
                Salut Badr
              </p>
              <h1 className="disp titre-l">
                Ton QG<span className="point">.</span>
              </h1>
            </div>
            <a href={lien("vendre")} className="btn btn-rose">
              + Mettre en vente
            </a>
          </div>

          <div className="grid-stats">
            <Stat libelle="Achats en cours" valeur="2" />
            <Stat libelle="Ventes en cours" valeur="3" />
            <Stat libelle="À noter" valeur="1" classe="bg-rose" />
            <Stat libelle="Gains dispo" valeur={formaterPrix(256.5)} classe="bg-noir" />
          </div>

          {/* Diagnostic temporaire, absent du build de production. */}
          {import.meta.env.DEV ? <DiagnosticApi /> : null}

          <div className="split" style={ecart(28)}>
            <section className="box main" aria-label="Transactions en cours" style={{ flexBasis: 460 }}>
              <div role="tablist" aria-label="Type de transaction" className="onglets" style={{ borderBottom: "var(--bord)" }}>
                <button type="button" role="tab" className="onglet" aria-selected={onglet === "achats"} onClick={() => setOnglet("achats")}>
                  Mes achats ({ACHATS.length})
                </button>
                <button type="button" role="tab" className="onglet" aria-selected={onglet === "ventes"} onClick={() => setOnglet("ventes")}>
                  Mes ventes ({VENTES.length})
                </button>
              </div>
              <div role="tabpanel" style={{ padding: "0 18px" }}>
                {lignes.map((t) => (
                  <LigneTransaction key={t.titre} t={t} vente={onglet === "ventes"} />
                ))}
                <p className="mono-b" style={{ fontSize: 11, margin: "12px 0 16px" }}>
                  Payé → expédié → reçu → fonds versés au vendeur
                </p>
              </div>
            </section>

            <div className="side stack" style={ecart(28)}>
              <section className="box pad-s" aria-labelledby="notifs">
                <div className="row between" style={{ marginBottom: 8 }}>
                  <h2 id="notifs" className="disp titre-s">
                    Notifs
                  </h2>
                  <a href={lien("preferences")} className="mono-b petit">
                    Régler
                  </a>
                </div>
                <ul style={{ listStyle: "none", margin: 0, padding: 0, fontSize: 14 }}>
                  <Notif tag={<span className="tag tag-rose">Baisse de prix</span>} texte="Cassette V2000 « Blade Runner » : 80 € → 65 €" quand="Il y a 2 h" />
                  <Notif tag={<span className="tag tag-jaune">Intérêt · Star Wars</span>} texte="Nouveau : Figurine Dark Vador Kenner 1978" quand="Il y a 5 h" />
                  <Notif
                    tag={
                      <span className="tag">
                        <Icone nom="coche" taille={14} />
                        Annonce validée
                      </span>
                    }
                    texte="Ta Game Boy DMG-01 est en ligne"
                    quand="Hier"
                    dernier
                  />
                </ul>
              </section>

              <section className="box bg-rose pad-s" aria-labelledby="noter">
                <h2 id="noter" className="disp titre-s">
                  Note le vendeur
                </h2>
                <p className="mono-b petit" style={{ margin: "4px 0 10px" }}>
                  Vinyle « Homework » · boutique Sillons
                </p>
                <div role="radiogroup" aria-label="Note sur 5" className="row" style={ecart(6)}>
                  {[1, 2, 3, 4, 5].map((n) => (
                    <button
                      key={n}
                      type="button"
                      role="radio"
                      aria-checked={note === n}
                      aria-label={`${n} étoile${n > 1 ? "s" : ""}`}
                      onClick={() => setNote(n)}
                      className="btn-icone"
                      style={n <= note ? { background: "var(--noir)", color: "var(--jaune)", width: 44, height: 44 } : { width: 44, height: 44 }}
                    >
                      <Icone nom="etoile" taille={24} />
                    </button>
                  ))}
                </div>
                <label htmlFor="commentaire" className="sr-only">
                  Commentaire
                </label>
                <textarea id="commentaire" className="champ" rows={3} style={{ marginTop: 10 }} placeholder="Ton avis (facultatif)" />
                <button type="button" className="btn" style={{ marginTop: 10 }}>
                  Publier
                </button>
              </section>
            </div>
          </div>
        </div>
      </div>
    </Page>
  );
}

function Stat({ libelle, valeur, classe = "" }: { libelle: string; valeur: string; classe?: string }) {
  return (
    <div className={`box pad-s ${classe}`}>
      <p className="mono-b petit">{libelle}</p>
      <p className="disp" style={{ fontSize: "clamp(40px, 3.6vw, 56px)", overflowWrap: "anywhere" }}>
        {valeur}
      </p>
    </div>
  );
}

function Notif({ tag, texte, quand, dernier = false }: { tag: ReactNode; texte: string; quand: string; dernier?: boolean }) {
  return (
    <li style={{ padding: "10px 0", borderBottom: dernier ? 0 : "2px solid var(--noir)" }}>
      {tag}
      <p style={{ marginTop: 6 }}>{texte}</p>
      <p className="mono-b" style={{ fontSize: 11 }}>
        {quand}
      </p>
    </li>
  );
}

function LigneTransaction({ t, vente }: { t: Transaction; vente: boolean }) {
  const classeTag = t.rose ? "tag tag-rose" : t.blanc ? "tag tag-blanc" : "tag";
  const { net } = calculerCommission(t.montant);
  return (
    <div className="row" style={{ ...ecart(14), padding: "16px 0", borderBottom: "var(--bord)" }}>
      <Photo style={{ width: 64, height: 64, flex: "none", border: "2px solid var(--noir)" }} />
      <div style={{ flex: "1 1 220px", minWidth: 0 }}>
        <div className="row" style={ecart(8)}>
          <strong>{t.titre}</strong>
          <span className={classeTag}>{t.statut}</span>
        </div>
        <p className="mono-b petit" style={{ marginTop: 2 }}>
          {t.detail}
        </p>
        <div style={{ display: "grid", gridTemplateColumns: "repeat(4, minmax(0, 1fr))", gap: 4, marginTop: 8 }} aria-label={`Étape ${t.etape} sur 4`} role="img">
          {[1, 2, 3, 4].map((n) => (
            <span key={n} style={{ height: 8, border: "2px solid var(--noir)", background: t.etape >= n ? "var(--noir)" : "var(--blanc)" }} />
          ))}
        </div>
      </div>
      <div className="stack" style={{ alignItems: "flex-end", ...ecart(6) }}>
        <span className="disp" style={{ fontSize: 28 }}>
          {formaterPrix(t.montant)}
        </span>
        {vente ? (
          <span className="mono-b" style={{ fontSize: 11 }}>
            Net : {formaterPrix(net)} (−5 %)
          </span>
        ) : null}
        <a href={lien("messagerie")} className="btn btn-s btn-blanc">
          {t.action}
        </a>
      </div>
    </div>
  );
}
