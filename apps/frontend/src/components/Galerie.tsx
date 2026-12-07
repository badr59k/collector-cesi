import { useEffect, useRef, useState, type CSSProperties, type KeyboardEvent } from "react";
import { partagerRequete } from "../lib/partage";
import { chargerContenuPhoto, erreurPhoto, listerPhotos, type PhotoAnnonce } from "../lib/photos";
import { ecart } from "../lib/style";
import { useChargement } from "../lib/useChargement";
import { Photo } from "./Layout";

/**
 * Photos des annonces dans le catalogue, la fiche produit et la moderation.
 *
 * - Annonce publiee : lecture publique, sans jeton. Les lectures identiques en cours sont
 *   partagees (une seule requete pour la meme photo affichee deux fois).
 * - Annonce privee (moderation) : lecture avec le jeton, jamais partagee.
 * - Les octets sont affiches par une URL locale blob:, revoquee des que l'image n'est plus
 *   affichee. Le navigateur ne contacte jamais le stockage MinIO.
 */

type EtatImage = { statut: "chargement" } | { statut: "succes"; url: string } | { statut: "erreur" };

const CHARGEMENT: EtatImage = { statut: "chargement" };

/** Cle stable d'une liste de photos : « annonce/photo » separes par des virgules. */
function cleDesPhotos(photos: readonly Pick<PhotoAnnonce, "annonceId" | "id">[]): string {
  return photos.map((p) => `${p.annonceId}/${p.id}`).join(",");
}

/**
 * Contenu des photos donnees, en URL locales. Une reponse arrivee apres un changement de
 * photos ou un demontage est ignoree ; toutes les URL creees sont revoquees a ce moment-la.
 */
function useImagesPhotos(
  photos: readonly Pick<PhotoAnnonce, "annonceId" | "id">[],
  options: { authentifie?: boolean } = {},
): (photoId: number) => EtatImage {
  const authentifie = options.authentifie ?? false;
  const cle = `${authentifie ? "prive" : "public"}:${cleDesPhotos(photos)}`;
  const [etat, setEtat] = useState<{ cle: string; images: ReadonlyMap<number, EtatImage> }>({ cle: "", images: new Map() });

  useEffect(() => {
    const [, liste] = cle.split(":");
    if (!liste) return;
    const controleur = new AbortController();
    const creees: string[] = [];
    const noter = (id: number, image: EtatImage) =>
      setEtat((precedent) => ({ cle, images: new Map(precedent.cle === cle ? precedent.images : []).set(id, image) }));

    for (const element of liste.split(",")) {
      const [annonceId, id] = element.split("/").map(Number);
      const lire = (signal: AbortSignal) => chargerContenuPhoto({ annonceId, id }, { authentifie, signal });
      // Seules les lectures publiques sont partagees : une image privee reste propre a son lecteur.
      const lecture = authentifie ? lire(controleur.signal) : partagerRequete(`photo:${element}`, lire, controleur.signal);
      lecture.then(
        (contenu) => {
          if (controleur.signal.aborted) return;
          const url = URL.createObjectURL(contenu);
          creees.push(url);
          noter(id, { statut: "succes", url });
        },
        () => {
          if (!controleur.signal.aborted) noter(id, { statut: "erreur" });
        },
      );
    }
    return () => {
      controleur.abort();
      for (const url of creees) URL.revokeObjectURL(url);
    };
  }, [cle, authentifie]);

  return (photoId) => (etat.cle === cle ? etat.images.get(photoId) : undefined) ?? CHARGEMENT;
}

/** Image d'une photo dans un cadre au format fixe, sans deformation. */
function CadrePhoto({
  image,
  alt,
  format,
  ajustement,
  style,
  libelleErreur = "Photo indisponible",
}: {
  image: EtatImage;
  alt: string;
  format: string;
  ajustement: "cover" | "contain";
  style?: CSSProperties;
  libelleErreur?: string;
}) {
  if (image.statut === "succes") {
    return (
      <div className="cadre-photo" style={{ aspectRatio: format, ...style }}>
        <img src={image.url} alt={alt} style={{ objectFit: ajustement }} />
      </div>
    );
  }
  return <Photo libelle={image.statut === "erreur" ? libelleErreur : undefined} format={format} style={style} />;
}

/* ---------- Catalogue : premiere photo d'une annonce publiee ---------- */

/** Vrai quand l'element approche de l'ecran ; toujours vrai sans IntersectionObserver. */
function useProcheDeLEcran<T extends Element>(actif: boolean) {
  const element = useRef<T>(null);
  const [visible, setVisible] = useState(() => !actif || typeof IntersectionObserver === "undefined");

  useEffect(() => {
    const cible = element.current;
    if (visible || !cible) return;
    const observateur = new IntersectionObserver(
      (entrees) => {
        if (entrees.some((e) => e.isIntersecting)) {
          observateur.disconnect();
          setVisible(true);
        }
      },
      { rootMargin: "200px" },
    );
    observateur.observe(cible);
    return () => observateur.disconnect();
  }, [visible]);

  return { element, visible };
}

/**
 * Premiere photo d'une annonce publiee (lecture publique). Sans photo, ou en cas d'erreur,
 * une image de remplacement est affichee : le reste de la carte reste utilisable.
 * `differer` : chargement seulement a l'approche de l'ecran (grilles de nombreuses annonces).
 */
