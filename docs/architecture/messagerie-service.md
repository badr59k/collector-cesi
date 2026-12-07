# Microservice de messagerie (`messagerie-service`)

> **État : construit et testé ; infrastructure Kubernetes préparée, pas encore déployée.** Les deux services implémentent et testent le contrat interne et l'authentification machine à machine (`./mvnw clean verify` dans chacun). Les manifests, la base PostgreSQL dédiée, le `Dockerfile` et la procédure d'activation sont décrits dans [messagerie-infrastructure.md](messagerie-infrastructure.md). Tant que Keycloak, les Secrets scellés et l'image signée ne sont pas en place, toute ouverture de conversation et tout envoi de message échouent en mode fermé (`503`).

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

## Contrat interne d'`annonces-service`

```http
GET /api/interne/annonces/{id}/contact
Authorization: Bearer <jeton client credentials de collector-messagerie>
Accept: application/json
```

| Réponse | Signification |
|---|---|
| `200 { "annonceId": 4, "statut": "PUBLIEE", "vendeurId": "<sub>" }` | Annonce existante, avec son statut réel (`EN_ATTENTE`, `PUBLIEE` ou `REFUSEE`). `vendeurId` vaut `null` pour une annonce historique sans propriétaire |
| `404` | Annonce inexistante (ou supprimée) |
| `401` | Jeton absent, invalide, expiré, d'un autre émetteur ou d'une autre audience |
| `403` | Jeton valide, mais émis pour un autre client que la messagerie ou sans la permission dédiée |

La réponse contient exactement trois champs : jamais le titre, la description, le prix ni les photos. La messagerie reçoit le statut réel d'une annonce en attente ou refusée, mais celle-ci reste invisible sur l'API publique : `GET /api/annonces/{id}` répond toujours `404`.

**Contrat partagé.** Les exemples de `apps/backend/contrats/annonces-contact/` sont vérifiés des deux côtés :

- `AnnonceInterneControllerTest` vérifie que la réponse d'`annonces-service` leur est strictement identique ;
- `ResolveurAnnonceHttpTest` vérifie que `messagerie-service` les interprète correctement.

Côté messagerie, seuls deux cas sont acceptés : un `200` cohérent (même `annonceId`, statut connu) et un `404`. Tout le reste est un **échec fermé** (`503`) : autre code HTTP, corps invalide, délai dépassé, jeton de service impossible à obtenir.

### Contrôle d'accès (`AccesInterneMessagerie`)

Le jeton passe d'abord par la validation commune à toute l'API : signature (JWKS de Keycloak), `iss`, expiration, audience `collector-api` et `sub`. La route exige ensuite deux conditions **réunies** :

1. **Le client technique.** `azp` **et** `client_id` doivent valoir `collector.interne.messagerie.client-id`. Keycloak 26 n'ajoute `client_id` qu'aux jetons obtenus en *client credentials* : ce claim vient du scope `service_account`, alimenté par une note que seule cette grant pose. Sont donc refusés :
   - un utilisateur de l'application web, même `ADMIN` (`azp` = `collector-frontend`) ;
   - un utilisateur qui se connecterait via le client de la messagerie (pas de `client_id`).
2. **La permission dédiée.** Le rôle client `contact-annonces` doit figurer dans `resource_access.collector-api.roles`. Ni un rôle realm (`BUYER`, `SELLER`, `ADMIN`) ni un scope ne donne accès.

Les autres garanties :

- **Échec fermé.** Si `collector.interne.messagerie.client-id` est absent (valeur par défaut), la route refuse tout, y compris un jeton technique complet. Un avertissement est journalisé au démarrage.
- **Aucun accès navigateur.** Les routes `/api/interne/**` ont une configuration CORS vide : aucune origine n'est autorisée, pas même celles de l'API publique.
- **Aucun secret partagé.** Il n'y a pas d'en-tête secret entre services, et le jeton de l'acheteur n'est jamais retransmis : la messagerie utilise ses propres identifiants.

| Variable (`annonces-service`) | Rôle | Valeur attendue |
|---|---|---|
| `INTERNE_MESSAGERIE_CLIENT_ID` | Client technique autorisé ; vide = route fermée | `collector-messagerie` |
| `KEYCLOAK_AUDIENCE` | Audience de l'API et client qui porte le rôle (variable déjà existante) | `collector-api` |
| `INTERNE_MESSAGERIE_ROLE` | Rôle client exigé | `contact-annonces` (par défaut) |

## Configuration Keycloak à créer (realm `collector`)

L'export du realm n'est pas versionné dans le dépôt. Il faut donc vérifier chaque élément dans la console d'administration (Keycloak 26.8), **sans présumer qu'il existe**.

