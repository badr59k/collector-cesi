import type { CSSProperties, ReactNode } from "react";
import type { Article } from "../data/catalogue";
import { formaterPrix } from "../lib/regles";
import { lien, type Route } from "../lib/router";
import { Icone } from "./Icone";
import { keycloak } from "../lib/keycloak";

export function Logo({
  taille = 38,
  couleur,
}: {
  taille?: number;
  couleur?: string;
}) {
  return (
    <a
      href={lien("accueil")}
      className="disp logo"
      style={{ fontSize: taille, color: couleur }}
    >
      COLLECTOR<span className="point">.</span>SHOP
    </a>
  );
}

export function ChoixLangue({ id = "langue" }: { id?: string }) {
  return (
    <>
      <label htmlFor={id} className="sr-only">
        Langue
      </label>
      <select id={id} className="select" defaultValue="fr">
        <option value="fr">FR</option>
        <option value="en">EN</option>
        <option value="es">ES</option>
        <option value="de">DE</option>
      </select>
    </>
  );
}

export function NavCompte() {
  const estConnecte = keycloak.authenticated === true;

  return (
    <nav aria-label="Compte" className="row">
      {estConnecte ? (
        <>
          <a href={lien("vendre")} className="btn btn-rose">
            Vendre
          </a>

          <a href={lien("espace")} className="avatar" aria-label="Mon espace">
            {keycloak.tokenParsed?.preferred_username
              ?.toString()
              .slice(0, 2)
              .toUpperCase() ?? "US"}
          </a>

          <button
            type="button"
            className="btn"
            onClick={() => {
              void keycloak.logout({
                redirectUri: `${window.location.origin}/#/`,
              });
            }}
          >
            Déconnexion
          </button>
        </>
      ) : (
        <a href={lien("connexion")} className="btn btn-rose">
          Se connecter
        </a>
      )}

      <ChoixLangue />
    </nav>
  );
}

export function Entete() {
  return (
    <header className="entete">
      <div className="wrap row entete-in">
        <Logo />
        <form
          role="search"
          className="recherche"
          onSubmit={(e) => e.preventDefault()}
        >
          <label htmlFor="recherche" className="sr-only">
            Rechercher un objet
          </label>
          <input
            id="recherche"
            className="champ"
            type="search"
            placeholder="Boba Fett, Jordan 1, VHS Disney…"
          />
          <button type="submit" className="btn">
            Fouiller
          </button>
        </form>
        <NavCompte />
      </div>
    </header>
  );
}

export function Pied() {
  return (
    <footer className="wrap row between pied">
      <span>© 2026 COLLECTOR — ENTRE PARTICULIERS</span>
      <span className="row" style={{ "--gap": "18px" } as CSSProperties}>
        <a href="#/">CHARTE</a>
        <a href="#/">CGV</a>
        <a href="#/">ACCESSIBILITÉ</a>
        <a href="#/">DONNÉES PERSO</a>
      </span>
    </footer>
  );
}

/** Gabarit des pages « classiques » : en-tête, contenu, pied. */
export function Page({ children }: { children: ReactNode }) {
  return (
    <>
      <Entete />
      <main id="contenu">{children}</main>
      <Pied />
    </>
  );
}

export function Photo({
  libelle,
  format = "1 / 1",
  style,
}: {
  libelle?: string;
  format?: string;
  style?: CSSProperties;
}) {
  return (
    <div className="ph" style={{ aspectRatio: format, ...style }}>
      {libelle ? <span>{libelle}</span> : null}
    </div>
  );
}

const ENTREES_ESPACE: Array<{
  route?: Route;
  libelle: string;
  badge?: string;
  rose?: boolean;
}> = [
  { route: "espace", libelle: "Tableau de bord" },
  { libelle: "Mes achats" },
  { libelle: "Mes ventes" },
  { libelle: "Mes boutiques", badge: "2" },
  { route: "messagerie", libelle: "Messages", badge: "2", rose: true },
  { libelle: "Notifications", badge: "3", rose: true },
  { libelle: "Avis" },
  { route: "preferences", libelle: "Intérêts & alertes" },
  { libelle: "Mon compte" },
];

export function NavEspace({ actif }: { actif: Route }) {
  return (
    <nav aria-label="Mon espace" className="snav nav">
      {ENTREES_ESPACE.map((e) => (
        <a
          key={e.libelle}
          href={e.route ? lien(e.route) : "#/espace"}
          aria-current={e.route === actif ? "page" : undefined}
        >
          {e.libelle}
          {e.badge ? (
            <span className={e.rose ? "tag tag-rose" : "tag tag-blanc"}>
              {e.badge}
            </span>
          ) : null}
        </a>
      ))}
    </nav>
  );
}

export function CarteArticle({
  article,
  etiquette,
}: {
  article: Article;
  etiquette?: string;
}) {
  const enBaisse =
    article.ancienPrix !== undefined && article.ancienPrix > article.prix;
  return (
    <article
      className="box carte card-tilt"
      style={{ transform: `rotate(${article.inclinaison}deg)` }}
    >
      <a href={lien("article")} className="carte-lien">
        <Photo libelle={article.photo} format={article.format} />
        <div className="carte-corps">
          <div className="row" style={{ "--gap": "6px" } as CSSProperties}>
            {etiquette ? (
              <span className="tag tag-jaune">{etiquette}</span>
            ) : (
              <span className="tag">
                <Icone nom="coche" taille={14} />
                Vérifié
              </span>
            )}
            {enBaisse ? (
              <span className="tag tag-rose">Prix en baisse</span>
            ) : null}
          </div>
          <h3 style={{ fontSize: 15, fontWeight: 700, lineHeight: 1.25 }}>
            {article.titre}
          </h3>
          <div className="row between baseline">
            <span className="disp" style={{ fontSize: 30 }}>
              {formaterPrix(article.prix)}
            </span>
            <span
              className="mono"
              style={{
                fontSize: 11,
                textAlign: "right",
                textTransform: "uppercase",
              }}
            >
              {article.boutique} <br />
              Particulier
            </span>
          </div>
          <span className="mono petit">
            {article.port > 0
              ? `+ ${formaterPrix(article.port)} DE PORT`
              : "PORT OFFERT"}
          </span>
        </div>
      </a>
      <button
        type="button"
        className="btn-icone fav"
        aria-label={`Ajouter ${article.titre} aux favoris`}
      >
        <Icone nom="coeur" />
      </button>
    </article>
  );
}
