# Collector.shop · Frontend

Front React 19 + TypeScript + Vite, direction artistique « Fanzine » (jaune, noir, rose).

## Lancer

```bash
npm ci
npm run dev      # http://localhost:5173
npm run lint     # Oxlint
npm run test     # Vitest + Testing Library
npm run build    # tsc + build de production dans dist/
```

## Organisation

| Dossier | Contenu |
|---|---|
| `src/styles/theme.css` | Variables de la charte (couleurs, polices, bordures) et classes utilitaires |
| `src/components/` | En-tête, pied, navigation de l'espace, carte article, icônes |
| `src/pages/` | Les 9 écrans : accueil, article, paiement, espace, messagerie, préférences, vendre, admin, connexion |
| `src/lib/regles.ts` | Règles métier : commission 5 %, détection des coordonnées, contrôle d'une annonce |
| `src/lib/router.ts` | Routeur par hash (`#/vendre`), sans dépendance ni configuration Nginx |
| `src/data/catalogue.ts` | Données d'exemple, à remplacer par les appels à `annonces-service` |

## Choix techniques

- **Routage par hash** : l'image Nginx sert `index.html` tel quel, aucune règle de réécriture n'est nécessaire.
- **Polices auto-hébergées** (`@fontsource`) : pas d'appel à Google Fonts, compatible avec une CSP stricte et le RGPD.
- **Accessibilité** : lien d'évitement, libellés sur tous les champs, `aria-pressed`/`aria-selected` sur les boutons à état,
  `prefers-reduced-motion` respecté (bandeau figé, cartes redressées).
- **Sécurité** : le blocage des coordonnées dans le chat et le contrôle des annonces sont faits côté front pour guider
  l'utilisateur, mais doivent être refaits côté back-end, seul endroit de confiance.
