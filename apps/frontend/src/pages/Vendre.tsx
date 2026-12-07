import { useEffect, useRef, useState, type ChangeEvent, type FormEvent } from "react";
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
import {
  ACCEPT_PHOTOS,
  ajouterPhoto,
  erreurPhoto,
  estFichierRefuse,
  formaterTaille,
  listerPhotos,
  PHOTOS_MAX,
  TAILLE_PHOTO_MAX,
  trierSelection,
} from "../lib/photos";
import { calculerCommission, formaterPrix, TAUX_COMMISSION } from "../lib/regles";
import { lien } from "../lib/router";
import { ecart } from "../lib/style";

const SAISIE_VIDE: SaisieAnnonce = { titre: "", description: "", prix: "" };

type ChampSaisie = keyof SaisieAnnonce;

/** Erreur d'envoi a afficher : message fixe, jamais de jeton ni de detail technique. */
type ErreurEnvoi = { message: string; reconnexion: boolean };

/**
 * Etat d'une photo choisie :
 * - pret : a envoyer ;
 * - envoi : requete en cours ;
 * - envoye : enregistree par le serveur (201 confirme) ;
 * - refuse : refusee par le serveur (taille, format, image illisible), inutile de la renvoyer ;
 * - incertain : coupure pendant l'envoi, la photo a peut-etre ete enregistree. Verifie avant
 *   toute nouvelle tentative, pour ne jamais l'ajouter deux fois.
 */
type EtatPhoto = "pret" | "envoi" | "envoye" | "refuse" | "incertain";

/** Photo choisie, avec son URL d'apercu locale (blob:), revoquee des qu'elle ne sert plus. */
type PhotoChoisie = { cle: number; fichier: File; apercu: string; etat: EtatPhoto; motif?: string };

const LIBELLES_ETAT: Record<EtatPhoto, string> = {
  pret: "Prête à envoyer",
  envoi: "Envoi en cours…",
  envoye: "Envoyée",
  refuse: "Refusée",
  incertain: "Envoi non confirmé",
};

function revoquer(photos: readonly PhotoChoisie[]) {
  for (const photo of photos) {
    URL.revokeObjectURL(photo.apercu);
  }
}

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

/**
 * Envoie les photos pretes une par une vers une annonce deja creee ; `afficher` recoit la liste
 * a chaque changement d'etat. S'arrete a la premiere erreur qui n'est pas propre au fichier
 * (session, droits, reseau, serveur) : la reprise repart de cette photo, sans recreer l'annonce.
 */
async function envoyerPhotosUneParUne(
  annonceId: number,
  photos: readonly PhotoChoisie[],
  afficher: (photos: PhotoChoisie[]) => void,
): Promise<{ erreur: ErreurEnvoi | null; toutesEnvoyees: boolean }> {
  let liste = [...photos];
  const maj = (cle: number, changement: Partial<PhotoChoisie>) => {
    liste = liste.map((p) => (p.cle === cle ? { ...p, ...changement } : p));
    afficher(liste);
  };

  // Reprise apres une coupure : la photo non confirmee a-t-elle ete enregistree ?
  const incertaine = liste.find((p) => p.etat === "incertain");
  if (incertaine) {
    let surServeur: number;
    try {
      surServeur = (await listerPhotos(annonceId, { authentifie: true })).length;
    } catch (e) {
      const { message, reconnexion } = erreurPhoto(e, "lecture");
      return { erreur: { message: `Vérification des photos déjà envoyées impossible. ${message}`, reconnexion }, toutesEnvoyees: false };
    }
    // Envois sequentiels : seule la photo non confirmee peut expliquer une photo de plus.
    const confirmees = liste.filter((p) => p.etat === "envoye").length;
    maj(incertaine.cle, { etat: surServeur > confirmees ? "envoye" : "pret" });
  }

  for (const photo of liste.filter((p) => p.etat === "pret")) {
    maj(photo.cle, { etat: "envoi", motif: undefined });
    try {
      await ajouterPhoto(annonceId, photo.fichier);
      maj(photo.cle, { etat: "envoye" });
    } catch (e) {
      const probleme = erreurPhoto(e, "ajout");
      if (estFichierRefuse(e)) {
        // Refus propre a ce fichier : les photos suivantes sont tout de meme envoyees.
        maj(photo.cle, { etat: "refuse", motif: probleme.message });
        continue;
      }
      maj(photo.cle, { etat: probleme.incertain ? "incertain" : "pret" });
      return { erreur: { message: probleme.message, reconnexion: probleme.reconnexion }, toutesEnvoyees: false };
    }
  }

  if (liste.some((p) => p.etat === "refuse")) {
    return {
      erreur: { message: "Certaines photos ont été refusées par le serveur. Retire-les, ou termine sans elles.", reconnexion: false },
      toutesEnvoyees: false,
    };
  }
  return { erreur: null, toutesEnvoyees: true };
}

