import { useCallback, useEffect, useRef, useState, type ChangeEvent, type FormEvent } from "react";
import { DiagnosticApi } from "../components/DiagnosticApi";
import { NavEspace, Page } from "../components/Layout";
import { ErreurApi } from "../lib/api";
import {
  DESCRIPTION_MAX,
  listerMesAnnonces,
  messageErreur,
  modifierAnnonce,
  supprimerAnnonce,
  TITRE_MAX,
  validerSaisie,
  type Annonce,
  type SaisieAnnonce,
} from "../lib/annonces";
import { keycloak } from "../lib/keycloak";
import {
  ACCEPT_PHOTOS,
  ajouterPhoto,
  chargerContenuPhoto,
  erreurPhoto,
  estFichierRefuse,
  listerPhotos,
  PHOTOS_MAX,
  supprimerPhoto,
  trierSelection,
  type PhotoAnnonce,
} from "../lib/photos";
import { useChargement } from "../lib/useChargement";
import { formaterPrix } from "../lib/regles";
import { lien } from "../lib/router";
import { ecart } from "../lib/style";

/** Libelle et style de chaque statut renvoye par l'API. */
const STATUTS: Record<string, { libelle: string; classe: string }> = {
  EN_ATTENTE: { libelle: "En attente de validation", classe: "tag tag-blanc" },
  PUBLIEE: { libelle: "Publiée", classe: "tag" },
  REFUSEE: { libelle: "Refusée", classe: "tag tag-rose" },
};

type ChampSaisie = keyof SaisieAnnonce;

/** Edition en cours : la saisie est independante de la liste, qu'une actualisation n'ecrase pas. */
type Edition = { id: number; statutInitial: string; saisie: SaisieAnnonce; touches: Partial<Record<ChampSaisie, boolean>> };

/** Message apres une action : texte fixe, jamais de jeton ni de detail technique. */
type Retour =
  | { type: "succes"; texte: string }
  | { type: "erreur"; texte: string; actualiser: boolean; reconnexion: boolean };

/** Prix en texte francais pour preremplir le formulaire (79.9 -> « 79,90 »). */
function prixEnSaisie(prix: number): string {
  return prix.toFixed(2).replace(".", ",");
}

/** Prenom ou identifiant Keycloak, s'il est present dans le jeton ; rien sinon. */
function nomUtilisateur(): string | null {
  const jeton = keycloak.tokenParsed as Record<string, unknown> | undefined;
  for (const claim of ["given_name", "preferred_username"]) {
    const valeur = jeton?.[claim];
    if (typeof valeur === "string" && valeur.trim()) return valeur.trim();
  }
  return null;
}

function messageListe(erreur: unknown): string {
  if (erreur instanceof ErreurApi && erreur.type === "non-authentifie") {
    return "Ta session a expiré ou tu n'es plus connecté. Reconnecte-toi pour retrouver tes annonces.";
  }
  if (erreur instanceof ErreurApi && erreur.type === "interdit") {
    return "Ton compte n'a pas les droits de vendeur nécessaires pour consulter ces annonces.";
  }
  return messageErreur(erreur);
}

