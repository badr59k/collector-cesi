import { useRef, useState, type FormEvent } from "react";
import { Page, Photo } from "../components/Layout";
import { ErreurApi } from "../lib/api";
import {
  creerAnnonce,
  DESCRIPTION_MAX,
  lirePrix,
  TITRE_MAX,
  validerSaisie,
  type Annonce,
  type SaisieAnnonce,
} from "../lib/annonces";
import { keycloak } from "../lib/keycloak";
import { calculerCommission, formaterPrix, TAUX_COMMISSION } from "../lib/regles";
import { lien } from "../lib/router";
import { ecart } from "../lib/style";

const SAISIE_VIDE: SaisieAnnonce = { titre: "", description: "", prix: "" };

type ChampSaisie = keyof SaisieAnnonce;

/** Erreur d'envoi a afficher : message fixe, jamais de jeton ni de detail technique. */
type ErreurEnvoi = { message: string; reconnexion: boolean };

function erreurEnvoi(erreur: unknown): ErreurEnvoi {
  if (erreur instanceof ErreurApi) {
    switch (erreur.type) {
      case "reseau":
        // La requete a pu atteindre le serveur avant la coupure : on ne peut pas affirmer l'echec.
        return { message: "Impossible de confirmer l'enregistrement de ton annonce. Elle a peut-être été créée. Vérifie avant de réessayer.", reconnexion: false };
      case "non-authentifie":
        return { message: "Ta session a expiré ou tu n'es plus connecté. Reconnecte-toi pour publier ton annonce.", reconnexion: true };
      case "interdit":
        return { message: "Ton compte n'a pas les droits de vendeur nécessaires pour publier une annonce.", reconnexion: false };
      default:
        if (erreur.statut === 400) {
          return { message: "Le serveur a refusé l'annonce. Vérifie le titre, la description et le prix, puis réessaie.", reconnexion: false };
        }
        return { message: erreur.message, reconnexion: false };
    }
  }
  return { message: "Une erreur inattendue est survenue. Ton annonce n'a pas été envoyée : réessaie.", reconnexion: false };
}

