import { useState, type FormEvent } from "react";
import { Icone } from "../components/Icone";
import { Page, Photo } from "../components/Layout";
import { detecterCoordonnees, LIBELLES_COORDONNEES, type Coordonnee } from "../lib/regles";
import { lien } from "../lib/router";
import { ecart } from "../lib/style";

type Message = { moi: boolean; texte: string };

const DEBUT: Message[] = [
  { moi: true, texte: "Salut, la cape est bien d'origine ?" },
  { moi: false, texte: "Salut ! Oui, cape et blaster d'origine. Je peux ajouter une photo en gros plan." },
  { moi: true, texte: "Top. Tu expédies sous combien de jours ?" },
  { moi: false, texte: "Sous 3 jours ouvrés, Colissimo suivi, double carton." },
];

const CONVERSATIONS = [
  { nom: "Galaxie 80", apercu: "Boba Fett · oui, la cape…", heure: "14:02", actif: true },
  { nom: "Léa P. · acheteuse", apercu: "Game Boy · tu l'envoies quand ?", nonLus: 1 },
  { nom: "Sillons", apercu: "Homework · merci !", heure: "Lun." },
];

export function Messagerie() {
  const [messages, setMessages] = useState<Message[]>(DEBUT);
  const [brouillon, setBrouillon] = useState("");
  const [bloque, setBloque] = useState<Coordonnee | null>(null);

  function envoyer(e: FormEvent) {
    e.preventDefault();
    const texte = brouillon.trim();
    if (!texte) return;
    const trouve = detecterCoordonnees(texte);
    if (trouve) {
      setBloque(trouve);
      return;
    }
    setMessages([...messages, { moi: true, texte }]);
    setBrouillon("");
    setBloque(null);
  }

  return (
    <Page>
      <div className="wrap page">
        <h1 className="disp" style={{ fontSize: "clamp(48px, 5vw, 72px)", marginBottom: 20 }}>
          Messages<span className="point">.</span>
        </h1>
        <div className="box" style={{ display: "flex", flexWrap: "wrap", minHeight: 700 }}>
          <aside aria-label="Conversations" style={{ flex: "1 1 300px", maxWidth: 380, borderRight: "var(--bord)" }}>
            <div style={{ padding: 14, borderBottom: "var(--bord)" }}>
              <label htmlFor="chercher-conv" className="sr-only">
                Rechercher une conversation
              </label>
              <input id="chercher-conv" className="champ" style={{ height: 44 }} placeholder="Rechercher…" />
            </div>
            {CONVERSATIONS.map((c) => (
              <a
                key={c.nom}
                href={lien("messagerie")}
                aria-current={c.actif ? "true" : undefined}
                className={c.actif ? "bg-noir row" : "row"}
                style={{ ...ecart(12), flexWrap: "nowrap", padding: 14, borderBottom: "var(--bord)", textDecoration: "none" }}
              >
                <Photo style={{ width: 52, height: 52, flex: "none", border: "2px solid currentColor" }} />
                <div style={{ flex: 1, minWidth: 0 }}>
                  <div className="row between">
                    <span className="disp" style={{ fontSize: 20 }}>
                      {c.nom}
                    </span>
                    {c.nonLus ? <span className="tag tag-rose">{c.nonLus}</span> : <span className="mono" style={{ fontSize: 11 }}>{c.heure}</span>}
                  </div>
                  <p className="mono-b petit" style={{ whiteSpace: "nowrap", overflow: "hidden", textOverflow: "ellipsis" }}>
                    {c.apercu}
                  </p>
                </div>
              </a>
            ))}
          </aside>

          <section aria-label="Conversation avec Galaxie 80" style={{ flex: "999 1 480px", minWidth: 0, display: "flex", flexDirection: "column" }}>
            <div className="row bg-jaune" style={{ ...ecart(12), padding: "14px 18px", borderBottom: "var(--bord)" }}>
              <Photo style={{ width: 56, height: 56, flex: "none", border: "2px solid var(--noir)" }} />
              <div style={{ flex: "1 1 200px" }}>
                <div className="row" style={ecart(8)}>
                  <span className="disp" style={{ fontSize: 24 }}>
                    Boba Fett Kenner 1979
                  </span>
                  <span className="tag tag-blanc">Galaxie 80 · particulier</span>
                </div>
                <p className="mono-b">420 € + 8,90 € de port</p>
              </div>
              <a href={lien("article")} className="btn btn-s btn-blanc">
                Annonce
              </a>
              <a href={lien("paiement")} className="btn btn-s">
                Acheter
              </a>
              <button type="button" className="btn btn-s btn-blanc" aria-label="Signaler cette conversation">
                ⚑ Signaler
              </button>
            </div>

            <div role="log" aria-live="polite" className="stack" style={{ flex: 1, padding: 20, background: "var(--blanc)", ...ecart(12) }}>
              <p className="mono-b" style={{ alignSelf: "center", textAlign: "center", maxWidth: 560, fontSize: 11, border: "2px dashed var(--noir)", padding: "8px 12px", marginBottom: 8 }}>
                Conversation protégée par Collector. Emails, numéros et paiements externes sont bloqués automatiquement. Les modérateurs peuvent lire ce fil en cas de signalement.
              </p>
              {messages.map((m, i) => (
                <p key={i} className={m.moi ? "bulle bulle-moi" : "bulle bulle-eux"}>
                  {m.texte}
                </p>
              ))}
            </div>

            <form onSubmit={envoyer} className="stack" style={{ borderTop: "var(--bord)", padding: "14px 18px", background: "var(--blanc)", ...ecart(10) }}>
              {bloque ? (
                <div role="alert" className="row bg-rose" style={{ ...ecart(10), flexWrap: "nowrap", alignItems: "flex-start", padding: "12px 14px", border: "var(--bord)", fontSize: 14 }}>
                  <Icone nom="alerte" />
                  <span>
                    <strong className="mono">MESSAGE BLOQUÉ.</strong> Il semble contenir {LIBELLES_COORDONNEES[bloque]}. Tous les échanges et paiements se font sur Collector.
                  </span>
                </div>
              ) : null}
              <div className="groupe-champ">
                <label htmlFor="message" className="sr-only">
                  Ton message
                </label>
                <input id="message" className="champ" value={brouillon} onChange={(e) => setBrouillon(e.target.value)} placeholder="Écris ton message…" autoComplete="off" />
                <button type="submit" className="btn">
                  Envoyer
                </button>
              </div>
            </form>
          </section>
        </div>
      </div>
    </Page>
  );
}
