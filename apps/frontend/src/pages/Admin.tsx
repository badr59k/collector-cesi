import { Fragment, useCallback, useEffect, useRef, useState } from "react";
import { GaleriePhotos } from "../components/Galerie";
import { ErreurApi } from "../lib/api";
import {
  approuverAnnonce,
  listerAnnoncesEnAttente,
  messageErreur,
  refuserAnnonce,
  type Annonce,
  type DecisionModeration,
} from "../lib/annonces";
import { keycloak } from "../lib/keycloak";
import { formaterPrix } from "../lib/regles";
import { lien } from "../lib/router";
import { ecart } from "../lib/style";

/** Message affiche apres une decision : texte fixe, jamais de jeton ni de detail technique. */
type Retour =
  | { type: "succes"; texte: string }
  | { type: "erreur"; texte: string; actualiser: boolean; reconnexion: boolean };

const DECISIONS: Record<DecisionModeration, (id: number) => Promise<Annonce>> = {
  approuver: (id) => approuverAnnonce(id),
  refuser: (id) => refuserAnnonce(id),
};

function messageSession(erreur: ErreurApi): string | null {
  if (erreur.type === "non-authentifie") {
    return "Ta session a expiré ou tu n'es plus connecté. Reconnecte-toi pour continuer la modération.";
  }
  return null;
}

/** Erreur de chargement de la file. */
function messageListe(erreur: unknown): string {
  if (erreur instanceof ErreurApi) {
    const session = messageSession(erreur);
    if (session) return session;
    if (erreur.type === "interdit") return "Ton compte n'a pas les droits d'administration nécessaires pour modérer les annonces.";
  }
  return messageErreur(erreur);
}

/** Erreur d'une decision : l'action proposee depend de ce que l'on sait de l'etat reel. */
function retourErreur(erreur: unknown): Retour {
  if (!(erreur instanceof ErreurApi)) {
    return { type: "erreur", texte: "Une erreur inattendue est survenue. Actualise la file avant de réessayer.", actualiser: true, reconnexion: false };
  }
  const session = messageSession(erreur);
  if (session) {
    return { type: "erreur", texte: session, actualiser: false, reconnexion: true };
  }
  switch (erreur.type) {
    case "interdit":
      return {
        type: "erreur",
        texte: "Décision refusée : ton compte n'a pas les droits nécessaires, ou cette annonce t'appartient (un administrateur ne peut pas modérer sa propre annonce).",
        actualiser: false,
        reconnexion: false,
      };
    case "reseau":
      // La requete a pu atteindre le serveur : l'etat reel est inconnu.
      return {
        type: "erreur",
        texte: "Impossible de confirmer la décision : elle a peut-être été enregistrée. Actualise la file avant toute nouvelle tentative.",
        actualiser: true,
        reconnexion: false,
      };
    default:
      if (erreur.statut === 404) {
        return { type: "erreur", texte: "Cette annonce n'existe plus.", actualiser: true, reconnexion: false };
      }
      if (erreur.statut === 409) {
        return {
          type: "erreur",
          texte: "Cette annonce a déjà été traitée, peut-être par un autre administrateur.",
          actualiser: true,
          reconnexion: false,
        };
      }
      return { type: "erreur", texte: erreur.message, actualiser: true, reconnexion: false };
  }
}

