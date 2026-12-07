# Microservice de messagerie (`messagerie-service`)

> **État : premier incrément, non déployable seul.** Le service se construit et se teste indépendamment (`./mvnw clean verify`). En revanche, la route interne d'`annonces-service` qu'il appelle, le client Keycloak de service, l'image Docker, la CI et les manifestes Kubernetes ne sont **pas encore livrés** (voir « Reste à intégrer »). Tant que la route interne n'existe pas, toute ouverture de conversation et tout envoi de message échouent en mode fermé (`503`).

## Responsabilités

| Service | Possède | Ne fait jamais |
|---|---|---|
| `annonces-service` | Annonces, statut, vendeur (`vendeur_id`), photos ; base `collector_annonces` | Lire ou écrire des conversations |
| `messagerie-service` | Conversations et messages ; base dédiée `collector_messagerie`, compte PostgreSQL dédié | Lire la base des annonces ; accepter un vendeur fourni par le client |
| Keycloak | Identités des utilisateurs (`sub`, rôles realm) et du service (client credentials) | — |
| React | Affichage ; titre, prix et photos lus sur l'API publique d'`annonces-service` | Choisir le vendeur ou l'acheteur d'une conversation |

`annonce_id` est une **référence logique** : aucune clé étrangère entre les deux bases.

## Échanges de données

```text
Navigateur ──JWT utilisateur──▶ messagerie-service ──JWT de service──▶ annonces-service
                                        │                                    │
                                PostgreSQL messagerie                PostgreSQL annonces
```

1. Le navigateur appelle `messagerie-service` avec le JWT de l'utilisateur. L'acheteur et l'expéditeur sont le `sub` de ce jeton.
2. Pour ouvrir une conversation ou envoyer un message, `messagerie-service` demande l'état de l'annonce à `annonces-service`, avec **son propre jeton**. Le jeton de l'utilisateur n'est jamais retransmis.
3. `annonces-service` renvoie l'existence, le statut et le vendeur de l'annonce. Le vendeur de la conversation est **exclusivement** celui-ci.
4. La lecture des conversations et de l'historique est purement locale : aucun appel à `annonces-service`.

Les appels à `annonces-service` ont lieu hors de toute transaction : aucune connexion ni aucun verrou PostgreSQL n'est tenu pendant l'appel HTTP. L'enregistrement suit, dans une transaction courte.

## API publique de la messagerie

Toutes les routes exigent un JWT Keycloak d'utilisateur (`aud` contenant `collector-api`, `sub` obligatoire), sans cookie ni session. Tout le reste est refusé (`denyAll`).

| Méthode et route | Rôles | Réponse |
|---|---|---|
| `POST /api/conversations` avec `{ "annonceId": 7 }` | `BUYER` | `201` si la conversation est créée, `200` si elle existait déjà ; `Location` dans les deux cas |
| `GET /api/conversations?page=0&taille=20` | `BUYER`, `SELLER`, `ADMIN` | Mes conversations, les plus récemment actives d'abord |
| `GET /api/conversations/{id}` | `BUYER`, `SELLER`, `ADMIN` | Ma conversation |
| `GET /api/conversations/{id}/messages?page=0&taille=20` | `BUYER`, `SELLER`, `ADMIN` | Historique chronologique, `taille` de 1 à 50 |
| `POST /api/conversations/{id}/messages` avec `{ "contenu": "…" }` | `BUYER`, `SELLER`, `ADMIN` | `201` |

- Le rôle ne suffit jamais : l'appartenance à la conversation (`sub` = acheteur ou vendeur) est vérifiée en base à **chaque** accès.
- Une conversation d'autrui répond `404`, comme une conversation inexistante.
- `SELLER` et `ADMIN` peuvent lire et écrire, parce qu'un compte vendeur ou administrateur peut être le vendeur d'une annonce.
- Seul `BUYER` ouvre une conversation.

Réponse d'une conversation : `{ "id", "annonceId", "monRole": "ACHETEUR" | "VENDEUR", "creeeLe", "misAJourLe" }`. Aucun identifiant Keycloak n'est exposé, et aucun contenu d'annonce : le client lit titre, prix et photos sur `GET /api/annonces/{id}`, qui ne montre qu'une annonce publiée.