export function PremierePhoto({
  annonceId,
  alt,
  format = "4 / 3",
  differer = false,
  style,
}: {
  annonceId: number;
  alt: string;
  format?: string;
  differer?: boolean;
  style?: CSSProperties;
}) {
  const { element, visible } = useProcheDeLEcran<HTMLDivElement>(differer);
  if (!differer) {
    return <PremierePhotoChargee annonceId={annonceId} alt={alt} format={format} style={style} />;
  }
  // Conteneur observe : la photo n'est demandee qu'a l'approche de l'ecran.
  return (
    <div ref={element}>
      {visible ? <PremierePhotoChargee annonceId={annonceId} alt={alt} format={format} style={style} /> : <Photo format={format} style={style} />}
    </div>
  );
}

function PremierePhotoChargee({ annonceId, alt, format, style }: { annonceId: number; alt: string; format: string; style?: CSSProperties }) {
  const { etat } = useChargement(
    (signal) => partagerRequete(`photos:${annonceId}`, (commun) => listerPhotos(annonceId, { signal: commun }), signal),
    `premiere-photo-${annonceId}`,
  );
  const premiere = etat.statut === "succes" ? etat.donnees.slice(0, 1) : [];
  const image = useImagesPhotos(premiere);

  if (etat.statut === "chargement") {
    return <Photo format={format} style={style} />;
  }
  if (etat.statut === "erreur") {
    return <Photo libelle="Photo indisponible" format={format} style={style} />;
  }
  if (premiere.length === 0) {
    return <Photo libelle="Sans photo" format={format} style={style} />;
  }
  return <CadrePhoto image={image(premiere[0].id)} alt={alt} format={format} ajustement="cover" style={style} />;
}

/* ---------- Fiche produit et moderation : galerie complete ---------- */

/**
 * Toutes les photos d'une annonce (5 au plus) : grande photo, boutons precedent / suivant et
 * miniatures. Clavier : fleches gauche et droite, Debut et Fin, quand le focus est dans la galerie.
 * `authentifie` : annonce privee (moderation), lue avec le jeton de l'administrateur.
 */
export function GaleriePhotos({
  annonceId,
  titre,
  authentifie = false,
  etiquette = "Photos de l'annonce",
}: {
  annonceId: number;
  titre: string;
  authentifie?: boolean;
  etiquette?: string;
}) {
  const { etat, reessayer } = useChargement(
    (signal) => listerPhotos(annonceId, { authentifie, signal }),
    `galerie-${authentifie ? "prive" : "public"}-${annonceId}`,
  );
  const photos = etat.statut === "succes" ? etat.donnees : [];
  const image = useImagesPhotos(photos, { authentifie });
  const cle = cleDesPhotos(photos);
  const [choix, setChoix] = useState({ cle: "", index: 0 });
  // Nouvelle liste (autre annonce, rechargement) : retour a la premiere photo.
  const index = choix.cle === cle ? Math.min(choix.index, Math.max(photos.length - 1, 0)) : 0;
  const nombre = photos.length;

  function afficher(nouvel: number) {
    setChoix({ cle, index: (nouvel + nombre) % nombre });
  }

  function clavier(evenement: KeyboardEvent<HTMLElement>) {
    if (nombre < 2) return;
    const cibles: Record<string, number> = { ArrowLeft: index - 1, ArrowRight: index + 1, Home: 0, End: nombre - 1 };
    if (evenement.key in cibles) {
      evenement.preventDefault();
      afficher(cibles[evenement.key]);
    }
  }

  return (
    <section aria-label={etiquette} aria-busy={etat.statut === "chargement"} className="stack galerie" style={ecart(12)} onKeyDown={clavier}>
      {etat.statut === "chargement" ? (
        <>
          <Photo format="4 / 3" />
          <p className="mono-b petit">Chargement des photos…</p>
        </>
      ) : null}

      {etat.statut === "erreur" ? (
        <>
          <Photo libelle="Photos indisponibles" format="4 / 3" />
          <div className="row" style={ecart(10)}>
            <p className="mono-b petit">{erreurPhoto(etat.erreur, "lecture").message}</p>
            <button type="button" className="btn btn-s btn-blanc" onClick={reessayer}>
              Recharger les photos
            </button>
          </div>
        </>
      ) : null}

      {etat.statut === "succes" && nombre === 0 ? (
        <>
          <Photo libelle="Sans photo" format="4 / 3" />
          <p className="mono-b petit">Aucune photo pour cette annonce.</p>
        </>
      ) : null}

      {nombre > 0 ? (
        <>
          <figure style={{ margin: 0 }}>
            <CadrePhoto
              image={image(photos[index].id)}
              alt={`Photo ${index + 1} sur ${nombre} : ${titre}`}
              format="4 / 3"
              ajustement="contain"
            />
            {nombre > 1 ? (
              <figcaption className="mono-b petit" aria-live="polite" style={{ marginTop: 8 }}>
                Photo {index + 1} sur {nombre}
              </figcaption>
            ) : null}
          </figure>

          {nombre > 1 ? (
            <div className="row" style={{ ...ecart(8), alignItems: "center" }}>
              <button type="button" className="btn btn-s btn-blanc" onClick={() => afficher(index - 1)} aria-label="Photo précédente">
                ←
              </button>
              <div className="row miniatures" style={ecart(8)}>
                {photos.map((photo, i) => (
                  <button
                    key={photo.id}
                    type="button"
                    className="miniature"
                    onClick={() => afficher(i)}
                    aria-label={`Afficher la photo ${i + 1} sur ${nombre}`}
                    aria-current={i === index ? "true" : undefined}
                  >
                    <CadrePhoto image={image(photo.id)} alt="" format="1 / 1" ajustement="cover" libelleErreur="!" />
                  </button>
                ))}
              </div>
              <button type="button" className="btn btn-s btn-blanc" onClick={() => afficher(index + 1)} aria-label="Photo suivante">
                →
              </button>
            </div>
          ) : null}
        </>
      ) : null}
    </section>
  );
}