export function Admin() {
  const [annonces, setAnnonces] = useState<Annonce[] | null>(null);
  const [chargement, setChargement] = useState(true);
  const [erreurListe, setErreurListe] = useState<unknown>(null);
  // Annonces dont la decision est confirmee par l'API : jamais reaffichees, meme si une
  // actualisation lancee avant la decision revient apres elle.
  const [traitees, setTraitees] = useState<ReadonlySet<number>>(new Set());
  const [enCours, setEnCours] = useState<ReadonlySet<number>>(new Set());
  const [apercu, setApercu] = useState<number | null>(null);
  const [retour, setRetour] = useState<Retour | null>(null);

  // Verrou synchrone : deux clics rapides ne lancent jamais deux decisions sur la meme annonce.
  const decisionsEnCours = useRef(new Set<number>());
  // Seule la derniere actualisation de la file peut mettre a jour l'affichage.
  const derniereActualisation = useRef(0);
  const actualisationCourante = useRef<AbortController | null>(null);

  /** Lance une lecture de la file ; la precedente est annulee et son resultat ignore. */
  const lancerActualisation = useCallback(() => {
    actualisationCourante.current?.abort();
    const controleur = new AbortController();
    actualisationCourante.current = controleur;
    const numero = ++derniereActualisation.current;

    listerAnnoncesEnAttente(controleur.signal).then(
      (liste) => {
        if (numero !== derniereActualisation.current || controleur.signal.aborted) return;
        setAnnonces(liste);
        setErreurListe(null);
        setChargement(false);
      },
      (erreur: unknown) => {
        if (numero !== derniereActualisation.current || controleur.signal.aborted) return;
        setErreurListe(erreur);
        setChargement(false);
      },
    );
  }, []);

  /** Actualisation demandee (bouton, apres une decision) : l'etat de chargement est affiche. */
  const actualiser = useCallback(() => {
    setChargement(true);
    lancerActualisation();
  }, [lancerActualisation]);

  // Premier chargement : l'etat initial est deja "chargement".
  useEffect(() => {
    lancerActualisation();
    return () => actualisationCourante.current?.abort();
  }, [lancerActualisation]);

  async function decider(annonce: Annonce, decision: DecisionModeration) {
    if (decisionsEnCours.current.has(annonce.id)) return;
    decisionsEnCours.current.add(annonce.id);
    setEnCours(new Set(decisionsEnCours.current));
    setRetour(null);

    try {
      const resultat = await DECISIONS[decision](annonce.id);
      // Retrait de la file uniquement apres confirmation de l'API.
      setTraitees((precedentes) => new Set(precedentes).add(resultat.id));
      setRetour({
        type: "succes",
        texte:
          decision === "approuver"
            ? `« ${resultat.titre} » est approuvée : elle est maintenant visible dans le catalogue.`
            : `« ${resultat.titre} » est refusée : elle reste invisible du catalogue.`,
      });
      actualiser();
    } catch (erreur) {
      setRetour(retourErreur(erreur));
    } finally {
      decisionsEnCours.current.delete(annonce.id);
      setEnCours(new Set(decisionsEnCours.current));
    }
  }

  const file = annonces?.filter((a) => !traitees.has(a.id)) ?? null;
  const utilisateur = keycloak.tokenParsed?.preferred_username;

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
          Modération <span className="tag">{file ? file.length : "—"}</span>
        </a>
        <a href={lien("accueil")} style={lienMenu}>
          Catalogue public
        </a>
        <p className="mono-b" style={{ padding: "14px 20px", fontSize: 11 }}>
          Signalements, utilisateurs et statistiques : bientôt disponibles.
        </p>
        {typeof utilisateur === "string" && utilisateur ? (
          <p className="mono-b" style={{ marginTop: "auto", padding: 20, fontSize: 11 }}>
            Connecté : {utilisateur}
          </p>
        ) : null}
      </nav>

      <main id="contenu" className="stack" style={{ flex: "999 1 760px", minWidth: 0, padding: 32, ...ecart(28) }}>
        <div>
          <h1 className="disp" style={{ fontSize: "clamp(48px, 5vw, 80px)" }}>
            Modération<span className="point">.</span>
          </h1>
          <p className="mono-b" style={{ marginTop: 8 }}>
            Annonces en attente de validation avant leur publication dans le catalogue
          </p>
        </div>

        <div className="grid-stats">
          <div className="box pad-s">
            <p className="mono-b petit">En attente</p>
            <p className="disp" style={{ fontSize: 56 }} data-testid="total-en-attente">
              {file ? file.length : "—"}
            </p>
          </div>
          <div className="box pad-s bg-noir">
            <p className="mono-b petit">Traitées pendant cette session</p>
            <p className="disp" style={{ fontSize: 56 }}>
              {traitees.size}
            </p>
          </div>
        </div>

        <section className="box" aria-labelledby="file" aria-busy={chargement}>
          <div className="row between" style={{ padding: "14px 16px", borderBottom: "var(--bord)" }}>
            <h2 id="file" className="disp titre-s">
              File de modération
            </h2>
            <button type="button" className="btn btn-s btn-blanc" onClick={actualiser} disabled={chargement}>
              {chargement ? "Actualisation…" : "Actualiser"}
            </button>
          </div>

          {retour?.type === "succes" ? (
            <p role="status" className="bg-noir mono-b" style={{ padding: "10px 16px" }}>
              {retour.texte}
            </p>
          ) : null}
          {retour?.type === "erreur" ? (
            <div role="alert" className="bg-rose" style={{ padding: "12px 16px", borderBottom: "var(--bord)" }}>
              <p style={{ fontWeight: 700 }}>{retour.texte}</p>
              <div className="row" style={{ ...ecart(8), marginTop: 8 }}>
                {retour.actualiser ? (
                  <button type="button" className="btn btn-s" onClick={actualiser} disabled={chargement}>
                    Actualiser la file
                  </button>
                ) : null}
                {retour.reconnexion ? (
                  <button
                    type="button"
                    className="btn btn-s btn-blanc"
                    onClick={() => {
                      void keycloak.login({ redirectUri: `${window.location.origin}${window.location.pathname}${lien("admin")}` });
                    }}
                  >
                    Se reconnecter
                  </button>
                ) : null}
              </div>
            </div>
          ) : null}

          {erreurListe !== null ? (
            <div role="alert" className="pad-s stack" style={{ borderBottom: "var(--bord)", ...ecart(10) }}>
              <p style={{ fontWeight: 700 }}>
                {file ? "Actualisation impossible : la file affichée n'est peut-être plus à jour." : "File de modération indisponible."}
              </p>
              <p>{messageListe(erreurListe)}</p>
              <div>
                <button type="button" className="btn btn-s" onClick={actualiser} disabled={chargement}>
                  Réessayer
                </button>
              </div>
            </div>
          ) : null}

          {file === null && chargement ? (
            <p role="status" className="mono-b" style={{ padding: "16px" }}>
              Chargement des annonces en attente…
            </p>
          ) : null}

          {file !== null && file.length === 0 ? (
            <p className="mono-b" style={{ padding: "16px" }}>
              Aucune annonce en attente : la file est vide.
            </p>
          ) : null}

          {file !== null && file.length > 0 ? (
            <div className="table-scroll">
              <table className="tableau" style={{ minWidth: 760 }}>
                <thead>
                  <tr>
                    <th scope="col" style={{ paddingLeft: 16 }}>
                      Annonce
                    </th>
                    <th scope="col">Description</th>
                    <th scope="col">Prix</th>
                    <th scope="col">Statut</th>
                    <th scope="col">
                      <span className="sr-only">Actions</span>
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {file.map((a) => {
                    const occupee = enCours.has(a.id);
                    const ouvert = apercu === a.id;
                    return (
                      <Fragment key={a.id}>
                        <tr aria-busy={occupee}>
                          <td style={{ paddingLeft: 16, maxWidth: 240 }}>
                            <strong style={{ overflowWrap: "anywhere" }}>{a.titre}</strong>
                            <p className="mono" style={{ fontSize: 11 }}>
                              Annonce n° {a.id}
                            </p>
                          </td>
                          <td style={{ maxWidth: 320 }}>
                            <p style={{ overflow: "hidden", textOverflow: "ellipsis", whiteSpace: "nowrap" }}>{a.description}</p>
                          </td>
                          <td className="disp" style={{ fontSize: 22, whiteSpace: "nowrap" }}>
                            {formaterPrix(a.prix)}
                          </td>
                          <td>
                            <span className="tag tag-blanc">{a.statut}</span>
                          </td>
                          <td style={{ paddingRight: 16 }}>
                            <div className="row end" style={{ ...ecart(6), flexWrap: "nowrap" }}>
                              <button
                                type="button"
                                className="btn btn-s btn-blanc"
                                aria-expanded={ouvert}
                                aria-controls={`apercu-${a.id}`}
                                aria-label={`${ouvert ? "Masquer l'aperçu de" : "Voir l'aperçu de"} ${a.titre}`}
                                onClick={() => setApercu(ouvert ? null : a.id)}
                              >
                                {ouvert ? "Masquer" : "Voir"}
                              </button>
                              <button
                                type="button"
                                className="btn btn-s"
                                disabled={occupee}
                                onClick={() => void decider(a, "approuver")}
                                aria-label={`Approuver ${a.titre}`}
                              >
                                Approuver
                              </button>
                              <button
                                type="button"
                                className="btn btn-s btn-rose"
                                disabled={occupee}
                                onClick={() => void decider(a, "refuser")}
                                aria-label={`Refuser ${a.titre}`}
                              >
                                Refuser
                              </button>
                            </div>
                            {occupee ? (
                              <p className="mono-b petit" style={{ marginTop: 6, textAlign: "right" }}>
                                Décision en cours…
                              </p>
                            ) : null}
                          </td>
                        </tr>
                        {ouvert ? (
                          <tr id={`apercu-${a.id}`}>
                            <td colSpan={5} style={{ padding: 16, background: "var(--blanc)" }}>
                              <ApercuAnnonce annonce={a} />
                            </td>
                          </tr>
                        ) : null}
                      </Fragment>
                    );
                  })}
                </tbody>
              </table>
            </div>
          ) : null}
        </section>
      </main>
    </div>
  );
}

