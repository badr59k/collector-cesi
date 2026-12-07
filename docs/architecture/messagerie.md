# Messagerie acheteur-vendeur

## Vue d'ensemble

`annonces-service` offre une messagerie REST persistante entre un acheteur et le vendeur d'une annonce. Il n'y a pas de WebSocket dans cette V1 : le client relit l'historique pour voir les nouveaux messages.

- **PostgreSQL** (migration `V4__creer_messagerie.sql`) contient deux tables :
  - `conversation` : une par acheteur et par annonce, avec l'annonce, l'acheteur, le vendeur, et les dates de création et de dernière activité ;
  - `message` : texte brut, expéditeur et date d'envoi.
- Les participants sont des identifiants Keycloak (claim `sub` du JWT validé). Ils ne sont **jamais** lus dans la requête :
  - l'acheteur est l'auteur de la demande ;
  - le vendeur est copié depuis `annonce.vendeur_id`, en base, à l'ouverture de la conversation.
- Les réponses n'exposent aucun identifiant Keycloak : seul le rôle du lecteur (`ACHETEUR` ou `VENDEUR`) est indiqué.

## API

Toutes les routes exigent un JWT Keycloak dans l'en-tête `Authorization: Bearer …`. Il n'y a ni cookie ni session. Le CORS suit la liste blanche existante.

| Méthode et route | Rôles (SecurityConfig) | Réponse |
|---|---|---|
| `POST /api/conversations` avec `{ "annonceId": 7 }` | `BUYER` | `201` si la conversation est créée, `200` si elle existait déjà ; en-tête `Location` dans les deux cas |
| `GET /api/conversations?page=0&taille=20` | `BUYER`, `SELLER`, `ADMIN` | Mes conversations (acheteur ou vendeur), les plus récemment actives d'abord |
| `GET /api/conversations/{id}` | `BUYER`, `SELLER`, `ADMIN` | Ma conversation |
| `GET /api/conversations/{id}/messages?page=0&taille=20` | `BUYER`, `SELLER`, `ADMIN` | Historique chronologique, paginé |
| `POST /api/conversations/{id}/messages` avec `{ "contenu": "…" }` | `BUYER`, `SELLER`, `ADMIN` | `201` et le message enregistré |

Toute autre méthode ou route est refusée (`denyAll`).

- **Rôles en lecture et en écriture.** `SELLER` et `ADMIN` sont autorisés parce qu'un compte vendeur ou administrateur peut être le vendeur d'une annonce : il doit pouvoir répondre. Le rôle ne suffit jamais : l'appartenance à la conversation est vérifiée **en base** à chaque accès.
- **Ouverture.** Seul `BUYER` peut ouvrir une conversation. `ADMIN` n'en a pas le droit, faute de besoin justifié : aucune modération des conversations n'existe.
- **Corps de l'ouverture.** Seul `annonceId` est lu. Des champs `acheteurId` ou `vendeurId` éventuels sont ignorés et ne changent rien.

### Réponses

```json
{
  "id": 11,
  "annonce": { "id": 7, "enLigne": true, "titre": "Game Boy DMG-01", "prix": 140.00 },
  "monRole": "ACHETEUR",
  "ecritureOuverte": true,
  "creeeLe": "2026-12-07T10:00:00Z",
  "misAJourLe": "2026-12-07T10:05:12.345678Z"
}
```

```json
{ "id": 31, "auteur": "VENDEUR", "deMoi": false, "contenu": "Oui, toujours disponible.", "envoyeLe": "2026-12-07T10:05:12.345678Z" }
```

Les listes sont paginées : `{ "elements": [...], "page": 0, "taille": 20, "totalElements": 42, "totalPages": 3 }`.

- `page` part de 0, et `taille` va de 1 à 50 (20 par défaut). Hors de ces bornes, la réponse est `400`.
- L'historique est trié par date puis identifiant, du plus ancien au plus récent. Les nouveaux messages s'ajoutent en fin d'historique : une page déjà lue ne change pas. Pour afficher les derniers messages, le client lit la dernière page (`totalPages - 1`).

### Erreurs

Format RFC 9457 (`application/problem+json`), sans détail technique ni jeton.

