# Infrastructure Kubernetes de la messagerie

Ce document décrit le déploiement de `messagerie-service` et de sa base PostgreSQL dédiée dans le namespace `collector`. Les responsabilités du service, son API et le contrat interne avec `annonces-service` sont décrits dans [messagerie-service.md](messagerie-service.md).

> **État : préparé, pas encore déployé.** Les manifests sont prêts, mais ni la base ni le service ne sont référencés par `infra/k8s/base/kustomization.yaml`. Ils ne seront activés qu'une fois réunis :
>
> - les trois Secrets scellés, générés sur votre cluster ;
> - l'image signée `ghcr.io/badr59k/collector-messagerie`, publiée par la CI.
>
> Les dossiers `base/postgres-messagerie` et `base/messagerie-service` ne se construisent pas sans leurs Secrets scellés : c'est voulu, ils ne peuvent pas être déployés sans identifiants.

## Ce qui change dès la fusion

Ces trois modifications sont actives dès la fusion et n'interrompent aucun service.

| Modification | Effet |
|---|---|
| `annonces-service` : `INTERNE_MESSAGERIE_CLIENT_ID=collector-messagerie`, `INTERNE_MESSAGERIE_ROLE=contact-annonces` | Ouvre la route interne au seul client technique de la messagerie. Sans effet tant que l'image déployée ne contient pas la route. Mise à jour progressive : avec 2 réplicas, un nouveau Pod démarre avant l'arrêt d'un ancien |
| Politique Kyverno `verify-collector-images` : glob `ghcr.io/badr59k/collector-messagerie*` | Toute image de la messagerie devra être signée par `backend-ci.yml` sur `main`. Aucun Pod existant n'est concerné |
| `infra/keycloak/compose.yml` : `KC_HOSTNAME=http://localhost:8084` | Fixe le claim `iss` (voir ci-dessous). Prise en compte seulement après recréation du conteneur Keycloak (étape 1) |

## Choix : une instance PostgreSQL dédiée

La messagerie a sa propre instance : StatefulSet `postgres-messagerie`, Service `postgres-messagerie`, volume `postgres-messagerie-data-postgres-messagerie-0` (1 Gi). Il n'y a donc pas de seconde base dans l'instance `postgres` des annonces.

- **Aucun risque pour les données existantes.** Créer une base dans l'instance actuelle imposerait d'y exécuter du SQL en administrateur, à la main, puisque les scripts d'initialisation ne s'exécutent jamais sur un volume déjà initialisé. Ici, le StatefulSet `postgres`, son volume et `postgres-credentials` ne sont ni modifiés ni lus.
- **Isolation complète.** Les deux instances ont des comptes, des Secrets, des volumes et des règles réseau différents. Une erreur de configuration côté messagerie ne peut pas toucher la base des annonces.
- **Initialisation déclarative et rejouable.** Au premier démarrage sur un volume vide, le script `postgres-messagerie-init` crée :
  - le compte applicatif, avec `NOSUPERUSER`, `NOCREATEDB`, `NOCREATEROLE`, `NOREPLICATION` et `NOBYPASSRLS` ;
  - la base `collector_messagerie`, dont ce compte est propriétaire.

  Flyway (V1) y crée ensuite les tables avec ce compte. Le compte ne peut se connecter ni à `postgres` ni à `template1`.
- **Coût :** environ 128 Mi de mémoire en plus.

Comptes de cette instance :

| Compte | Secret | Utilisé par |
|---|---|---|
| Administrateur (`POSTGRES_USER`) | `postgres-messagerie-admin` | Le conteneur PostgreSQL seulement (initialisation, administration) |
| Applicatif (`MESSAGERIE_DB_USER`) | `messagerie-db` | `messagerie-service`, et le script d'initialisation qui le crée |

Le script lit les identifiants dans l'environnement (`\getenv`), jamais en argument de commande. La session qui crée le compte désactive la journalisation des requêtes, même en cas d'erreur. Il refuse aussi trois cas : un nom de compte invalide, un mot de passe de moins de 32 caractères, et un compte applicatif identique à l'administrateur.

