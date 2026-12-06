import { useEffect, type ReactNode } from "react";
import { Icone } from "../components/Icone";
import { Page, Photo } from "../components/Layout";
import { estIntrouvable, lireAnnonce, messageErreur, type Annonce } from "../lib/annonces";
import { formaterPrix } from "../lib/regles";
import { lien, useIdArticle } from "../lib/router";
import { ecart } from "../lib/style";
import { useChargement } from "../lib/useChargement";

/** Libelles des statuts renvoyes par l'API (seules les annonces publiees sont lisibles). */
const STATUTS: Record<string, string> = {
  PUBLIEE: "Publiée",
};

/** Fiche d'une annonce : #/article/{id}, lue sur GET /api/annonces/{id}. */
export function ArticlePage() {
  const id = useIdArticle();

  return (
    <Page>
      <div className="wrap" style={{ paddingTop: 24, paddingBottom: 24 }}>
        {id === null ? (
          <Message titre="Annonce introuvable">
            <p>Ce lien ne correspond à aucune annonce du catalogue.</p>
          </Message>
        ) : (
          // La cle remonte la fiche a chaque identifiant : aucun etat d'une autre annonce ne subsiste.
          <FicheAnnonce key={id} id={id} />
        )}
      </div>
    </Page>
  );
}

function FicheAnnonce({ id }: { id: number }) {
  const { etat, reessayer } = useChargement((signal) => lireAnnonce(id, signal), `annonce-${id}`);

  if (etat.statut === "chargement") {
    return (
      <p role="status" className="flat mono-b" style={{ padding: "16px 18px" }}>
        Chargement de l'annonce…
      </p>
    );
  }

  if (etat.statut === "erreur") {
    if (estIntrouvable(etat.erreur)) {
      return (
        <Message titre="Annonce introuvable">
          <p>Cette annonce n'existe pas ou n'est plus en ligne.</p>
        </Message>
      );
    }
    return (
      <Message titre="Annonce indisponible" alerte>
        <p>{messageErreur(etat.erreur)}</p>
        <div>
          <button type="button" className="btn" onClick={reessayer}>
            Réessayer
          </button>
        </div>
      </Message>
    );
  }

  return <DetailAnnonce annonce={etat.donnees} />;
}

function DetailAnnonce({ annonce }: { annonce: Annonce }) {
  useEffect(() => {
    document.title = `${annonce.titre} · Collector.shop`;
  }, [annonce.titre]);

  return (
    <>
      <nav aria-label="Fil d'Ariane" className="mono-b" style={{ marginBottom: 24 }}>
        <ol className="row" style={{ listStyle: "none", margin: 0, padding: 0, ...ecart(8) }}>
          <li>
            <a href={lien("accueil")}>Catalogue</a> /
          </li>
          <li aria-current="page">{annonce.titre}</li>
        </ol>
      </nav>

      <div className="split">
        <section aria-label="Photos de l'annonce" className="main stack">
          <div className="box tilt-g">
            <Photo libelle="Photos à venir" format="4 / 3" style={{ maxHeight: 640 }} />
          </div>
          <p className="mono-b petit">Les photos des annonces arrivent dans une prochaine version.</p>
        </section>

        <section aria-labelledby="titre-article" className="side stack" style={ecart(20)}>
          <div className="row" style={ecart(8)}>
            {/* Une annonce n'est lisible qu'apres son approbation par la moderation. */}
            <span className="tag">
              <Icone nom="coche" taille={14} />
              Contrôlé par Collector
            </span>
          </div>
          <h1 id="titre-article" className="disp" style={{ fontSize: "clamp(48px, 5vw, 76px)", overflowWrap: "anywhere" }}>
            {annonce.titre}
          </h1>
          <div className="row baseline">
            <span className="disp bg-noir" style={{ fontSize: 72, padding: "4px 14px 0" }}>
              {formaterPrix(annonce.prix)}
            </span>
          </div>

          <div className="stack" style={ecart(10)}>
            <button type="button" className="btn btn-xl" disabled aria-describedby="achat-a-venir">
              Achat bientôt disponible
            </button>
            <p id="achat-a-venir" className="mono-b petit">
              Le paiement en ligne, la messagerie et le suivi du prix ne sont pas encore ouverts.
            </p>
          </div>

          <div className="bg-noir stack" style={{ padding: "16px 18px", fontSize: 14, ...ecart(10) }}>
            <p className="row" style={{ ...ecart(10), flexWrap: "nowrap", alignItems: "flex-start" }}>
              <Icone nom="alerte" />
              <span>Ne paie jamais un vendeur en dehors de Collector.</span>
            </p>
          </div>
        </section>
      </div>

      <div className="split" style={{ marginTop: 64 }}>
        <section aria-labelledby="description" className="main">
          <h2 id="description" className="disp titre-m" style={{ marginBottom: 16 }}>
            Description
          </h2>
          <p style={{ maxWidth: "68ch", fontSize: 16, marginBottom: 24, whiteSpace: "pre-line", overflowWrap: "anywhere" }}>
            {annonce.description}
          </p>
          <dl className="flat" style={{ margin: 0, display: "grid", gridTemplateColumns: "minmax(120px, 200px) 1fr" }}>
            {(
              [
                ["Réf. annonce", `n° ${annonce.id}`],
                ["Prix", formaterPrix(annonce.prix)],
                ["Statut", STATUTS[annonce.statut] ?? annonce.statut],
              ] as Array<[string, string]>
            ).map(([cle, valeur], i, tout) => {
              const bas = i < tout.length - 1 ? "var(--bord)" : "0";
              return (
                <div key={cle} style={{ display: "contents" }}>
                  <dt className="mono-b petit" style={{ padding: "10px 14px", borderBottom: bas, borderRight: "var(--bord)" }}>
                    {cle}
                  </dt>
                  <dd style={{ margin: 0, padding: "10px 14px", borderBottom: bas }}>{valeur}</dd>
                </div>
              );
            })}
          </dl>
        </section>

        <aside className="side stack" style={ecart(28)}>
          <section aria-labelledby="a-venir" className="box bg-rose pad-s">
            <h2 id="a-venir" className="disp" style={{ fontSize: 28, marginBottom: 10 }}>
              Bientôt sur la fiche
            </h2>
            <ul className="mono-b stack" style={{ listStyle: "none", margin: 0, padding: 0, ...ecart(8) }}>
              <li>Photos de l'objet</li>
              <li>Profil du vendeur et avis</li>
              <li>Historique du prix</li>
              <li>Livraison et frais de port</li>
            </ul>
          </section>
          <a href={lien("accueil")} className="mono-b">
            ← Retour au catalogue
          </a>
        </aside>
      </div>
    </>
  );
}

/** Bloc de message (introuvable, erreur) avec retour au catalogue. */
function Message({ titre, alerte = false, children }: { titre: string; alerte?: boolean; children: ReactNode }) {
  return (
    <section role={alerte ? "alert" : undefined} className="box pad-s stack" style={{ maxWidth: 720, margin: "24px auto", ...ecart(14) }}>
      <h1 className="disp titre-m">{titre}</h1>
      {children}
      <div>
        <a href={lien("accueil")} className="btn btn-blanc">
          Retour au catalogue
        </a>
      </div>
    </section>
  );
}