Les messages suivent les mêmes règles qu'avant l'extraction, validées par le serveur :

- texte brut, jamais interprété comme du HTML ;
- 2000 caractères au plus (points de code Unicode) ;
- caractères de contrôle refusés ;
- email, téléphone et paiement hors plateforme refusés.

| Erreur | Statut |
|---|---|
| Jeton absent, invalide, expiré, mauvaise audience | `401` |
| Rôle insuffisant | `403` |
| Ouverture d'une conversation sur sa propre annonce | `403` « Contact interdit » |
| Annonce inexistante ou non publiée, à l'ouverture | `404` « Annonce introuvable » |
| Conversation inexistante ou d'autrui | `404` « Conversation introuvable » |
| Annonce publiée sans vendeur connu | `409` « Conversation impossible » |
| Envoi alors que l'annonce est refusée ou supprimée | `409` « Conversation fermée » |
| Message ou pagination invalide | `400` |
| `annonces-service` injoignable, en erreur, trop lent ou refusant le jeton de service | `503` « Service des annonces indisponible » (aucun détail technique) |

## Contrat interne d'`annonces-service` (à implémenter, patch 2)

```http
GET /api/interne/annonces/{id}/contact
Authorization: Bearer <jeton de service>
Accept: application/json
```

| Réponse | Signification |
|---|---|
| `200 { "annonceId": 7, "statut": "PUBLIEE", "vendeurId": "<sub>" }` | Annonce existante, quel que soit son statut (`EN_ATTENTE`, `PUBLIEE`, `REFUSEE`). `vendeurId` vaut `null` pour une annonce historique sans vendeur |
| `404` | Annonce inexistante (ou supprimée) |
| `401` / `403` | Jeton de service absent, invalide, ou sans le scope requis |

Règles côté `annonces-service` :

- **Accès.** La route est réservée à l'autorité `SCOPE_annonces:contact`, avec le même décodeur JWT que le reste de l'API (signature, `iss`, audience `collector-api`). Elle n'est **jamais** publique et n'accepte pas les jetons d'utilisateurs, qui n'ont pas ce scope.
- **Contenu.** Ni titre, ni description, ni prix : le strict nécessaire pour décider d'une conversation.
- **Pas de secret partagé.** Il n'y a pas d'en-tête secret partagé entre services : l'authentification repose uniquement sur le jeton Keycloak.

Côté messagerie (`ResolveurAnnonceHttp`), seuls `200` cohérent (même `annonceId`, statut connu) et `404` sont acceptés. Tout le reste est un **échec fermé** (`503`) : autre statut, corps invalide, délai dépassé (2 s de connexion, 3 s de réponse), jeton de service impossible à obtenir.

## Authentification machine à machine (Keycloak)

Configuration à créer dans le realm `collector` (patch 2, ou manuellement) :

1. **Client scope `annonces:contact`** (protocole `openid-connect`, type *Optional*), avec :
   - un mapper *Audience* ajoutant `collector-api` au jeton d'accès, pour qu'`annonces-service` accepte l'audience ;
   - l'option *Include in token scope* activée, pour que le scope apparaisse dans le claim `scope`.
2. **Client confidentiel `collector-messagerie`** :
   - *Client authentication* : activé (client confidentiel) ;
   - *Service accounts roles* : activé (client credentials) ;
   - *Standard flow*, *Direct access grants* et *Implicit flow* : désactivés ;
   - client scope `annonces:contact` affecté en *Optional* : il n'est présent que si le service le demande, ce que fait `messagerie-service` ;
   - aucun rôle realm `BUYER`, `SELLER` ou `ADMIN` affecté au compte de service.
3. **Secret du client**, transmis à `messagerie-service` par un Secret Kubernetes scellé (Sealed Secrets), jamais dans Git en clair :

| Variable | Rôle | Exemple local |
|---|---|---|
| `ANNONCES_SERVICE_URL` | Adresse interne d'`annonces-service` | `http://annonces-service.collector.svc.cluster.local:8080` |
| `ANNONCES_SERVICE_TOKEN_URI` | Point d'obtention de jeton de Keycloak, joignable depuis le Pod | `http://keycloak…/realms/collector/protocol/openid-connect/token` |
| `MESSAGERIE_CLIENT_ID` | Client de service | `collector-messagerie` |
| `MESSAGERIE_CLIENT_SECRET` | Secret du client (Secret scellé) | — |
| `ANNONCES_SERVICE_SCOPE` | Scope demandé | `annonces:contact` (par défaut) |