| Cas | Statut |
|---|---|
| Jeton absent, invalide ou expiré | `401` |
| Rôle insuffisant (par exemple `SELLER` qui ouvre une conversation) | `403` |
| Ouverture d'une conversation sur sa propre annonce | `403` « Contact interdit » |
| Annonce inexistante, en attente ou refusée, à l'ouverture | `404` « Annonce introuvable » |
| Conversation inexistante **ou d'autrui** (lecture comme écriture) | `404` « Conversation introuvable » : l'existence n'est jamais révélée |
| Annonce publiée sans vendeur connu (annonce historique) | `409` « Conversation impossible » |
| Envoi dans une conversation dont l'annonce a été refusée | `409` « Conversation fermée » |
| Message vide, trop long, avec caractères de contrôle ou coordonnées | `400` « Message invalide » |
| Pagination hors bornes, paramètre ou JSON invalide | `400` |

## Règles des messages

Les messages sont validés côté serveur par `ValidateurMessage`, indépendamment du frontend : le contrôle du navigateur n'est qu'une aide, il peut être contourné.

1. **Texte brut.** Il est enregistré et renvoyé tel quel, jamais interprété comme du HTML : `<b>` reste le texte `<b>`. Le client doit l'afficher comme du texte, ce que fait React par défaut.
2. **Normalisation.** Les fins de ligne deviennent `\n` et les espaces en bordure sont retirés. Un message vide est refusé.
3. **Longueur.** 2000 caractères au plus, comptés en points de code Unicode comme PostgreSQL : un emoji compte pour un caractère.
4. **Caractères refusés.** Les caractères de contrôle sont refusés, sauf le saut de ligne et la tabulation.
5. **Coordonnées.** Adresse email, numéro de téléphone et paiement hors plateforme (PayPal, Lydia, virement, IBAN, Western Union, Wero) sont refusés. Ce sont les mêmes principes que `detecterCoordonnees` du frontend (`src/lib/regles.ts`), réécrits en Java, avec la même tolérance aux espaces insécables.

La base garantit aussi :

- un message non vide de 2000 caractères au plus ;
- une seule conversation par couple (annonce, acheteur) ;
- un acheteur différent du vendeur.

Il n'existe **aucune modération humaine** des conversations dans cette V1 : aucun administrateur ne peut lire une conversation dont il n'est pas participant.

## Cycle de vie de l'annonce

| Situation | Conversations existantes | Nouvelle conversation |
|---|---|---|
| Annonce `PUBLIEE` | Lecture et écriture | Possible |
| Annonce repassée `EN_ATTENTE` (texte ou photos modifiés) | Lecture et écriture. Titre et prix ne sont plus montrés à l'acheteur (`enLigne: false`) tant que la nouvelle version n'est pas modérée ; le vendeur voit toujours sa propre annonce | `404` |
| Annonce `REFUSEE` | Lecture seule (`ecritureOuverte: false`, `409` à l'envoi) ; annonce masquée à l'acheteur | `404` |
| Annonce supprimée par son vendeur | Supprimées avec leurs messages (`ON DELETE CASCADE`) : aucune référence orpheline | `404` |

Les données d'une annonce non publiée ne sont donc jamais divulguées par la messagerie.

## Concurrence et ordre des messages

**Ouverture.** Elle utilise `INSERT … ON CONFLICT (annonce_id, acheteur_id) DO NOTHING`. Deux demandes simultanées, sur une ou plusieurs instances du backend, aboutissent à la même conversation, sans erreur serveur : une seule reçoit `201`, l'autre `200`. Pendant l'opération, l'annonce est verrouillée en lecture (`FOR SHARE`) : elle ne peut ni être supprimée ni changer de statut avant l'insertion.

**Envoi.** La ligne de la conversation est verrouillée (`FOR UPDATE`) : les messages d'une même conversation sont enregistrés l'un après l'autre. La date d'un message n'est jamais antérieure à celle du précédent, même avec un léger décalage d'horloge entre instances.

Les tests `MessagerieConcurrenteIntegrationTest` vérifient ces garanties sur PostgreSQL 17 :

- 8 ouvertures simultanées, répétées 10 fois ;
- 8 envois simultanés.

## Limites connues de la V1

- Pas de notification en temps réel : le client relit l'historique.
- Pas d'indicateur de lecture (« lu / non lu »), ni de nom affiché des participants (seul le rôle est connu).
- Pas de signalement ni de modération des conversations.