export function Vendre() {
  const [saisie, setSaisie] = useState<SaisieAnnonce>(SAISIE_VIDE);
  const [touches, setTouches] = useState<Partial<Record<ChampSaisie, boolean>>>({});
  const [envoiEnCours, setEnvoiEnCours] = useState(false);
  const [erreur, setErreur] = useState<ErreurEnvoi | null>(null);
  const [creee, setCreee] = useState<Annonce | null>(null);
  // Verrou synchrone : un double clic ne peut pas lancer deux creations avant le rendu suivant.
  const envoiVerrouille = useRef(false);

  const { annonce, erreurs } = validerSaisie(saisie);
  // Prix lu des que sa saisie est valide, meme si le reste du formulaire ne l'est pas encore.
  const prixLu = lirePrix(saisie.prix);
  const montant = "prix" in prixLu ? prixLu.prix : null;
  const { commission, net } = calculerCommission(montant ?? 0);

  function modifier(champ: ChampSaisie, valeur: string) {
    setSaisie((precedente) => ({ ...precedente, [champ]: valeur }));
    setErreur(null);
  }

  function quitter(champ: ChampSaisie) {
    setTouches((precedents) => ({ ...precedents, [champ]: true }));
  }

  /** Message d'un champ, affiche une fois le champ quitte (pas pendant la premiere saisie). */
  function erreurDe(champ: ChampSaisie): string | undefined {
    return touches[champ] ? erreurs[champ] : undefined;
  }

  async function soumettre(evenement: FormEvent<HTMLFormElement>) {
    evenement.preventDefault();
    if (!annonce || envoiVerrouille.current) {
      setTouches({ titre: true, description: true, prix: true });
      return;
    }
    envoiVerrouille.current = true;
    setEnvoiEnCours(true);
    setErreur(null);
    try {
      setCreee(await creerAnnonce(annonce));
      setSaisie(SAISIE_VIDE);
      setTouches({});
    } catch (e) {
      setErreur(erreurEnvoi(e));
    } finally {
      envoiVerrouille.current = false;
      setEnvoiEnCours(false);
    }
  }

  function nouvelleAnnonce() {
    setCreee(null);
    setErreur(null);
  }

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
          Chaque annonce est vérifiée par un administrateur avant d'apparaître dans le catalogue.
        </p>

        {creee ? (
          <Confirmation annonce={creee} onNouvelle={nouvelleAnnonce} />
        ) : (
          <form className="split" noValidate onSubmit={(e) => void soumettre(e)} aria-busy={envoiEnCours}>
            <div className="main stack" style={ecart(28)}>
              <section className="box pad grid-2" aria-labelledby="etape-description">
                <h2 id="etape-description" className="disp titre-s full">
                  1. Ton annonce
                </h2>
                <div className="full">
                  <label className="label" htmlFor="titre">
                    Titre
                  </label>
                  <input
                    id="titre"
                    className="champ"
                    value={saisie.titre}
                    placeholder="Ex. : Super Nintendo PAL + 2 manettes d'origine"
                    onChange={(e) => modifier("titre", e.target.value)}
                    onBlur={() => quitter("titre")}
                    aria-invalid={erreurDe("titre") ? true : undefined}
                    aria-describedby="aide-titre erreur-titre"
                    disabled={envoiEnCours}
                    required
                  />
                  <p id="aide-titre" className="aide">
                    {saisie.titre.trim().length} / {TITRE_MAX} caractères
                  </p>
                  <MessageChamp id="erreur-titre" message={erreurDe("titre")} />
                </div>
                <div className="full">
                  <label className="label" htmlFor="description">
                    Description
                  </label>
                  <textarea
                    id="description"
                    className="champ"
                    rows={5}
                    value={saisie.description}
                    placeholder="Ex. : Console de 1992, testée et fonctionnelle, livrée avec ses 2 manettes et son alimentation."
                    onChange={(e) => modifier("description", e.target.value)}
                    onBlur={() => quitter("description")}
                    aria-invalid={erreurDe("description") ? true : undefined}
                    aria-describedby="aide-description erreur-description"
                    disabled={envoiEnCours}
                    required
                  />
                  <p id="aide-description" className="aide">
                    {saisie.description.trim().length} / {DESCRIPTION_MAX} caractères. Évite d'y mettre un email ou un numéro de téléphone.
                  </p>
                  <MessageChamp id="erreur-description" message={erreurDe("description")} />
                </div>
              </section>

              <section className="box pad grid-2" aria-labelledby="etape-prix">
                <h2 id="etape-prix" className="disp titre-s full">
                  2. Prix
                </h2>
                <div className="full">
                  <label className="label" htmlFor="prix">
                    Prix de vente (€)
                  </label>
                  <input
                    id="prix"
                    className="champ"
                    inputMode="decimal"
                    value={saisie.prix}
                    placeholder="Ex. : 120 ou 79,90"
                    onChange={(e) => modifier("prix", e.target.value)}
                    onBlur={() => quitter("prix")}
                    aria-invalid={erreurDe("prix") ? true : undefined}
                    aria-describedby="erreur-prix"
                    disabled={envoiEnCours}
                    required
                    style={{ fontSize: 20 }}
                  />
                  <MessageChamp id="erreur-prix" message={erreurDe("prix")} />
                </div>
                <dl className="full bg-noir" style={{ margin: 0, padding: "16px 18px", display: "grid", gridTemplateColumns: "1fr auto", gap: "6px 16px", alignItems: "baseline" }}>
                  <dt className="mono-b">Prix affiché</dt>
                  <dd className="mono" style={{ margin: 0 }} data-testid="prix-affiche">
                    {montant === null ? "—" : formaterPrix(montant)}
                  </dd>
                  <dt className="mono-b">Commission prévue {TAUX_COMMISSION * 100} %</dt>
                  <dd className="mono" style={{ margin: 0 }}>
                    − {formaterPrix(commission)}
                  </dd>
                  <dt className="disp" style={{ fontSize: 28 }}>
                    Net estimé
                  </dt>
                  <dd className="disp point" style={{ margin: 0, fontSize: 44 }} data-testid="net-vendeur">
                    {formaterPrix(net)}
                  </dd>
                </dl>
                <p className="aide full" style={{ margin: 0 }}>
                  Estimation indicative : le paiement en ligne n'est pas encore ouvert, rien n'est prélevé aujourd'hui.
                </p>
              </section>

              <section className="flat pad" style={{ borderStyle: "dashed" }} aria-labelledby="a-venir">
                <h2 id="a-venir" className="disp titre-s" style={{ marginBottom: 10 }}>
                  Bientôt disponible
                </h2>
                <p className="mono-b petit" style={{ marginBottom: 10 }}>
                  Ces informations ne peuvent pas encore être ajoutées à une annonce :
                </p>
                <ul className="mono-b stack" style={{ listStyle: "none", margin: 0, padding: 0, ...ecart(6) }}>
                  <li>Photos</li>
                  <li>Boutique, rayon et état de l'objet</li>
                  <li>Frais de port et livraison</li>
                </ul>
              </section>
            </div>

            <aside className="side stack" style={ecart(28)}>
              <section className="box bg-rose pad-s" aria-labelledby="verifications">
                <h2 id="verifications" className="disp titre-s">
                  Avant l'envoi
                </h2>
                <p className="mono-b petit" style={{ margin: "4px 0 10px" }}>
                  Les mêmes règles que le serveur Collector
                </p>
                <ul className="stack" style={{ listStyle: "none", margin: 0, padding: 0, ...ecart(8) }}>
                  {(
                    [
                      [`Titre renseigné, ${TITRE_MAX} caractères maximum`, !erreurs.titre],
                      [`Description renseignée, ${DESCRIPTION_MAX} caractères maximum`, !erreurs.description],
                      ["Prix supérieur à 0 €, 2 décimales maximum", !erreurs.prix],
                    ] as Array<[string, boolean]>
                  ).map(([libelle, ok]) => (
                    <li
                      key={libelle}
                      className={ok ? "row" : "row bg-noir"}
                      style={{ ...ecart(8), flexWrap: "nowrap", alignItems: "flex-start", padding: "8px 10px", border: "var(--bord)", background: ok ? "var(--blanc)" : undefined, fontSize: 14 }}
                    >
                      <span className="mono" style={{ fontWeight: 700, width: 34, flex: "none" }} aria-hidden="true">
                        {ok ? "[OK]" : "[..]"}
                      </span>
                      <span>
                        <span className="sr-only">{ok ? "Validé : " : "À compléter : "}</span>
                        {libelle}
                      </span>
                    </li>
                  ))}
                </ul>

                {erreur ? (
                  <div role="alert" className="box" style={{ marginTop: 14, padding: "12px 14px", background: "var(--blanc)" }}>
                    <p style={{ fontWeight: 700 }}>{erreur.message}</p>
                    {erreur.reconnexion ? (
                      <button
                        type="button"
                        className="btn btn-blanc"
                        style={{ marginTop: 10 }}
                        onClick={() => {
                          void keycloak.login({ redirectUri: `${window.location.origin}${window.location.pathname}${lien("vendre")}` });
                        }}
                      >
                        Se reconnecter
                      </button>
                    ) : null}
                  </div>
                ) : null}

                <button type="submit" className="btn btn-plein" style={{ marginTop: 14, minHeight: 56 }} disabled={!annonce || envoiEnCours}>
                  {envoiEnCours ? "Envoi en cours…" : "Soumettre l'annonce"}
                </button>
                <p role="status" className="sr-only">
                  {envoiEnCours ? "Envoi de l'annonce en cours." : ""}
                </p>
                <p className="mono" style={{ fontSize: 11, marginTop: 10, textTransform: "uppercase" }}>
                  Après l'envoi, ton annonce reste en attente jusqu'à sa validation par un administrateur.
                </p>
              </section>

              <section className="box pad-s tilt-d" aria-labelledby="apercu">
                <h2 id="apercu" className="mono-b petit" style={{ marginBottom: 10 }}>
                  Aperçu dans le catalogue
                </h2>
                <Photo libelle="Photo à venir" format="4 / 3" style={{ border: "var(--bord)" }} />
                <div className="stack" style={{ paddingTop: 10, ...ecart(6) }}>
                  <span className="tag tag-blanc" style={{ alignSelf: "flex-start" }}>
                    En attente de validation
                  </span>
                  <strong style={{ overflowWrap: "anywhere" }}>{saisie.titre.trim() || "Titre de ton annonce"}</strong>
                  <span className="disp" style={{ fontSize: 30 }}>
                    {montant === null ? "— €" : formaterPrix(montant)}
                  </span>
                </div>
              </section>
            </aside>
          </form>
        )}
      </div>
    </Page>
  );
}

