# Photos des annonces

## Vue d'ensemble

Les photos sont gérées par `annonces-service` :

- **PostgreSQL** (table `photo_annonce`, migration V3) stocke les métadonnées : annonce, type MIME, taille, dimensions, position de 1 à 5, et la clé interne de l'objet ;
- **MinIO** (bucket privé `collector-annonces-photos`) stocke les octets, sous une clé `annonces/{id}/{uuid}.{extension}` générée par le serveur.

Le navigateur ne voit jamais MinIO : il lit les photos par l'API, qui vérifie les droits à chaque requête. Aucune clé interne ni URL S3 n'est exposée.

## API

| Méthode et route | Accès | Réponse |
|---|---|---|
| `POST /api/annonces/{id}/photos` (multipart, partie `fichier`) | SELLER ou ADMIN propriétaire de l'annonce | `201` et métadonnées |
| `GET /api/annonces/{id}/photos` | Voir la visibilité ci-dessous | Métadonnées, par position croissante |
| `GET /api/annonces/{id}/photos/{photoId}/contenu` | Voir la visibilité ci-dessous | Octets de l'image, avec le bon `Content-Type` |
| `DELETE /api/annonces/{id}/photos/{photoId}` | SELLER ou ADMIN propriétaire de l'annonce | `204` |

Visibilité des photos :

| Statut de l'annonce | Anonyme, BUYER, autre vendeur | Propriétaire | Administrateur non propriétaire |
|---|---|---|---|
| `PUBLIEE` | Oui | Oui | Oui |
| `EN_ATTENTE` | Non (404) | Oui | Oui, pour la modération |
| `REFUSEE` | Non (404) | Oui | Non (404) |

Une annonce invisible, une photo d'une autre annonce et une photo inexistante donnent la même réponse `404`.

En-têtes du contenu :

- annonce publiée : `Cache-Control: no-cache, public` et un `ETag`. Les caches doivent revalider à chaque usage, et une photo redevenue privée n'est plus servie (`404`, jamais `304`) ;
- annonce non publiée : `Cache-Control: no-store, private`, sans `ETag`.

## Contrôle des fichiers

1. Au plus 5 Mo (`413`) ; fichier vide refusé (`422`).
2. Format détecté par la signature binaire du fichier (JPEG, PNG, WebP). Le `Content-Type` déclaré doit correspondre au contenu réel (`415` sinon). Le nom et l'extension fournis par le client sont ignorés.
3. Dimensions lues dans l'en-tête **avant** décodage : 8000 pixels par côté et 40 millions de pixels au maximum (`422`). Une image très compressée ne peut donc pas saturer la mémoire.
4. Décodage complet de l'image, sous-échantillonné pour limiter la mémoire. Une image corrompue ou tronquée est refusée (`422`). Les messages du décodeur ne sont jamais renvoyés.

Le WebP est décodé par TwelveMonkeys `imageio-webp`, le JPEG et le PNG par le JDK. Limite connue : les JPEG CMYK, non pris en charge par le JDK, sont refusés.

## Règles métier

- Au plus 5 photos par annonce. La contrainte `UNIQUE (annonce_id, ordre)` avec `ordre BETWEEN 1 AND 5` le garantit dans PostgreSQL, quelles que soient les instances et la simultanéité des envois. L'annonce est en outre verrouillée (`SELECT … FOR UPDATE`) pendant l'enregistrement : les envois simultanés sont traités l'un après l'autre. Une 6e photo reçoit `409`.
- Une photo supprimée libère sa position, réutilisée par le prochain envoi.
- Tout ajout ou suppression de photo repasse l'annonce `EN_ATTENTE`, comme une modification du texte : elle quitte le catalogue jusqu'à une nouvelle modération.
- Les annonces historiques sans vendeur n'acceptent pas de photos.

## Cohérence entre PostgreSQL et MinIO

Il n'existe pas de transaction commune aux deux. Le serveur procède ainsi :