Le jeton de service est mis en cache et renouvelé à expiration. Il est commun à toutes les requêtes, sans lien avec l'utilisateur. Si l'une des variables manque, le service démarre quand même, mais la résolution échoue en mode fermé (`ResolveurAnnonceIndisponible`) et un avertissement est journalisé.

## Cycle de vie des annonces sans clé étrangère

Il n'existe **aucune synchronisation** entre les services dans cette version : la messagerie n'est pas prévenue d'une suppression ou d'une dépublication. L'état de l'annonce est donc relu auprès d'`annonces-service` au moment où il compte : à l'ouverture et à chaque envoi.

| Situation | Conversations existantes | Nouvelle conversation |
|---|---|---|
| Annonce `PUBLIEE` | Lecture et écriture | Possible |
| Annonce repassée `EN_ATTENTE` | Lecture et écriture | `404` |
| Annonce `REFUSEE` | Lecture seule (`409` à l'envoi) | `404` |
| Annonce supprimée (`404` d'`annonces-service`) | Lecture seule (`409` à l'envoi). **Conservées** dans la base de la messagerie, sans purge | `404` |
| Vendeur renvoyé différent de celui de la conversation | Lecture seule (`409`) | — |
| `annonces-service` indisponible | Lecture possible, envoi refusé (`503`) | `503` |

Différences avec la version monolithique (branche `feat/messagerie-backend`) :

- **Suppression d'annonce.** Une annonce supprimée ne supprime plus ses conversations (pas de cascade possible entre bases). Elles restent lisibles par leurs participants et fermées à l'écriture.
- **Purge des conversations.** Elle demandera un mécanisme fiable entre services, par exemple un événement de suppression publié par `annonces-service` ou une purge planifiée. Il n'existe pas encore.
- **Fenêtre de concurrence.** Entre la vérification de l'annonce et l'enregistrement, une modération ou une suppression peut survenir. Le message est alors accepté, puis les envois suivants sont refusés. Aucune transaction distribuée n'est utilisée.

## Concurrence

Les garanties de la version monolithique sont conservées, et testées sur PostgreSQL 17 (`MessagerieConcurrenteIntegrationTest`) :

- **Ouverture.** Elle passe par `INSERT … ON CONFLICT (annonce_id, acheteur_id) DO NOTHING` : des ouvertures simultanées, sur une ou plusieurs instances, aboutissent à une seule conversation, sans erreur.
- **Envoi.** La conversation est verrouillée (`FOR UPDATE`) pendant l'enregistrement : les messages d'une conversation sont enregistrés l'un après l'autre et leurs dates ne reculent jamais.

## Reste à intégrer (patch 2)

1. **Route interne dans `annonces-service`.** Ajouter `GET /api/interne/annonces/{id}/contact`, avec la règle `hasAuthority("SCOPE_annonces:contact")` dans `SecurityConfig`, et ses tests (jeton utilisateur refusé, scope absent refusé, 404, statuts).
2. **Keycloak.** Créer le client `collector-messagerie` et le scope `annonces:contact` dans l'export du realm, puis vérifier qu'un jeton utilisateur ne porte jamais ce scope.
3. **Infrastructure de déploiement.** Ajouter :
   - le `Dockerfile` ;
   - la matrice CI (tests, Hadolint, Trivy, signature Cosign) ;
   - les manifestes Kubernetes : Deployment, Service, NetworkPolicy n'autorisant que les appels du frontend vers la messagerie et de la messagerie vers `annonces-service` ;
   - la base et le compte PostgreSQL dédiés ;
   - les Secrets scellés de la base et du client Keycloak ;
   - les sondes de santé.
4. **Branche `feat/messagerie-backend`.** Ne pas la fusionner telle quelle : sa migration V4 créerait des tables de messagerie dans la base des annonces.
5. **Frontend.** Brancher la page Messagerie sur ce service (adresse distincte d'`annonces-service`).