/**
 * Apercu complet avant decision. L'annonce EN_ATTENTE n'est pas lisible sur la fiche publique
 * (404 avant approbation) : elle est donc affichee ici, a partir de la file. Ses photos sont
 * privees : elles sont lues avec le jeton de l'administrateur, jamais par une URL publique.
 */
function ApercuAnnonce({ annonce }: { annonce: Annonce }) {
  return (
    <section aria-label={`Aperçu de ${annonce.titre}`} className="split" style={ecart(20)}>
      <div className="main stack" style={ecart(10)}>
        <GaleriePhotos annonceId={annonce.id} titre={annonce.titre} authentifie etiquette={`Photos de « ${annonce.titre} »`} />
        <p className="mono-b petit">Aperçu · annonce n° {annonce.id}</p>
        <h3 className="disp" style={{ fontSize: 34, overflowWrap: "anywhere" }}>
          {annonce.titre}
        </h3>
        <p style={{ maxWidth: "68ch", whiteSpace: "pre-line", overflowWrap: "anywhere" }}>{annonce.description}</p>
      </div>
      <div className="side stack" style={ecart(10)}>
        <span className="disp bg-noir" style={{ fontSize: 44, padding: "4px 12px 0", alignSelf: "flex-start" }}>
          {formaterPrix(annonce.prix)}
        </span>
        <span className="tag tag-blanc" style={{ alignSelf: "flex-start" }}>
          {annonce.statut}
        </span>
        <p className="mono-b petit">Vendeur et livraison ne sont pas encore renseignés sur les annonces.</p>
      </div>
    </section>
  );
}