1. contrôles (propriétaire, limite) et vérification complète de l'image ;
2. **réservation** de la clé dans `objet_stockage_a_supprimer`, purgeable seulement après 15 minutes ;
3. dépôt de l'objet dans MinIO ;
4. transaction sous verrou de l'annonce : insertion de la photo **et** retrait de la réservation.

En cas d'échec :

| Situation | Effet |
|---|---|
| Dépôt refusé par MinIO | `503`, aucune photo en base ; l'objet éventuel est supprimé, sinon purgé à l'expiration de la réservation |
| Enregistrement refusé (limite atteinte, annonce supprimée…) | Compensation : l'objet est supprimé immédiatement, ou planifié pour la purge |
| Arrêt du Pod entre le dépôt et l'enregistrement | La réservation reste ; l'objet est purgé après 15 minutes |
| Dépôt plus long que la réservation | Si la purge a déjà pris la clé, l'enregistrement est refusé (`503`) : aucune photo ne pointe vers un objet supprimé |
| Suppression d'une photo ou d'une annonce | Un trigger PostgreSQL planifie l'objet dans la même transaction (y compris pour la cascade depuis l'annonce) ; suppression immédiate, sinon purge |

La purge (`PurgeStockagePhotos`) s'exécute toutes les minutes sur chaque instance. **Aucun appel à MinIO n'a lieu dans une transaction PostgreSQL** :

1. **prise d'un lot** (10 clés au plus), dans une transaction courte validée avant de continuer : `FOR UPDATE SKIP LOCKED` répartit les clés sans attente entre les réplicas, puis chaque clé reçoit un **bail** de 15 minutes (`purger_apres` repoussé) et un **numéro de prise** (`tentatives + 1`) ;
2. **suppression dans MinIO**, hors transaction, sans aucun verrou ni connexion tenus ;
3. pour chaque clé, une transaction courte : **confirmation** (retrait de la file) si la suppression a réussi, sinon **report** avec un délai croissant (5 minutes par prise, au plus 1 heure). Les deux ne s'appliquent que si le numéro de prise est toujours le dernier.

Garanties :

- une clé n'est retirée de la file qu'après la suppression effective de son objet ; une panne de MinIO la reporte, elle n'est jamais perdue ;
- si un Pod s'arrête après avoir pris un lot, ses clés redeviennent purgeables à l'expiration du bail ;
- un Pod plus lent que son bail ne peut ni retirer ni reporter une clé reprise par un autre ; supprimer deux fois le même objet est sans effet (suppression S3 idempotente, clés jamais réutilisées) ;
- un lot complet dure au plus 10 minutes (60 s par appel à MinIO), donc moins que le bail : en fonctionnement normal, chaque objet n'est supprimé qu'une fois ;
- l'enregistrement d'une photo lève sa réservation seulement si la purge ne l'a jamais prise (`tentatives = 0`).

Un objet du bucket ne peut donc pas rester orphelin sans trace en base.

## Frontend React

Module `apps/frontend/src/lib/photos.ts`, branché sur le client HTTP commun (`api.ts`) :

- `listerPhotos`, `ajouterPhoto`, `supprimerPhoto` et `chargerContenuPhoto`. Chaque réponse est vérifiée (annonce, position, type, taille) ; les chemins sont construits à partir d'identifiants entiers contrôlés, jamais à partir d'une URL renvoyée par le serveur. Le jeton ne part donc que vers l'API Collector ;
- l'envoi utilise un `FormData` avec la seule partie `fichier`, sans `Content-Type` manuel : le navigateur ajoute la frontière multipart. Le nom du fichier local n'est pas transmis ;
- le jeton est rafraîchi (`updateToken(30)`) avant chaque requête authentifiée, et aucun cookie n'est envoyé ;
- les images privées sont lues par un `fetch` authentifié, puis affichées par une URL locale `blob:`. Une balise `<img>` ne pourrait pas joindre l'en-tête `Authorization`. Chaque URL est révoquée dès que l'image disparaît.