1. **Client de ressource `collector-api`.** Il porte la permission et donne son nom à l'audience.
   - S'il n'existe pas : *Clients* > *Create client*, *Client ID* `collector-api`. Désactiver *Client authentication* et tous les flux (*Standard flow*, *Direct access grants*, *Implicit*, *Service accounts*) : personne ne s'y connecte.
   - Onglet *Roles* > *Create role* : `contact-annonces`, avec la description « Résolution interne des annonces par la messagerie ».
2. **Client technique `collector-messagerie`.** *Clients* > *Create client*, *Client ID* `collector-messagerie`, puis :
   - *Client authentication* : **activé** (client confidentiel).
   - *Service accounts roles* : **activé**. Keycloak affecte alors automatiquement le scope `service_account`, qui ajoute le claim `client_id`.
   - *Standard flow*, *Direct access grants*, *Implicit flow*, *OAuth 2.0 Device* : **désactivés**.
   - Onglet *Service accounts roles* > *Assign role* > filtre *Client roles* : assigner `collector-api` → `contact-annonces`, et aucun rôle realm (`BUYER`, `SELLER`, `ADMIN`).
   - Onglet *Client scopes* > `collector-messagerie-dedicated` > *Scope* : désactiver *Full scope allowed*, puis ajouter le rôle client `collector-api` → `contact-annonces`. Le jeton ne contient alors que cette permission.
   - Onglet *Credentials* : récupérer le secret. Il sera transmis par un Secret scellé (incrément suivant), jamais dans Git ni dans un journal.
   - Ne jamais attribuer `contact-annonces` à un utilisateur, à un groupe ni à un rôle composite.
3. **Audience.** L'audience `collector-api` est ajoutée automatiquement : le mapper *audience resolve* du scope par défaut `roles` place dans `aud` tout client dont un rôle figure dans le jeton. Vérifier que `roles` est bien un scope *Default* de `collector-messagerie`.
4. **Vérification du jeton émis.** Garder le secret dans une variable d'environnement, jamais en clair dans l'historique :

   ```bash
   curl -s -u "collector-messagerie:${MESSAGERIE_CLIENT_SECRET}" \
     -d grant_type=client_credentials \
     http://localhost:8084/realms/collector/protocol/openid-connect/token
   ```

   La charge utile de l'`access_token` (partie centrale, décodée en Base64) doit contenir :

   ```json
   {
     "iss": "http://localhost:8084/realms/collector",
     "aud": "collector-api",
     "azp": "collector-messagerie",
     "client_id": "collector-messagerie",
     "preferred_username": "service-account-collector-messagerie",
     "resource_access": { "collector-api": { "roles": ["contact-annonces"] } }
   }
   ```

   Vérifier aussi qu'un jeton **d'utilisateur** (client `collector-frontend`) ne contient ni `client_id`, ni le rôle `contact-annonces` sous `resource_access.collector-api`.

| Variable (`messagerie-service`) | Rôle | Exemple |
|---|---|---|
| `ANNONCES_SERVICE_URL` | Adresse interne d'`annonces-service` | `http://annonces-service.collector.svc.cluster.local:8080` |
| `ANNONCES_SERVICE_TOKEN_URI` | Adresse d'émission des jetons de Keycloak, joignable depuis le Pod. Le `iss` des jetons obtenus doit rester l'adresse publique : voir [messagerie-infrastructure.md](messagerie-infrastructure.md#keycloak--le-claim-iss-réellement-émis) | `http://host.docker.internal:8084/realms/collector/protocol/openid-connect/token` (local) |
| `MESSAGERIE_CLIENT_ID` | Client technique | `collector-messagerie` |
| `MESSAGERIE_CLIENT_SECRET` | Secret du client (Secret scellé) | — |
| `ANNONCES_SERVICE_SCOPE` | Scope à demander, **vide par défaut** car aucun n'est nécessaire. S'il est renseigné, il doit exister dans Keycloak, sinon chaque demande de jeton échoue (`invalid_scope`) | — |

Le jeton de service est mis en cache et renouvelé à son expiration. Il est commun à toutes les requêtes et n'est lié à aucun utilisateur. Si une variable obligatoire manque, la résolution échoue en mode fermé (`ResolveurAnnonceIndisponible`).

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

## Reste à intégrer

L'activation suit la procédure de [messagerie-infrastructure.md](messagerie-infrastructure.md) :

1. Fixer l'adresse publique de Keycloak (`KC_HOSTNAME`).
2. Créer les Secrets scellés de la base, puis activer la base dédiée.
3. Ajouter `messagerie-service` à la CI backend (incrément suivant), pour publier l'image signée.
4. Sceller le secret du client `collector-messagerie`, puis activer le service.

Deux autres points restent hors de cette procédure :

- **Branche `feat/messagerie-backend`.** Ne pas la fusionner telle quelle : sa migration V4 créerait des tables de messagerie dans la base des annonces.
- **Frontend.** Brancher la page Messagerie sur ce service, à une adresse distincte de celle d'`annonces-service`.