/** Erreur d'une modification ou d'une suppression : on ne promet jamais un etat que l'on ignore. */
function retourErreur(erreur: unknown, action: "modification" | "suppression"): Retour {
  const erreurRetour = (texte: string, actualiser = true, reconnexion = false): Retour => ({ type: "erreur", texte, actualiser, reconnexion });
  if (!(erreur instanceof ErreurApi)) {
    return erreurRetour("Une erreur inattendue est survenue. Actualise tes annonces avant de réessayer.");
  }
  switch (erreur.type) {
    case "non-authentifie":
      return erreurRetour("Ta session a expiré ou tu n'es plus connecté. Reconnecte-toi, puis réessaie.", false, true);
    case "interdit":
      return erreurRetour("Action refusée : ton compte n'a pas les droits nécessaires.", false);
    case "reseau":
      return erreurRetour(
        action === "modification"
          ? "Impossible de confirmer la modification : elle a peut-être été enregistrée. Actualise tes annonces avant de réessayer."
          : "Impossible de confirmer la suppression : elle a peut-être été appliquée. Actualise tes annonces avant de réessayer.",
      );
    default:
      if (erreur.statut === 400) {
        return erreurRetour("Le serveur a refusé les données. Vérifie le titre, la description et le prix, puis réessaie.", false);
      }
      if (erreur.statut === 404) {
        return erreurRetour("Cette annonce est introuvable ou n'est plus accessible.");
      }
      if (erreur.statut !== undefined && erreur.statut >= 500) {
        return erreurRetour(`Erreur du serveur Collector (${erreur.statut}). Actualise tes annonces, puis réessaie dans quelques instants.`);
      }
      return erreurRetour(erreur.message);
  }
}

export function Espace() {
  const nom = nomUtilisateur();
  const estVendeur = keycloak.hasRealmRole("SELLER") || keycloak.hasRealmRole("ADMIN");

  return (
    <Page>
      <div className="wrap split page">
        <NavEspace actif="espace" />

        <div className="main stack" style={ecart(28)}>
          <div className="row between" style={{ alignItems: "flex-end" }}>
            <div>
              <p className="mono-b" style={{ marginBottom: 6 }}>
                {nom ? `Bienvenue, ${nom}` : "Bienvenue"}
              </p>
              <h1 className="disp titre-l">
                Ton QG<span className="point">.</span>
              </h1>
            </div>
            {estVendeur ? (
              <a href={lien("vendre")} className="btn btn-rose">
                + Mettre en vente
              </a>
            ) : null}
          </div>

          {estVendeur ? (
            <MesAnnonces />
          ) : (
            <section className="box pad-s stack" aria-labelledby="mes-annonces" style={ecart(10)}>
              <h2 id="mes-annonces" className="disp titre-s">
                Mes annonces
              </h2>
              <p>La gestion des annonces est réservée aux comptes vendeurs.</p>
            </section>
          )}

          {/* Diagnostic temporaire, absent du build de production. */}
          {import.meta.env.DEV ? <DiagnosticApi /> : null}
        </div>
      </div>
    </Page>
  );
}

