import { useState } from "react";
import { PremierePhoto } from "../components/Galerie";
import { CarteAnnonce, ChoixLangue, Logo, NavCompte, Pied, Photo } from "../components/Layout";
import { listerAnnonces, messageErreur, trierAnnonces, type Annonce, type TriAnnonces } from "../lib/annonces";
import { keycloak } from "../lib/keycloak";
import { formaterPrix } from "../lib/regles";
import { lien, lienArticle } from "../lib/router";
import { ecart } from "../lib/style";
import { useChargement } from "../lib/useChargement";

/** Nombre d'annonces reprises dans le bandeau defilant. */
const ANNONCES_BANDEAU = 6;

const TRIS: Array<{ valeur: TriAnnonces; libelle: string }> = [
  { valeur: "recents", libelle: "Plus récents" },
  { valeur: "prix-croissant", libelle: "Prix croissant" },
  { valeur: "prix-decroissant", libelle: "Prix décroissant" },
];

export function Accueil({ connecte = true }: { connecte?: boolean }) {
  const { etat, reessayer } = useChargement(listerAnnonces, "catalogue");
  const [tri, setTri] = useState<TriAnnonces>("recents");

  const annonces: Annonce[] = etat.statut === "succes" ? etat.donnees : [];
  const recentes = trierAnnonces(annonces, "recents");
  const derniere: Annonce | undefined = recentes[0];
  const estConnecte = keycloak.authenticated === true;

  return (
    <>
      <div className="ticker" aria-label="Dernières mises en ligne">
        <p>
          {recentes.length > 0
            ? `★ ${recentes
                .slice(0, ANNONCES_BANDEAU)
                .map((a) => `${a.titre.toUpperCase()} — ${formaterPrix(a.prix)}`)
                .join(" ★ ")} ★`
            : "★ COLLECTOR.SHOP ★ OBJETS DE COLLECTION ENTRE PARTICULIERS ★ ANNONCES CONTRÔLÉES AVANT MISE EN LIGNE ★"}
        </p>
      </div>

      <header className="entete">
        <div className="wrap row between entete-in">
          <nav aria-label="Principal" className="row mono-b" style={ecart(20)}>
            <a href={lien("accueil")}>Catalogue</a>
            <span aria-disabled="true" title="Bientôt disponible">
              Boutiques <span className="petit">(bientôt)</span>
            </span>
            <span aria-disabled="true" title="Bientôt disponible">
              Salons <span className="petit">(bientôt)</span>
            </span>
          </nav>
          <Logo taille={46} />
          {connecte ? (
            <NavCompte />
          ) : (
            <nav aria-label="Compte" className="row">
              <a href={lien("connexion")} className="btn btn-blanc">
                Se connecter
              </a>
              <a href={lien("vendre")} className="btn">
                Vendre
              </a>
              <ChoixLangue />
            </nav>
          )}
        </div>
      </header>

      <main id="contenu">
        <section className="wrap row" style={{ ...ecart(32), alignItems: "stretch", paddingTop: 40, paddingBottom: 48 }}>
          <div className="stack" style={{ flex: "999 1 640px", minWidth: 0, justifyContent: "space-between", ...ecart(28) }}>
            <h1 className="disp titre-xl">
              Ton grenier
              {" "}
              <br />
              vaut <span className="bg-noir" style={{ display: "inline-block", lineHeight: 1, padding: "4px 12px 0" }}>de l'or</span>
              <span className="point">.</span>
            </h1>
            <form role="search" className="groupe-champ" style={{ maxWidth: 680 }} onSubmit={(e) => e.preventDefault()}>
              <label htmlFor="recherche-accueil" className="sr-only">
                Rechercher (bientôt disponible)
              </label>
              <input id="recherche-accueil" className="champ" type="search" placeholder="Recherche bientôt disponible" disabled />
              <button type="submit" className="btn" disabled>
                Fouiller
              </button>
            </form>
          </div>
          <div style={{ flex: "1 1 360px", position: "relative", minHeight: 460 }}>
            {derniere ? (
              <a href={lienArticle(derniere.id)} className="box card-tilt" style={{ position: "absolute", inset: "0 40px 60px 0", transform: "rotate(-3deg)" }} aria-label={`Voir la dernière arrivée : ${derniere.titre}`}>
                {/* Image decorative : le lien porte deja le titre de l'annonce. */}
                <PremierePhoto key={derniere.id} annonceId={derniere.id} alt="" format="auto" style={{ height: "100%" }} />
              </a>
            ) : (
              <div className="box card-tilt" style={{ position: "absolute", inset: "0 40px 60px 0", transform: "rotate(-3deg)" }} aria-hidden="true">
                <Photo style={{ height: "100%", aspectRatio: "auto" }} />
              </div>
            )}
            <div className="box bg-rose card-tilt" style={{ position: "absolute", right: 0, bottom: 0, width: 230, padding: 14, transform: "rotate(4deg)" }}>
              {derniere ? (
                <>
                  <p className="mono-b petit">Dernière arrivée</p>
                  <p className="disp" style={{ fontSize: 30, marginTop: 6, overflowWrap: "anywhere" }}>
                    {derniere.titre}
                  </p>
                  <p className="disp" style={{ fontSize: 44, marginTop: 6 }}>
                    {formaterPrix(derniere.prix)}
                  </p>
                </>
              ) : (
                <>
                  <p className="mono-b petit">Collector.shop</p>
                  <p className="disp" style={{ fontSize: 30, marginTop: 6 }}>
                    Entre collectionneurs
                  </p>
                </>
              )}
            </div>
          </div>
        </section>

        <section className="bg-noir" style={{ padding: "22px 0" }} aria-label="Nos garanties">
          <div className="wrap mono-b" style={{ display: "grid", gridTemplateColumns: "repeat(auto-fit, minmax(260px, 1fr))", gap: 24, fontSize: 14 }}>
            <p>01 / Annonces contrôlées avant mise en ligne</p>
            <p>02 / Paiement sécurisé · bientôt disponible</p>
            <p>03 / Messagerie modérée · bientôt disponible</p>
          </div>
        </section>

        {estConnecte ? (
          <section className="wrap" style={{ paddingTop: 56 }} aria-labelledby="reco">
            <div className="row between" style={{ alignItems: "flex-end", marginBottom: 20 }}>
              <h2 id="reco" className="disp titre-m">
                Pour toi
              </h2>
              <a href={lien("preferences")} className="mono-b">
                Mes centres d'intérêt →
              </a>
            </div>
            <p className="flat mono-b" style={{ padding: "16px 18px", borderStyle: "dashed" }}>
              Recommandations personnalisées bientôt disponibles.
            </p>
          </section>
        ) : null}

        <section className="wrap row" style={{ ...ecart(40), alignItems: "flex-start", paddingTop: 64 }}>
          <aside className="stack" style={{ flex: "1 1 300px", maxWidth: 380, ...ecart(32) }}>
            <nav aria-labelledby="rayons">
              <h2 id="rayons" className="disp titre-m" style={{ marginBottom: 12 }}>
                Rayons
              </h2>
              <ul style={{ listStyle: "none", margin: 0, padding: 0 }}>
                <li>
                  <button type="button" className="rayon" aria-pressed="true">
                    <span className="disp" style={{ fontSize: 28 }}>
                      Tout
                    </span>
                    <span className="mono" style={{ fontSize: 13 }}>
                      {etat.statut === "succes" ? annonces.length.toLocaleString("fr-FR") : "—"}
                    </span>
                  </button>
                </li>
              </ul>
              <p className="mono-b petit" style={{ marginTop: 10 }}>
                Rayons thématiques bientôt disponibles.
              </p>
            </nav>

            <div className="flat pad-s stack" style={{ borderStyle: "dashed" }}>
              <h3 className="disp" style={{ fontSize: 26 }}>
                Filtrer
              </h3>
              <p id="filtres-a-venir" className="mono-b petit">
                Filtres bientôt disponibles.
              </p>
              <fieldset disabled aria-describedby="filtres-a-venir" className="stack" style={{ border: 0, margin: 0, padding: 0 }}>
                <div className="row" style={ecart(8)}>
                  <div style={{ flex: 1 }}>
                    <label htmlFor="prix-min" className="label">
                      Prix min
                    </label>
                    <input id="prix-min" className="champ" style={{ height: 44 }} inputMode="numeric" placeholder="0 €" />
                  </div>
                  <div style={{ flex: 1 }}>
                    <label htmlFor="prix-max" className="label">
                      Prix max
                    </label>
                    <input id="prix-max" className="champ" style={{ height: 44 }} inputMode="numeric" placeholder="∞" />
                  </div>
                </div>
                <fieldset style={{ border: 0, margin: 0, padding: 0 }}>
                  <legend className="label">État</legend>
                  {["Neuf / sous blister", "Très bon état", "Bon état", "Pour pièces"].map((etatObjet) => (
                    <label key={etatObjet} className="case">
                      <input type="checkbox" />
                      {etatObjet}
                    </label>
                  ))}
                </fieldset>
                <label className="case">
                  <input type="checkbox" />
                  Remise en main propre (salons Collector)
                </label>
              </fieldset>
            </div>
          </aside>

          <section aria-labelledby="frais-du-jour" aria-busy={etat.statut === "chargement"} style={{ flex: "999 1 640px", minWidth: 0 }}>
            <div className="row between" style={{ alignItems: "flex-end", marginBottom: 20 }}>
              <h2 id="frais-du-jour" className="disp titre-m">
                Frais du jour <span className="mono-b">· Tout</span>
              </h2>
              <div className="row" style={ecart(8)}>
                <label htmlFor="tri" className="label" style={{ margin: 0 }}>
                  Trier
                </label>
                <select id="tri" className="select" value={tri} onChange={(e) => setTri(e.target.value as TriAnnonces)}>
                  {TRIS.map((t) => (
                    <option key={t.valeur} value={t.valeur}>
                      {t.libelle}
                    </option>
                  ))}
                </select>
              </div>
            </div>

            {etat.statut === "chargement" ? (
              <p role="status" className="flat mono-b" style={{ padding: "16px 18px" }}>
                Chargement des annonces…
              </p>
            ) : null}

            {etat.statut === "erreur" ? (
              <div role="alert" className="box pad-s stack" style={ecart(12)}>
                <h3 className="disp" style={{ fontSize: 28 }}>
                  Catalogue indisponible
                </h3>
                <p>{messageErreur(etat.erreur)}</p>
                <div>
                  <button type="button" className="btn" onClick={reessayer}>
                    Réessayer
                  </button>
                </div>
              </div>
            ) : null}

            {etat.statut === "succes" && annonces.length === 0 ? (
              <div className="box pad-s stack" style={ecart(12)}>
                <h3 className="disp" style={{ fontSize: 28 }}>
                  Aucune annonce pour le moment
                </h3>
                <p>Le catalogue se remplit : les annonces apparaissent ici dès leur validation.</p>
                <div>
                  <a href={lien("vendre")} className="btn btn-rose">
                    Mettre en vente
                  </a>
                </div>
              </div>
            ) : null}

            {annonces.length > 0 ? (
              <>
                <p className="mono-b petit" style={{ marginBottom: 12 }}>
                  {annonces.length} annonce{annonces.length > 1 ? "s" : ""} en ligne
                </p>
                <div className="grid-cards">
                  {trierAnnonces(annonces, tri).map((a) => (
                    <CarteAnnonce
                      key={a.id}
                      annonce={a}
                      // Titre juste a cote dans le lien : photo decorative, chargee a l'approche de l'ecran.
                      photo={<PremierePhoto annonceId={a.id} alt="" differer />}
                    />
                  ))}
                </div>
              </>
            ) : null}
          </section>
        </section>

        <section className="wrap" style={{ paddingTop: 72 }}>
          <div className="box bg-rose row between" style={{ padding: 36, ...ecart(24) }}>
            <h2 className="disp" style={{ fontSize: "clamp(44px, 5vw, 72px)" }}>
              Vends ta collec'.
              {" "}
              <br />
              On prend 5 %. C'est tout.
            </h2>
            <a href={lien("vendre")} className="btn btn-xl">
              Mettre en vente
            </a>
          </div>
        </section>
      </main>
      <Pied />
    </>
  );
}