## Keycloak : le claim `iss` réellement émis

Les deux backends n'acceptent que `iss = http://localhost:8084/realms/collector`. C'est l'adresse vue par le navigateur, et ils la comparent exactement.

Or, sans adresse publique configurée (`hostname`), Keycloak 26.8 calcule `iss` à partir de l'adresse utilisée pour la requête. L'émission des jetons client credentials (`ClientCredentialsGrantType`) prend l'URL de type *FRONTEND*, qui, sans `hostname`, est l'URL de la requête. Un jeton demandé par le Pod de la messagerie via `http://host.docker.internal:8084` porterait donc `iss = http://host.docker.internal:8084/realms/collector` : `annonces-service` le refuserait (`401`), et la messagerie échouerait en mode fermé (`503`).

Remplacer l'issuer attendu par une URL interne casserait les jetons des utilisateurs. La correction consiste donc à fixer l'adresse publique de Keycloak avec `KC_HOSTNAME=http://localhost:8084`. `iss` vaut alors toujours `http://localhost:8084/realms/collector`, quelle que soit l'adresse d'appel, et le frontend ne voit aucun changement, puisqu'il utilise déjà cette adresse. Le réglage équivalent dans la console est *Realm settings* > *Frontend URL*, mais il n'est pas versionné.

## Procédure d'activation