function MessageChamp({ id, message }: { id: string; message: string | undefined }) {
  return (
    <p id={id} className="mono-b petit" style={{ marginTop: 6 }}>
      {message ? (
        <span className="bg-noir" style={{ display: "inline-block", padding: "2px 8px" }}>
          {message}
        </span>
      ) : null}
    </p>
  );
}

function Confirmation({ annonce, onNouvelle }: { annonce: Annonce; onNouvelle: () => void }) {
  return (
    <section role="status" className="box bg-rose pad stack" style={{ maxWidth: 760, ...ecart(16) }} aria-labelledby="annonce-envoyee">
      <h2 id="annonce-envoyee" className="disp titre-m">
        Annonce envoyée<span className="point">.</span>
      </h2>
      <dl className="flat" style={{ margin: 0, display: "grid", gridTemplateColumns: "minmax(120px, 200px) 1fr", background: "var(--blanc)" }}>
        <dt className="mono-b petit" style={{ padding: "10px 14px", borderBottom: "var(--bord)", borderRight: "var(--bord)" }}>
          Réf. annonce
        </dt>
        <dd style={{ margin: 0, padding: "10px 14px", borderBottom: "var(--bord)" }}>n° {annonce.id}</dd>
        <dt className="mono-b petit" style={{ padding: "10px 14px", borderBottom: "var(--bord)", borderRight: "var(--bord)" }}>
          Titre
        </dt>
        <dd style={{ margin: 0, padding: "10px 14px", borderBottom: "var(--bord)", overflowWrap: "anywhere" }}>{annonce.titre}</dd>
        <dt className="mono-b petit" style={{ padding: "10px 14px", borderRight: "var(--bord)" }}>
          Statut
        </dt>
        <dd style={{ margin: 0, padding: "10px 14px" }}>
          <span className="tag">{annonce.statut}</span>
        </dd>
      </dl>
      <p>
        Ton annonce est <strong>en attente de validation</strong>. Elle doit être approuvée par un administrateur Collector avant
        d'apparaître dans le catalogue : elle n'y est pas encore visible.
      </p>
      <div className="row" style={ecart(12)}>
        <button type="button" className="btn" onClick={onNouvelle}>
          Créer une autre annonce
        </button>
        <a href={lien("accueil")} className="btn btn-blanc">
          Retour au catalogue
        </a>
      </div>
    </section>
  );
}