export function Vendre() {
  const [saisie, setSaisie] = useState<SaisieAnnonce>(SAISIE_VIDE);
  const [touches, setTouches] = useState<Partial<Record<ChampSaisie, boolean>>>({});
  const [envoiEnCours, setEnvoiEnCours] = useState(false);
  const [erreur, setErreur] = useState<ErreurEnvoi | null>(null);
  const [creee, setCreee] = useState<Annonce | null>(null);
  // Vrai quand l'envoi est termine (toutes les photos traitees, ou abandon des restantes).
  const [termine, setTermine] = useState(false);
  const [photos, setPhotos] = useState<PhotoChoisie[]>([]);
  const [refusSelection, setRefusSelection] = useState<string[]>([]);
  const [erreurPhotos, setErreurPhotos] = useState<ErreurEnvoi | null>(null);
  // Verrou synchrone : un double clic ne peut pas lancer deux creations avant le rendu suivant.
  const envoiVerrouille = useRef(false);
  const champPhotos = useRef<HTMLInputElement>(null);
  const prochaineCle = useRef(1);

  // Apercus encore affiches au demontage de la page : leurs URL locales sont liberees.
  const photosCourantes = useRef(photos);
  useEffect(() => {
    photosCourantes.current = photos;
  });
  useEffect(() => () => revoquer(photosCourantes.current), []);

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

  function choisirPhotos(evenement: ChangeEvent<HTMLInputElement>) {
    const selection = Array.from(evenement.target.files ?? []);
    // Champ vide apres lecture : le meme fichier peut etre choisi a nouveau apres un retrait.
    evenement.target.value = "";
    if (selection.length === 0 || envoiVerrouille.current) return;
    const { acceptes, refus } = trierSelection(selection, PHOTOS_MAX - photos.length);
    const nouvelles = acceptes.map((fichier) => ({
      cle: prochaineCle.current++,
      fichier,
      apercu: URL.createObjectURL(fichier),
      etat: "pret" as const,
    }));
    setPhotos((precedentes) => [...precedentes, ...nouvelles]);
    setRefusSelection(refus);
  }

  function retirerPhoto(cle: number) {
    if (envoiVerrouille.current) return;
    const photo = photos.find((p) => p.cle === cle);
    // Une photo envoyee ne se retire que depuis Mon espace (suppression sur le serveur).
    if (!photo || photo.etat === "envoye") return;
    URL.revokeObjectURL(photo.apercu);
    setPhotos((precedentes) => precedentes.filter((p) => p.cle !== cle));
    setRefusSelection([]);
    setErreurPhotos(null);
  }

  /** Envoie les photos restantes ; termine l'envoi seulement si aucune photo ne reste a traiter. */
  async function envoyerPhotos(cible: Annonce) {
    const { erreur: probleme, toutesEnvoyees } = await envoyerPhotosUneParUne(cible.id, photos, setPhotos);
    if (probleme) {
      setErreurPhotos(probleme);
    } else if (toutesEnvoyees) {
      setTermine(true);
    }
  }

  async function soumettre(evenement?: FormEvent<HTMLFormElement>) {
    evenement?.preventDefault();
    if (envoiVerrouille.current) return;
    if (!creee && !annonce) {
      setTouches({ titre: true, description: true, prix: true });
      return;
    }
    envoiVerrouille.current = true;
    setEnvoiEnCours(true);
    setErreur(null);
    setErreurPhotos(null);
    try {
      // Annonce deja creee (reprise des photos) : elle n'est jamais recreee.
      let cible = creee;
      if (!cible && annonce) {
        try {
          cible = await creerAnnonce(annonce);
        } catch (e) {
          setErreur(erreurEnvoi(e));
          return;
        }
        setCreee(cible);
        setSaisie(SAISIE_VIDE);
        setTouches({});
      }
      if (cible) {
        await envoyerPhotos(cible);
      }
    } finally {
      envoiVerrouille.current = false;
      setEnvoiEnCours(false);
    }
  }

  /** Abandonne les photos non envoyees : l'annonce reste creee, avec les photos deja envoyees. */
  function terminerSansLesRestantes() {
    if (envoiVerrouille.current) return;
    setErreurPhotos(null);
    setTermine(true);
  }

  function nouvelleAnnonce() {
    revoquer(photos);
    setPhotos([]);
    setRefusSelection([]);
    setErreurPhotos(null);
    setCreee(null);
    setTermine(false);
    setErreur(null);
  }

  const photosEnvoyees = photos.filter((p) => p.etat === "envoye").length;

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

        {creee && termine ? (
          <Confirmation annonce={creee} photosEnvoyees={photosEnvoyees} photosNonEnvoyees={photos.length - photosEnvoyees} onNouvelle={nouvelleAnnonce} />
        ) : creee ? (
          <EnvoiPhotos
            annonce={creee}
            photos={photos}
            envoiEnCours={envoiEnCours}
            erreur={erreurPhotos}
            onReprendre={() => void soumettre()}
            onRetirer={retirerPhoto}
            onTerminer={terminerSansLesRestantes}
          />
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

              <section className="box pad stack" style={ecart(14)} aria-labelledby="etape-photos">
                <h2 id="etape-photos" className="disp titre-s">
                  3. Photos <span className="mono-b petit">(facultatif)</span>
                </h2>
                <p id="aide-photos" className="aide" style={{ margin: 0 }}>
                  Jusqu'à {PHOTOS_MAX} photos JPEG, PNG ou WebP, {formaterTaille(TAILLE_PHOTO_MAX)} maximum chacune. Elles sont envoyées
                  juste après la création de l'annonce.
                </p>
                <div className="row" style={ecart(10)}>
                  <button
                    type="button"
                    className="btn btn-blanc"
                    onClick={() => champPhotos.current?.click()}
                    disabled={envoiEnCours || photos.length >= PHOTOS_MAX}
                    aria-describedby="aide-photos compte-photos"
                  >
                    Choisir des photos
                  </button>
                  <span id="compte-photos" className="mono-b petit">
                    {photos.length} / {PHOTOS_MAX} photos
                  </span>
                  <input
                    ref={champPhotos}
                    type="file"
                    accept={ACCEPT_PHOTOS}
                    multiple
                    hidden
                    aria-label="Photos de l'annonce"
                    onChange={choisirPhotos}
                    disabled={envoiEnCours || photos.length >= PHOTOS_MAX}
                  />
                </div>
                <div aria-live="polite">
                  {refusSelection.length > 0 ? (
                    <ul className="mono-b petit stack" style={{ listStyle: "none", margin: 0, padding: 0, ...ecart(4) }}>
                      {refusSelection.map((message) => (
                        <li key={message}>
                          <span className="bg-noir" style={{ display: "inline-block", padding: "2px 8px" }}>
                            {message}
                          </span>
                        </li>
                      ))}
                    </ul>
                  ) : null}
                </div>
                {photos.length > 0 ? (
                  <ul className="vignettes" aria-label="Photos choisies">
                    {photos.map((photo, index) => (
                      <li key={photo.cle} className="vignette">
                        <img src={photo.apercu} alt={`Aperçu de la photo ${index + 1} : ${photo.fichier.name}`} />
                        <div className="vignette-legende">
                          <span>{photo.fichier.name}</span>
                          <span className="mono petit">{formaterTaille(photo.fichier.size)}</span>
                          <button
                            type="button"
                            className="btn btn-s btn-blanc"
                            onClick={() => retirerPhoto(photo.cle)}
                            disabled={envoiEnCours}
                            aria-label={`Retirer ${photo.fichier.name}`}
                          >
                            Retirer
                          </button>
                        </div>
                      </li>
                    ))}
                  </ul>
                ) : null}
              </section>

              <section className="flat pad" style={{ borderStyle: "dashed" }} aria-labelledby="a-venir">
                <h2 id="a-venir" className="disp titre-s" style={{ marginBottom: 10 }}>
                  Bientôt disponible
                </h2>
                <p className="mono-b petit" style={{ marginBottom: 10 }}>
                  Ces informations ne peuvent pas encore être ajoutées à une annonce :
                </p>
                <ul className="mono-b stack" style={{ listStyle: "none", margin: 0, padding: 0, ...ecart(6) }}>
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
                {photos.length > 0 ? (
                  <img
                    src={photos[0].apercu}
                    alt="Première photo de ton annonce"
                    style={{ display: "block", width: "100%", aspectRatio: "4 / 3", objectFit: "cover", border: "var(--bord)" }}
                  />
                ) : (
                  <Photo libelle="Sans photo" format="4 / 3" style={{ border: "var(--bord)" }} />
                )}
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

/**
 * Annonce creee, photos en cours d'envoi ou a reprendre. Le formulaire n'est plus propose :
 * une nouvelle soumission ne peut pas creer une seconde annonce.
 */
function EnvoiPhotos({
  annonce,
  photos,
  envoiEnCours,
  erreur,
  onReprendre,
  onRetirer,
  onTerminer,
}: {
  annonce: Annonce;
  photos: readonly PhotoChoisie[];
  envoiEnCours: boolean;
  erreur: ErreurEnvoi | null;
  onReprendre: () => void;
  onRetirer: (cle: number) => void;
  onTerminer: () => void;
}) {
  const envoyees = photos.filter((p) => p.etat === "envoye").length;
  const aReprendre = photos.some((p) => p.etat === "pret" || p.etat === "incertain");
  const enCours = photos.findIndex((p) => p.etat === "envoi");
  const restantes = photos.some((p) => p.etat !== "envoye");

  return (
    <section className="box bg-rose pad stack" style={{ maxWidth: 860, ...ecart(16) }} aria-labelledby="envoi-photos" aria-busy={envoiEnCours}>
      <h2 id="envoi-photos" className="disp titre-m">
        Annonce n° {annonce.id} créée<span className="point">.</span>
      </h2>
      <p>
        <strong>« {annonce.titre} »</strong> est enregistrée et en attente de validation. Ses photos sont envoyées une par une :{" "}
        <strong data-testid="photos-envoyees">
          {envoyees} sur {photos.length}
        </strong>{" "}
        envoyée{envoyees > 1 ? "s" : ""}.
      </p>
      <p aria-live="polite" className="mono-b petit">
        {enCours >= 0 ? `Envoi de la photo ${enCours + 1} sur ${photos.length}…` : ""}
      </p>

      <ul className="vignettes" aria-label="Envoi des photos">
        {photos.map((photo, index) => (
          <li key={photo.cle} className="vignette">
            <img src={photo.apercu} alt={`Photo ${index + 1} : ${photo.fichier.name}`} />
            <div className="vignette-legende">
              <span>{photo.fichier.name}</span>
              <span className={photo.etat === "envoye" ? "tag" : photo.etat === "pret" || photo.etat === "envoi" ? "tag tag-blanc" : "tag tag-rose"}>
                {LIBELLES_ETAT[photo.etat]}
              </span>
              {photo.motif ? <span className="mono petit">{photo.motif}</span> : null}
              {photo.etat === "pret" || photo.etat === "refuse" ? (
                <button
                  type="button"
                  className="btn btn-s btn-blanc"
                  onClick={() => onRetirer(photo.cle)}
                  disabled={envoiEnCours}
                  aria-label={`Retirer ${photo.fichier.name}`}
                >
                  Retirer
                </button>
              ) : null}
            </div>
          </li>
        ))}
      </ul>

      {erreur && !envoiEnCours ? (
        <div role="alert" className="box" style={{ padding: "12px 14px", background: "var(--blanc)" }}>
          <p style={{ fontWeight: 700 }}>{erreur.message}</p>
          <p style={{ marginTop: 6 }}>
            L'annonce n° {annonce.id} est bien créée : la reprise n'envoie que les photos restantes, sans créer de nouvelle annonce.
          </p>
          {erreur.reconnexion ? (
            <button
              type="button"
              className="btn btn-blanc"
              style={{ marginTop: 10 }}
              onClick={() => {
                void keycloak.login({ redirectUri: `${window.location.origin}${window.location.pathname}${lien("espace")}` });
              }}
            >
              Se reconnecter
            </button>
          ) : null}
        </div>
      ) : null}

      <div className="row" style={ecart(12)}>
        {aReprendre ? (
          <button type="button" className="btn btn-plein" onClick={onReprendre} disabled={envoiEnCours}>
            {envoiEnCours ? "Envoi en cours…" : "Reprendre l'envoi des photos"}
          </button>
        ) : null}
        <button type="button" className="btn btn-blanc" onClick={onTerminer} disabled={envoiEnCours}>
          {restantes ? "Terminer sans les photos restantes" : "Terminer"}
        </button>
      </div>
    </section>
  );
}

function Confirmation({
  annonce,
  photosEnvoyees,
  photosNonEnvoyees,
  onNouvelle,
}: {
  annonce: Annonce;
  photosEnvoyees: number;
  photosNonEnvoyees: number;
  onNouvelle: () => void;
}) {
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
        <dd style={{ margin: 0, padding: "10px 14px", borderBottom: "var(--bord)" }}>
          <span className="tag">{annonce.statut}</span>
        </dd>
        <dt className="mono-b petit" style={{ padding: "10px 14px", borderRight: "var(--bord)" }}>
          Photos
        </dt>
        <dd style={{ margin: 0, padding: "10px 14px" }} data-testid="photos-confirmees">
          {photosEnvoyees === 0 ? "Aucune" : `${photosEnvoyees} envoyée${photosEnvoyees > 1 ? "s" : ""}`}
        </dd>
      </dl>
      {photosNonEnvoyees > 0 ? (
        <p className="box" style={{ padding: "10px 14px", background: "var(--blanc)", fontWeight: 700 }}>
          {photosNonEnvoyees} photo{photosNonEnvoyees > 1 ? "s n'ont" : " n'a"} pas été ajoutée{photosNonEnvoyees > 1 ? "s" : ""}. Tu peux
          compléter les photos depuis Mon espace.
        </p>
      ) : null}
      <p>
        Ton annonce est <strong>en attente de validation</strong>. Elle doit être approuvée par un administrateur Collector avant
        d'apparaître dans le catalogue : elle n'y est pas encore visible.
      </p>
      <div className="row" style={ecart(12)}>
        <button type="button" className="btn" onClick={onNouvelle}>
          Créer une autre annonce
        </button>
        <a href={lien("espace")} className="btn btn-blanc">
          Mon espace vendeur
        </a>
        <a href={lien("accueil")} className="btn btn-blanc">
          Retour au catalogue
        </a>
      </div>
    </section>
  );
}