Prérequis communs, identiques à [minio.md](minio.md#étape-2--créer-le-secret-scellé) :

- `kubectl` pointe sur le cluster Docker Desktop ;
- le contrôleur Sealed Secrets tourne : `kubectl get deployments -A | grep -i sealed` donne son nom et son namespace, à reporter dans `--controller-name` et `--controller-namespace` ;
- `kubeseal` et `openssl` sont installés.

Les commandes sont écrites pour bash (Linux, macOS, WSL ou Git Bash) et se lancent à la racine du dépôt.

### Étape 1 — Fixer l'adresse publique de Keycloak

1. Constater le problème avant le changement. Cette commande n'utilise aucun secret :

   ```bash
   curl -s -H "Host: host.docker.internal:8084" \
     http://localhost:8084/realms/collector/.well-known/openid-configuration \
     | grep -o '"issuer":"[^"]*"'
   # Avant : "issuer":"http://host.docker.internal:8084/realms/collector"
   ```

2. Recréer le conteneur Keycloak. Ses données restent dans le volume `keycloak_data`. Keycloak est indisponible quelques secondes : les sessions ouvertes et les clés déjà en cache dans les backends ne sont pas affectées. À faire hors d'une démonstration.

   ```bash
   docker compose -f infra/keycloak/compose.yml up -d keycloak
   ```

3. Vérifier :
   - la même commande `curl` affiche maintenant `"issuer":"http://localhost:8084/realms/collector"` ;
   - la connexion depuis le frontend fonctionne toujours.

### Étape 2 — Créer les Secrets scellés de la base

Les identifiants sont hexadécimaux et générés localement. Ils passent à `kubectl` par un fichier temporaire de processus (`<(...)`), jamais en argument : ils n'apparaissent ni dans la liste des processus, ni dans un fichier, ni dans l'historique.

```bash
POSTGRES_MESSAGERIE_ADMIN="admin_$(openssl rand -hex 6)"
POSTGRES_MESSAGERIE_ADMIN_MDP="$(openssl rand -hex 32)"
MESSAGERIE_DB_USER="messagerie_$(openssl rand -hex 6)"
MESSAGERIE_DB_PASSWORD="$(openssl rand -hex 32)"

kubectl create secret generic postgres-messagerie-admin \
  --namespace collector \
  --from-env-file=<(printf 'POSTGRES_USER=%s\nPOSTGRES_PASSWORD=%s\n' \
      "$POSTGRES_MESSAGERIE_ADMIN" "$POSTGRES_MESSAGERIE_ADMIN_MDP") \
  --dry-run=client -o yaml \
| kubeseal \
  --controller-name sealed-secrets-controller \
  --controller-namespace kube-system \
  --format yaml \
> infra/k8s/base/postgres-messagerie/sealed-secret-admin.yaml

kubectl create secret generic messagerie-db \
  --namespace collector \
  --from-env-file=<(printf 'MESSAGERIE_DB_USER=%s\nMESSAGERIE_DB_PASSWORD=%s\n' \
      "$MESSAGERIE_DB_USER" "$MESSAGERIE_DB_PASSWORD") \
  --dry-run=client -o yaml \
| kubeseal \
  --controller-name sealed-secrets-controller \
  --controller-namespace kube-system \
  --format yaml \
> infra/k8s/base/postgres-messagerie/sealed-secret-db.yaml

unset POSTGRES_MESSAGERIE_ADMIN POSTGRES_MESSAGERIE_ADMIN_MDP MESSAGERIE_DB_USER MESSAGERIE_DB_PASSWORD
```

Contrôler les fichiers produits, puis vérifier que rien d'autre n'a changé :

```bash
for f in infra/k8s/base/postgres-messagerie/sealed-secret-*.yaml; do
  grep -E "^kind: SealedSecret$" "$f"
  grep -E "^  name: (postgres-messagerie-admin|messagerie-db)$|^  namespace: collector$" "$f"
  grep -A2 "encryptedData:" "$f"   # valeurs chiffrées (préfixe Ag…), jamais lisibles
done
git status --short
```

Chaque Secret scellé n'est déchiffrable que par ce contrôleur, pour ce nom et ce namespace.

### Étape 3 — Activer la base

1. Référencer le dossier dans `infra/k8s/base/kustomization.yaml`, après `postgres/sealed-secret.yaml` :

   ```yaml
     - postgres-messagerie
   ```

2. Valider localement :

   ```bash
   kubectl kustomize infra/k8s/overlays/local | grep -E "name: (postgres-messagerie|messagerie-db|postgres-messagerie-admin)$"
   git diff --check
   ```

3. Fusionner via une Pull Request, puis laisser Argo CD synchroniser.

4. Vérifier l'instance. Les commandes ci-dessous n'affichent aucun secret :

   ```bash
   kubectl -n collector get pod postgres-messagerie-0
   kubectl -n collector get pvc   # postgres-data-postgres-0 inchangé (même ancienneté)
   kubectl -n collector logs postgres-messagerie-0 | grep -E "CREATE ROLE|CREATE DATABASE|ready to accept"
   kubectl -n collector exec postgres-messagerie-0 -- sh -c \
     'psql -U "$POSTGRES_USER" -d postgres -Atc "select rolname, rolsuper, rolcreatedb, rolcreaterole from pg_roles where rolname = \$\$$MESSAGERIE_DB_USER\$\$; select pg_get_userbyid(datdba) = \$\$$MESSAGERIE_DB_USER\$\$ from pg_database where datname = \$\$collector_messagerie\$\$"'
   # Attendu : <compte>|f|f|f puis t
   ```

**Si l'initialisation a échoué**, le volume reste partiellement initialisé et le script ne sera pas rejoué. C'est le cas par exemple si un Secret était absent ou invalide. Dans ce cas, et seulement lors de ce premier déploiement, quand la base ne contient encore aucune donnée, supprimer le volume **de la messagerie** puis son Pod :

```bash
kubectl -n collector delete pvc postgres-messagerie-data-postgres-messagerie-0 --wait=false
kubectl -n collector delete pod postgres-messagerie-0
```

Ne jamais supprimer `postgres-data-postgres-0`, qui contient les annonces.

### Étape 4 — Image signée (incrément suivant)

La CI ne construit pas encore l'image de la messagerie. Il faut ajouter `messagerie-service` dans `.github/workflows/backend-ci.yml` :

- aux matrices `hadolint`, `tests-java` et `sca` ;
- avec l'image `collector-messagerie`, aux matrices `docker-security` et `publication-signature`.

Le job `mise-a-jour-image` ajoutera alors le digest signé à `images:` de l'overlay, par la PR `deploy/collector-backend`.

Le `Dockerfile` est déjà prêt : il reprend celui d'`annonces-service` (construction en plusieurs étapes, JRE Alpine, utilisateur 10001) et passe Hadolint. Tant que ce digest n'existe pas, **ne pas activer le service** : aucun tag ni digest fictif n'est utilisé, et Kyverno refuserait toute image non signée par ce workflow.

### Étape 5 — Secret Keycloak et activation du service

1. Sceller le secret **existant** du client `collector-messagerie`, copié depuis Keycloak (*Clients* > `collector-messagerie` > *Credentials*). La saisie est masquée, et le secret ne passe jamais en argument :

   ```bash
   read -rs -p "Secret du client collector-messagerie : " MESSAGERIE_CLIENT_SECRET; echo
   printf '%s' "$MESSAGERIE_CLIENT_SECRET" \
   | kubectl create secret generic messagerie-keycloak \
       --namespace collector \
       --from-file=MESSAGERIE_CLIENT_SECRET=/dev/stdin \
       --dry-run=client -o yaml \
   | kubeseal \
       --controller-name sealed-secrets-controller \
       --controller-namespace kube-system \
       --format yaml \
   > infra/k8s/base/messagerie-service/sealed-secret-keycloak.yaml
   unset MESSAGERIE_CLIENT_SECRET
   ```

   Vérifier le fichier comme à l'étape 2 : nom `messagerie-keycloak`, namespace `collector`.

2. Activer le service, une fois que la PR de la CI a ajouté le digest `ghcr.io/badr59k/collector-messagerie@sha256:…` à l'overlay :
   - dans `infra/k8s/base/kustomization.yaml`, après `postgres-messagerie` :

     ```yaml
       - messagerie-service
     ```

   - dans `infra/k8s/overlays/local/kustomization.yaml`, sous `patches:` :

     ```yaml
     - path: messagerie-service-keycloak.yaml
     ```

3. Valider, puis fusionner :

   ```bash
   kubectl kustomize infra/k8s/overlays/local > /tmp/rendu.yaml
   grep -E "image: ghcr.io/badr59k/collector-messagerie@sha256:" /tmp/rendu.yaml
   grep -E "name: (KEYCLOAK_JWK_SET_URI|ANNONCES_SERVICE_TOKEN_URI)$" /tmp/rendu.yaml
   ```

4. Vérifier le déploiement :

   ```bash
   kubectl -n collector rollout status deployment/messagerie-service
   kubectl -n collector logs deployment/messagerie-service | grep -iE "flyway|started|error"
   # iss vu depuis le Pod : doit être http://localhost:8084/realms/collector
   kubectl -n collector exec deployment/messagerie-service -- \
     wget -qO- http://host.docker.internal:8084/realms/collector/.well-known/openid-configuration \
     | grep -o '"issuer":"[^"]*"'
   kubectl -n collector port-forward svc/messagerie-service 8085:8080
   curl -s http://localhost:8085/actuator/health/readiness   # {"status":"UP"}
   ```

   Pour un test de bout en bout, ouvrir une conversation avec le jeton d'un acheteur (`POST /api/conversations`, voir [messagerie-service.md](messagerie-service.md#api-publique-de-la-messagerie)) sur une annonce publiée. Un `201`, ou un `200` si la conversation existait déjà, prouve que la messagerie a obtenu un jeton technique et qu'`annonces-service` l'a accepté. Un `503` indique un échec de résolution : vérifier l'étape 1 (`iss`), le Secret `messagerie-keycloak` et les journaux des deux services.

## Plan de déploiement sans interruption

| Ordre | Action | Impact |
|---|---|---|
| 1 | Fusion de ce patch | Mise à jour progressive d'`annonces-service` (2 réplicas) ; frontend, PostgreSQL annonces et MinIO inchangés |
| 2 | Recréation de Keycloak (étape 1) | Quelques secondes d'indisponibilité des connexions ; les jetons déjà émis restent valides |
| 3 | Activation de la base (étapes 2 et 3) | Nouvelles ressources seulement (vague Argo CD 1) |
| 4 | CI de la messagerie (étape 4) | Aucun impact sur le cluster |
| 5 | Activation du service (étape 5) | Nouvelles ressources seulement (vague 2) |

Retour arrière : retirer `messagerie-service` puis `postgres-messagerie` de `infra/k8s/base/kustomization.yaml`. Argo CD supprime les ressources, mais conserve le volume de la base, car Kubernetes ne supprime pas les PVC d'un StatefulSet par défaut. Les ressources des annonces ne sont pas concernées.

## Réseau

| NetworkPolicy | Entrée | Sortie |
|---|---|---|
| `postgres-messagerie-acces-restreint` | `messagerie-service` sur 5432 uniquement | Aucune |
| `messagerie-service-flux` | Aucune depuis le cluster (accès local par `kubectl port-forward`, non filtré) | DNS du cluster, `postgres-messagerie:5432`, `annonces-service:8080`, port 8084 (Keycloak hors cluster, adresse IP variable) |

Plusieurs points restent ouverts :

- **CNI.** Ces règles ne s'appliquent que si le plugin réseau du cluster gère les NetworkPolicies. Ce n'est pas garanti avec Docker Desktop : voir [minio.md](minio.md).
- **Base des annonces.** L'instance `postgres` n'a pas de NetworkPolicy. La messagerie ne possède pas ses identifiants, mais une règle d'entrée réservée à `annonces-service` est recommandée dans un incrément dédié. Elle n'est pas ajoutée ici, pour ne pas risquer de couper un flux existant.
- **Route interne.** `/api/interne/**` n'est exposée par aucun Ingress ni Service externe : `annonces-service` reste en `ClusterIP`. La route exige en plus le jeton du client technique (`403` sinon) et refuse toute origine navigateur (CORS).

## Sécurité et limites connues

- **Aucun secret dans Git** : uniquement des Secrets scellés générés localement. Le dépôt ne contient aucun faux Secret scellé.
- **Contextes de sécurité.** Ils reprennent les conventions existantes :
  - utilisateur non root, `seccomp RuntimeDefault`, système de fichiers racine en lecture seule, toutes les capacités retirées ;
  - aucun jeton de compte de service monté ;
  - ressources bornées, sondes de démarrage, de disponibilité et de vivacité.
- **Image PostgreSQL.** `postgres:17-alpine` n'est pas figée par digest et aucune politique Kyverno ne la vérifie. C'est la même situation que l'instance des annonces. Figer son digest est recommandé pour les deux instances dans un incrément commun, avec `docker buildx imagetools inspect postgres:17-alpine`.
- **Secrets en variables d'environnement.** C'est la convention des autres services : Spring Boot et l'image PostgreSQL lisent leurs identifiants ainsi.
- **Rotation du mot de passe applicatif.** Le script d'initialisation ne s'exécute qu'une fois. Pour changer le mot de passe :
  1. Le modifier dans la base. La saisie est interactive, sans argument de commande :

     ```bash
     kubectl -n collector exec -it postgres-messagerie-0 -- \
       sh -c 'psql -U "$POSTGRES_USER" -d postgres -c "\password $MESSAGERIE_DB_USER"'
     ```

  2. Resceller `messagerie-db` avec le même nom de compte et le nouveau mot de passe.
  3. Redémarrer `postgres-messagerie-0`, puis `messagerie-service`.
- **Validation hors cluster.** Les manifests ont été construits et validés avec un rendu local, mais n'ont pas été appliqués. Aucun déploiement n'est fonctionnel tant que les étapes 1 à 5 n'ont pas été réalisées et vérifiées.