Page **Vendre** : 0 à 5 photos, contrôlées avant envoi (format, 5 Mio, nombre) et prévisualisées. L'annonce est créée d'abord, puis les photos sont envoyées une par une. Si un envoi échoue :

| Situation | Comportement |
|---|---|
| Fichier refusé par le serveur (`413`, `415`, `422`) | Marqué « Refusé » ; les photos suivantes sont envoyées |
| Session, droits, stockage indisponible, `409` | Arrêt ; reprise des photos restantes sans recréer l'annonce |
| Coupure réseau pendant un envoi | Photo « Envoi non confirmé ». Avant la reprise, la liste des photos est relue : la photo n'est renvoyée que si le serveur ne l'a pas |

Une réussite complète n'est jamais annoncée tant qu'une photo n'est pas envoyée ; le vendeur peut aussi terminer sans les photos restantes, et la confirmation l'indique.

Page **Mon espace** : photos de chaque annonce (tous statuts), ajout dans la limite de 5 et retrait après confirmation. Après chaque opération, les photos et le statut de l'annonce sont relus ; quand une annonce publiée ou refusée repasse en attente de validation, la page l'explique.

Affichage (composants `src/components/Galerie.tsx`) :

| Page | Photos affichées | Lecture |
|---|---|---|
| **Catalogue** | Première photo de chaque carte et de la dernière arrivée ; image « Sans photo » sinon | Publique, sans jeton |
| **Fiche produit** | Galerie des 5 photos au plus : grande photo, boutons précédent / suivant, miniatures | Publique, sans jeton |
| **Modération** | Même galerie dans l'aperçu, avant d'approuver ou de refuser | Jeton de l'administrateur |

- Les images sont toujours lues par l'API puis affichées par une URL locale `blob:`, révoquée dès que l'image disparaît (changement d'annonce, aperçu masqué, page quittée). React ne connaît ni l'adresse ni les identifiants de MinIO.
- Le catalogue ne lit jamais avec le jeton : une annonce redevenue privée renvoie `404` et la carte affiche « Photo indisponible ». Aucune image privée ne peut donc y apparaître.
- Les photos d'une carte ne sont demandées qu'à l'approche de l'écran (`IntersectionObserver`). Deux affichages simultanés de la même photo publique partagent une seule requête (`src/lib/partage.ts`).
- Une image illisible ou d'un type inattendu est remplacée par « Photo indisponible », sans bloquer la carte, la fiche ni la décision de modération.
- Galerie au clavier : flèches gauche et droite, Début et Fin, quand le focus est dans la galerie.

## Configuration

| Variable | Rôle | Valeur locale |
|---|---|---|
| `PHOTOS_S3_ENDPOINT` | Adresse S3 | `http://minio.collector.svc.cluster.local:9000` |
| `PHOTOS_S3_BUCKET` | Bucket privé | `collector-annonces-photos` |
| `PHOTOS_S3_REGION` | Région de signature | `us-east-1` (par défaut) |
| `PHOTOS_S3_ACCESS_KEY`, `PHOTOS_S3_SECRET_KEY` | Compte technique dédié | Secret scellé `annonces-photos-s3` |
| `PHOTOS_PURGE_DELAI` | Intervalle de purge | `PT1M` (par défaut) |

Sans endpoint ou sans identifiants, le stockage est désactivé : les routes photos répondent `503` et le reste de l'API fonctionne. La création du compte technique et de son Secret est décrite dans [MinIO](minio.md#compte-technique-du-backend).

Client S3 : SDK AWS pour Java v2 (2.60.0), adressage par chemin (path-style) imposé par MinIO, sommes de contrôle calculées uniquement lorsque l'API S3 les exige, client HTTP du JDK (`url-connection-client`) avec délais d'expiration.