function MesAnnonces() {
  const [annonces, setAnnonces] = useState<Annonce[] | null>(null);
  const [chargement, setChargement] = useState(true);
  const [erreurListe, setErreurListe] = useState<unknown>(null);
  const [edition, setEdition] = useState<Edition | null>(null);
  const [aSupprimer, setASupprimer] = useState<number | null>(null);
  const [enCours, setEnCours] = useState<ReadonlySet<number>>(new Set());
  const [retour, setRetour] = useState<Retour | null>(null);

  // Verrou synchrone par annonce : pas de double envoi ni d'actions concurrentes sur une annonce.
  const actionsEnCours = useRef(new Set<number>());
  // Seule la derniere lecture de la liste peut mettre a jour l'affichage.
  const derniereLecture = useRef(0);
  const lectureCourante = useRef<AbortController | null>(null);

  const lancerLecture = useCallback(() => {
    lectureCourante.current?.abort();
    const controleur = new AbortController();
    lectureCourante.current = controleur;
    const numero = ++derniereLecture.current;

    listerMesAnnonces(controleur.signal).then(
      (liste) => {
        if (numero !== derniereLecture.current || controleur.signal.aborted) return;
        setAnnonces(liste);
        setErreurListe(null);
        setChargement(false);
      },
      (erreur: unknown) => {
        if (numero !== derniereLecture.current || controleur.signal.aborted) return;
        setErreurListe(erreur);
        setChargement(false);
      },
    );
  }, []);

  /** Relecture demandee (bouton, apres une action) : l'etat de chargement est affiche. */
  const actualiser = useCallback(() => {
    setChargement(true);
    lancerLecture();
  }, [lancerLecture]);

  // Premier chargement : l'etat initial est deja "chargement".
  useEffect(() => {
    lancerLecture();
    return () => lectureCourante.current?.abort();
  }, [lancerLecture]);

  function verrouiller(id: number): boolean {
    if (actionsEnCours.current.has(id)) return false;
    actionsEnCours.current.add(id);
    setEnCours(new Set(actionsEnCours.current));
    return true;
  }

  function deverrouiller(id: number) {
    actionsEnCours.current.delete(id);
    setEnCours(new Set(actionsEnCours.current));
  }

  function ouvrirEdition(annonce: Annonce) {
    setASupprimer(null);
    setRetour(null);
    setEdition({
      id: annonce.id,
      statutInitial: annonce.statut,
      saisie: { titre: annonce.titre, description: annonce.description, prix: prixEnSaisie(annonce.prix) },
      touches: {},
    });
  }

  async function enregistrer(evenement: FormEvent<HTMLFormElement>) {
    evenement.preventDefault();
    if (!edition) return;
    const { annonce } = validerSaisie(edition.saisie);
    if (!annonce) {
      setEdition({ ...edition, touches: { titre: true, description: true, prix: true } });
      return;
    }
    const id = edition.id;
    if (!verrouiller(id)) return;
    setRetour(null);
    try {
      const modifiee = await modifierAnnonce(id, annonce);
      // Donnees locales remplacees uniquement par la reponse confirmee du serveur.
      setAnnonces((liste) => liste?.map((a) => (a.id === modifiee.id ? modifiee : a)) ?? liste);
      setEdition(null);
      setRetour({
        type: "succes",
        texte: `« ${modifiee.titre} » est modifiée. Elle est en attente de validation par un administrateur et n'apparaît pas dans le catalogue d'ici là.`,
      });
      actualiser();
    } catch (erreur) {
      // Le formulaire et sa saisie restent ouverts.
      setRetour(retourErreur(erreur, "modification"));
    } finally {
      deverrouiller(id);
    }
  }

  async function confirmerSuppression(annonce: Annonce) {
    if (!verrouiller(annonce.id)) return;
    setRetour(null);
    try {
      await supprimerAnnonce(annonce.id);
      // Retrait uniquement apres le 204 confirme.
      setAnnonces((liste) => liste?.filter((a) => a.id !== annonce.id) ?? liste);
      setASupprimer(null);
      setRetour({ type: "succes", texte: `« ${annonce.titre} » est supprimée définitivement.` });
      actualiser();
    } catch (erreur) {
      setRetour(retourErreur(erreur, "suppression"));
    } finally {
      deverrouiller(annonce.id);
    }
  }

  const compte = (statut: string) => annonces?.filter((a) => a.statut === statut).length ?? 0;
  const chiffre = (valeur: number) => (annonces ? String(valeur) : "—");

  return (
    <>
      <div className="grid-stats">
        <Stat libelle="Mes annonces" valeur={chiffre(annonces?.length ?? 0)} testId="total" />
        <Stat libelle="En attente" valeur={chiffre(compte("EN_ATTENTE"))} testId="en-attente" />
        <Stat libelle="Publiées" valeur={chiffre(compte("PUBLIEE"))} classe="bg-noir" testId="publiees" />
        <Stat libelle="Refusées" valeur={chiffre(compte("REFUSEE"))} classe="bg-rose" testId="refusees" />
      </div>

      <section className="box" aria-labelledby="mes-annonces" aria-busy={chargement}>
        <div className="row between" style={{ padding: "14px 18px", borderBottom: "var(--bord)" }}>
          <h2 id="mes-annonces" className="disp titre-s">
            Mes annonces
          </h2>
          <button type="button" className="btn btn-s btn-blanc" onClick={actualiser} disabled={chargement}>
            {chargement ? "Actualisation…" : "Actualiser"}
          </button>
        </div>

        {retour?.type === "succes" ? (
          <p role="status" className="bg-noir mono-b" style={{ padding: "10px 18px" }}>
            {retour.texte}
          </p>
        ) : null}
        {retour?.type === "erreur" ? (
          <div role="alert" className="bg-rose" style={{ padding: "12px 18px", borderBottom: "var(--bord)" }}>
            <p style={{ fontWeight: 700 }}>{retour.texte}</p>
            <div className="row" style={{ ...ecart(8), marginTop: 8 }}>
              {retour.actualiser ? (
                <button type="button" className="btn btn-s" onClick={actualiser} disabled={chargement}>
                  Actualiser mes annonces
                </button>
              ) : null}
              {retour.reconnexion ? (
                <button
                  type="button"
                  className="btn btn-s btn-blanc"
                  onClick={() => {
                    void keycloak.login({ redirectUri: `${window.location.origin}${window.location.pathname}${lien("espace")}` });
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
              {annonces ? "Actualisation impossible : la liste affichée n'est peut-être plus à jour." : "Tes annonces sont indisponibles."}
            </p>
            <p>{messageListe(erreurListe)}</p>
            <div>
              <button type="button" className="btn btn-s" onClick={actualiser} disabled={chargement}>
                Réessayer
              </button>
            </div>
          </div>
        ) : null}

        {annonces === null && chargement ? (
          <p role="status" className="mono-b" style={{ padding: 18 }}>
            Chargement de tes annonces…
          </p>
        ) : null}

        {annonces !== null && annonces.length === 0 ? (
          <div className="pad-s stack" style={ecart(12)}>
            <p className="disp" style={{ fontSize: 28 }}>
              Aucune annonce pour le moment
            </p>
            <p>Mets un objet en vente : il apparaîtra ici, puis dans le catalogue après validation.</p>
            <div>
              <a href={lien("vendre")} className="btn btn-rose">
                Mettre en vente
              </a>
            </div>
          </div>
        ) : null}

        {annonces !== null && annonces.length > 0 ? (
          <ul style={{ listStyle: "none", margin: 0, padding: "0 18px" }}>
            {annonces.map((a) => {
              const occupee = enCours.has(a.id);
              const statut = STATUTS[a.statut] ?? { libelle: a.statut, classe: "tag tag-blanc" };
              return (
                <li key={a.id} aria-busy={occupee} style={{ padding: "16px 0", borderBottom: "var(--bord)" }}>
                  {edition?.id === a.id ? (
                    <FormulaireEdition
                      edition={edition}
                      envoi={occupee}
                      onChange={setEdition}
                      onSubmit={(e) => void enregistrer(e)}
                      onAnnuler={() => setEdition(null)}
                    />
                  ) : (
                    <article aria-labelledby={`annonce-${a.id}`} className="row" style={{ ...ecart(14), alignItems: "flex-start" }}>
                      <div className="stack" style={{ flex: "1 1 260px", minWidth: 0, ...ecart(6) }}>
                        <div className="row" style={ecart(8)}>
                          <strong id={`annonce-${a.id}`} style={{ overflowWrap: "anywhere" }}>
                            {a.titre}
                          </strong>
                          <span className={statut.classe}>{statut.libelle}</span>
                        </div>
                        <p className="mono-b petit">Annonce n° {a.id}</p>
                        <p style={{ overflowWrap: "anywhere", whiteSpace: "pre-line" }}>{a.description}</p>
                        <PhotosAnnonce
                          annonce={a}
                          occupee={occupee}
                          verrouiller={verrouiller}
                          deverrouiller={deverrouiller}
                          onRetour={(nouveau) => {
                            setRetour(nouveau);
                            // Le serveur a pu remettre l'annonce EN_ATTENTE : statut et chiffres relus.
                            actualiser();
                          }}
                          onDebut={() => {
                            setASupprimer(null);
                            setRetour(null);
                          }}
                        />
                      </div>
                      <div className="stack" style={{ alignItems: "flex-end", ...ecart(8) }}>
                        <span className="disp" style={{ fontSize: 30 }}>
                          {formaterPrix(a.prix)}
                        </span>
                        {aSupprimer === a.id ? (
                          <div role="group" aria-labelledby={`confirmer-${a.id}`} className="box bg-rose" style={{ padding: "10px 12px", maxWidth: 320 }}>
                            <p id={`confirmer-${a.id}`} style={{ fontWeight: 700 }}>
                              Supprimer définitivement « {a.titre} » ? Cette action est irréversible.
                            </p>
                            <div className="row" style={{ ...ecart(6), marginTop: 8 }}>
                              <button type="button" className="btn btn-s" disabled={occupee} onClick={() => void confirmerSuppression(a)}>
                                {occupee ? "Suppression…" : "Confirmer la suppression"}
                              </button>
                              <button type="button" className="btn btn-s btn-blanc" disabled={occupee} onClick={() => setASupprimer(null)}>
                                Annuler
                              </button>
                            </div>
                          </div>
                        ) : (
                          <div className="row" style={ecart(6)}>
                            <button
                              type="button"
                              className="btn btn-s btn-blanc"
                              disabled={occupee || edition !== null}
                              onClick={() => ouvrirEdition(a)}
                              aria-label={`Modifier ${a.titre}`}
                            >
                              Modifier
                            </button>
                            <button
                              type="button"
                              className="btn btn-s btn-rose"
                              disabled={occupee}
                              onClick={() => {
                                setRetour(null);
                                setASupprimer(a.id);
                              }}
                              aria-label={`Supprimer ${a.titre}`}
                            >
                              Supprimer
                            </button>
                          </div>
                        )}
                      </div>
                    </article>
                  )}
                </li>
              );
            })}
          </ul>
        ) : null}
      </section>
    </>
  );
}

/** Explication affichee quand une modification des photos remet l'annonce en moderation. */
function messageRetourEnAttente(statutAvant: string): string {
  if (statutAvant === "PUBLIEE") {
    return " Ton annonce repasse en attente de validation : toute photo doit être vérifiée par un administrateur. Elle quitte le catalogue jusqu'à sa nouvelle approbation.";
  }
  if (statutAvant === "REFUSEE") {
    return " Ton annonce repasse en attente de validation par un administrateur.";
  }
  return " Ton annonce reste en attente de validation.";
}

/** Erreur d'une operation sur les photos, au format des retours de la liste. */
function retourErreurPhoto(erreur: unknown, action: "ajout" | "suppression", prefixe = ""): Retour {
  const { message, reconnexion, incertain } = erreurPhoto(erreur, action);
  return {
    type: "erreur",
    texte: `${prefixe}${message}${incertain ? " Actualise tes annonces avant de réessayer." : ""}`,
    actualiser: !reconnexion,
    reconnexion,
  };
}

/**
 * Photos d'une annonce du vendeur (tous statuts) : affichage, ajout dans la limite de 5 et
 * retrait. Les operations utilisent le verrou de l'annonce : pas d'envoi concurrent, ni pendant
 * une modification ou une suppression de cette annonce.
 */
function PhotosAnnonce({
  annonce,
  occupee,
  verrouiller,
  deverrouiller,
  onRetour,
  onDebut,
}: {
  annonce: Annonce;
  occupee: boolean;
  verrouiller: (id: number) => boolean;
  deverrouiller: (id: number) => void;
  onRetour: (retour: Retour) => void;
  onDebut: () => void;
}) {
  const [version, setVersion] = useState(0);
  const [aRetirer, setARetirer] = useState<number | null>(null);
  const [refus, setRefus] = useState<string[]>([]);
  const [progression, setProgression] = useState("");
  const champ = useRef<HTMLInputElement>(null);
  const id = annonce.id;

  // Lecture avec le jeton : les photos d'une annonce EN_ATTENTE ou REFUSEE sont privees.
  const { etat, reessayer } = useChargement((signal) => listerPhotos(id, { authentifie: true, signal }), `${id}#${version}`);
  const photos = etat.statut === "succes" ? etat.donnees : null;
  const places = photos ? PHOTOS_MAX - photos.length : 0;

  async function ajouter(evenement: ChangeEvent<HTMLInputElement>) {
    const selection = Array.from(evenement.target.files ?? []);
    evenement.target.value = "";
    if (selection.length === 0 || !photos) return;
    const { acceptes, refus: refusSelection } = trierSelection(selection, places);
    setRefus(refusSelection);
    if (acceptes.length === 0 || !verrouiller(id)) return;
    onDebut();
    const statutAvant = annonce.statut;
    let ajoutees = 0;
    let echec: unknown = null;
    try {
      for (const [index, fichier] of acceptes.entries()) {
        setProgression(`Envoi de la photo ${index + 1} sur ${acceptes.length}…`);
        try {
          await ajouterPhoto(id, fichier);
          ajoutees++;
        } catch (erreur) {
          echec = erreur;
          // Un refus propre a ce fichier n'empeche pas d'envoyer les suivants.
          if (!estFichierRefuse(erreur)) break;
        }
      }
    } finally {
      setProgression("");
      deverrouiller(id);
      setVersion((v) => v + 1);
    }
    const bilan = `${ajoutees} photo${ajoutees > 1 ? "s ajoutées" : " ajoutée"}`;
    const enAttente = ajoutees > 0 ? messageRetourEnAttente(statutAvant) : "";
    if (echec === null) {
      onRetour({ type: "succes", texte: `${bilan} à « ${annonce.titre} ».${enAttente}` });
    } else {
      const retour = retourErreurPhoto(echec, "ajout", ajoutees > 0 ? `${bilan} ; un envoi a échoué : ` : "");
      onRetour(retour.type === "erreur" ? { ...retour, texte: `${retour.texte}${enAttente}` } : retour);
    }
  }

  async function retirer(photo: PhotoAnnonce) {
    if (!verrouiller(id)) return;
    onDebut();
    const statutAvant = annonce.statut;
    let retour: Retour;
    try {
      await supprimerPhoto(id, photo.id);
      setARetirer(null);
      retour = { type: "succes", texte: `Photo ${photo.ordre} retirée de « ${annonce.titre} ».${messageRetourEnAttente(statutAvant)}` };
    } catch (erreur) {
      retour = retourErreurPhoto(erreur, "suppression");
    } finally {
      deverrouiller(id);
      setVersion((v) => v + 1);
    }
    onRetour(retour);
  }

  return (
    <section aria-label={`Photos de ${annonce.titre}`} className="stack" style={{ marginTop: 6, ...ecart(10) }} aria-busy={etat.statut === "chargement" || progression !== ""}>
      <div className="row" style={{ ...ecart(10), alignItems: "center" }}>
        <span className="mono-b petit">Photos {photos ? `${photos.length} / ${PHOTOS_MAX}` : ""}</span>
        <button
          type="button"
          className="btn btn-s btn-blanc"
          onClick={() => champ.current?.click()}
          disabled={occupee || !photos || places <= 0}
          aria-label={`Ajouter des photos à ${annonce.titre}`}
        >
          {progression ? "Envoi…" : "Ajouter des photos"}
        </button>
        <input
          ref={champ}
          type="file"
          accept={ACCEPT_PHOTOS}
          multiple
          hidden
          aria-label={`Photos à ajouter à ${annonce.titre}`}
          onChange={(e) => void ajouter(e)}
          disabled={occupee || !photos || places <= 0}
        />
      </div>
      {annonce.statut !== "EN_ATTENTE" ? (
        <p className="aide" style={{ margin: 0 }}>
          Ajouter ou retirer une photo remet l'annonce en attente de validation
          {annonce.statut === "PUBLIEE" ? " : elle quitte le catalogue jusqu'à sa nouvelle approbation." : "."}
        </p>
      ) : null}
      <p aria-live="polite" className="mono-b petit">
        {progression}
        {refus.join(" ")}
      </p>

      {etat.statut === "chargement" && !photos ? <p className="mono-b petit">Chargement des photos…</p> : null}
      {etat.statut === "erreur" ? (
        <div className="row" style={ecart(8)}>
          <p className="petit">Photos indisponibles : {erreurPhoto(etat.erreur, "lecture").message}</p>
          <button type="button" className="btn btn-s btn-blanc" onClick={reessayer} aria-label={`Recharger les photos de ${annonce.titre}`}>
            Recharger
          </button>
        </div>
      ) : null}
      {photos && photos.length === 0 ? <p className="petit">Aucune photo pour le moment.</p> : null}
      {photos && photos.length > 0 ? (
        <div className="vignettes">
          {photos.map((photo) => (
            <div key={photo.id} className="vignette">
              <ImageProtegee photo={photo} alt={`Photo ${photo.ordre} de « ${annonce.titre} »`} />
              <div className="vignette-legende">
                {aRetirer === photo.id ? (
                  <>
                    <span style={{ fontWeight: 700 }}>Retirer la photo {photo.ordre} ?</span>
                    <button type="button" className="btn btn-s" disabled={occupee} onClick={() => void retirer(photo)}>
                      {occupee ? "Retrait…" : "Confirmer le retrait"}
                    </button>
                    <button type="button" className="btn btn-s btn-blanc" disabled={occupee} onClick={() => setARetirer(null)}>
                      Garder
                    </button>
                  </>
                ) : (
                  <button
                    type="button"
                    className="btn btn-s btn-blanc"
                    disabled={occupee}
                    onClick={() => setARetirer(photo.id)}
                    aria-label={`Retirer la photo ${photo.ordre} de ${annonce.titre}`}
                  >
                    Retirer
                  </button>
                )}
              </div>
            </div>
          ))}
        </div>
      ) : null}
    </section>
  );
}

/**
 * Image privee lue avec le jeton, puis affichee par une URL locale blob:. L'URL est revoquee
 * quand la photo change ou disparait ; une reponse arrivee trop tard est ignoree.
 */
function ImageProtegee({ photo, alt }: { photo: PhotoAnnonce; alt: string }) {
  const { annonceId, id } = photo;
  const cle = `${annonceId}/${id}`;
  const [image, setImage] = useState<{ cle: string; url: string | null }>({ cle: "", url: null });

  // Le contenu d'une photo ne change jamais : il n'est relu que pour une autre photo.
  useEffect(() => {
    const controleur = new AbortController();
    const cleChargee = `${annonceId}/${id}`;
    let url: string | null = null;
    chargerContenuPhoto({ annonceId, id }, { authentifie: true, signal: controleur.signal }).then(
      (contenu) => {
        if (controleur.signal.aborted) return;
        url = URL.createObjectURL(contenu);
        setImage({ cle: cleChargee, url });
      },
      () => {
        if (!controleur.signal.aborted) setImage({ cle: cleChargee, url: null });
      },
    );
    return () => {
      controleur.abort();
      if (url) URL.revokeObjectURL(url);
    };
  }, [annonceId, id]);

  if (image.cle !== cle) {
    return <div className="ph" aria-label={`${alt} : chargement`} role="img" />;
  }
  if (image.url === null) {
    return (
      <div className="ph" role="img" aria-label={`${alt} : image indisponible`}>
        <span>Image indisponible</span>
      </div>
    );
  }
  return <img src={image.url} alt={alt} />;
}

function FormulaireEdition({
  edition,
  envoi,
  onChange,
  onSubmit,
  onAnnuler,
}: {
  edition: Edition;
  envoi: boolean;
  onChange: (edition: Edition) => void;
  onSubmit: (evenement: FormEvent<HTMLFormElement>) => void;
  onAnnuler: () => void;
}) {
  const { annonce, erreurs } = validerSaisie(edition.saisie);
  const id = edition.id;
  const modifier = (champ: ChampSaisie, valeur: string) => onChange({ ...edition, saisie: { ...edition.saisie, [champ]: valeur } });
  const quitter = (champ: ChampSaisie) => onChange({ ...edition, touches: { ...edition.touches, [champ]: true } });
  const erreurDe = (champ: ChampSaisie) => (edition.touches[champ] ? erreurs[champ] : undefined);

  return (
    <form noValidate onSubmit={onSubmit} aria-labelledby={`edition-${id}`} aria-busy={envoi} className="stack" style={ecart(12)}>
      <h3 id={`edition-${id}`} className="disp" style={{ fontSize: 26 }}>
        Modifier l'annonce n° {id}
      </h3>
      {edition.statutInitial === "PUBLIEE" ? (
        <p className="mono-b petit">
          Après modification, ton annonce repasse en attente de validation : elle quitte le catalogue jusqu'à sa nouvelle approbation.
        </p>
      ) : (
        <p className="mono-b petit">Après modification, ton annonce repasse en attente de validation.</p>
      )}
      <div>
        <label className="label" htmlFor={`titre-${id}`}>
          Titre
        </label>
        <input
          id={`titre-${id}`}
          className="champ"
          value={edition.saisie.titre}
          onChange={(e) => modifier("titre", e.target.value)}
          onBlur={() => quitter("titre")}
          aria-invalid={erreurDe("titre") ? true : undefined}
          aria-describedby={`aide-titre-${id} erreur-titre-${id}`}
          disabled={envoi}
          required
        />
        <p id={`aide-titre-${id}`} className="aide">
          {edition.saisie.titre.trim().length} / {TITRE_MAX} caractères
        </p>
        <MessageChamp id={`erreur-titre-${id}`} message={erreurDe("titre")} />
      </div>
      <div>
        <label className="label" htmlFor={`description-${id}`}>
          Description
        </label>
        <textarea
          id={`description-${id}`}
          className="champ"
          rows={4}
          value={edition.saisie.description}
          onChange={(e) => modifier("description", e.target.value)}
          onBlur={() => quitter("description")}
          aria-invalid={erreurDe("description") ? true : undefined}
          aria-describedby={`aide-description-${id} erreur-description-${id}`}
          disabled={envoi}
          required
        />
        <p id={`aide-description-${id}`} className="aide">
          {edition.saisie.description.trim().length} / {DESCRIPTION_MAX} caractères
        </p>
        <MessageChamp id={`erreur-description-${id}`} message={erreurDe("description")} />
      </div>
      <div>
        <label className="label" htmlFor={`prix-${id}`}>
          Prix (€)
        </label>
        <input
          id={`prix-${id}`}
          className="champ"
          inputMode="decimal"
          value={edition.saisie.prix}
          onChange={(e) => modifier("prix", e.target.value)}
          onBlur={() => quitter("prix")}
          aria-invalid={erreurDe("prix") ? true : undefined}
          aria-describedby={`erreur-prix-${id}`}
          disabled={envoi}
          required
        />
        <MessageChamp id={`erreur-prix-${id}`} message={erreurDe("prix")} />
      </div>
      <div className="row" style={ecart(8)}>
        <button type="submit" className="btn btn-plein" disabled={!annonce || envoi}>
          {envoi ? "Enregistrement…" : "Enregistrer"}
        </button>
        <button type="button" className="btn btn-blanc" onClick={onAnnuler} disabled={envoi}>
          Annuler
        </button>
      </div>
    </form>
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

function Stat({ libelle, valeur, classe = "", testId }: { libelle: string; valeur: string; classe?: string; testId: string }) {
  return (
    <div className={`box pad-s ${classe}`}>
      <p className="mono-b petit">{libelle}</p>
      <p className="disp" style={{ fontSize: "clamp(40px, 3.6vw, 56px)", overflowWrap: "anywhere" }} data-testid={testId}>
        {valeur}
      </p>
    </div>
  );
}
