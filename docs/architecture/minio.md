# MinIO — stockage objet des photos d'annonces

## Rôle

MinIO fournit un stockage objet compatible S3 dans le cluster Kubernetes local. Il accueillera les futures photos des annonces. Ce premier incrément ne concerne que l'infrastructure : ni le backend ni le frontend ne l'utilisent encore.

| Élément | Choix |
|---|---|
| Ressources | `infra/k8s/base/minio/` |
| Charge de travail | StatefulSet `minio`, 1 réplique |
| Données | PVC `minio-data-minio-0` (5 Gi, `ReadWriteOnce`), monté sur `/data` |
| Accès réseau | Service interne `minio:9000` (API S3), aucun Ingress, NodePort ni LoadBalancer |
| Console web | Désactivée (`MINIO_BROWSER=off`) |
| Bucket | `collector-annonces-photos`, privé, créé par le Job `minio-bucket-photos` (hook `PostSync`) |
| Identifiants | Secret `minio-credentials`, chiffré avec Sealed Secrets |
| Admission | Politique Kyverno `verify-minio-images` : signature Cosign Chainguard obligatoire |

Adresse interne pour le futur backend : `http://minio.collector.svc.cluster.local:9000`.

## Choix de l'image et limites

MinIO, Inc. ne publie plus d'images ni de binaires pour l'édition communautaire depuis octobre 2025. Ses images officielles ne sont plus téléchargeables de façon anonyme sur Docker Hub et Quay.io. Le code source reste publié, sans nouvelle fonctionnalité.

Collector utilise donc les images libres de Chainguard :

- `cgr.dev/chainguard/minio` : serveur MinIO compilé depuis les sources, utilisateur non root `65532`, sans shell ;
- `cgr.dev/chainguard/minio-client` : client `mc`, utilisé uniquement par le Job de création du bucket.

Limites à connaître :

- L'offre gratuite de Chainguard ne propose que l'étiquette `latest`, reconstruite régulièrement. Collector ne l'utilise jamais telle quelle : l'image est figée par **digest SHA-256** dans `infra/k8s/overlays/local/kustomization.yaml`.
- Le maintien dans le temps d'un ancien digest n'est pas garanti par l'offre gratuite. Mettre à jour le digest régulièrement, après vérification de la signature.
- L'édition communautaire de MinIO étant en maintenance, une alternative compatible S3 pourra être évaluée plus tard. Les futurs appels du backend utiliseront l'API S3 standard pour limiter la dépendance à MinIO.

## Étape 1 — Figer et vérifier les images

À faire avant le premier déploiement, puis à chaque mise à jour.

```bash
# Digest de l'index multi-architecture (ligne "Digest:").
docker buildx imagetools inspect cgr.dev/chainguard/minio:latest
docker buildx imagetools inspect cgr.dev/chainguard/minio-client:latest

# Vérifie la signature keyless de Chainguard sur chaque digest retenu.
cosign verify \
  --certificate-oidc-issuer=https://token.actions.githubusercontent.com \
  --certificate-identity=https://github.com/chainguard-images/images/.github/workflows/release.yaml@refs/heads/main \
  cgr.dev/chainguard/minio@sha256:<digest-minio>

cosign verify \
  --certificate-oidc-issuer=https://token.actions.githubusercontent.com \
  --certificate-identity=https://github.com/chainguard-images/images/.github/workflows/release.yaml@refs/heads/main \
  cgr.dev/chainguard/minio-client@sha256:<digest-minio-client>
```

Reporter ensuite les deux digests dans la section `images:` de l'overlay local, comme pour les images Collector. Kyverno revérifie la même signature à la création de chaque Pod, pour les conteneurs, les initContainers et les conteneurs éphémères.

## Étape 2 — Créer le Secret scellé

Le dépôt ne contient aucun identifiant MinIO, ni en clair ni chiffré : un Secret scellé dépend du certificat du contrôleur Sealed Secrets **de votre cluster**. Il doit donc être généré localement, une seule fois. Le workflow `Kubernetes Security CI` échoue tant que ce Secret scellé n'est pas versionné : c'est volontaire, pour empêcher de fusionner MinIO sans ses identifiants.

### Prérequis

- Le cluster Docker Desktop est démarré et `kubectl` pointe dessus (`kubectl config current-context`).
- Le contrôleur Sealed Secrets qui a chiffré `postgres-credentials` tourne : `kubectl get deployments -A | grep -i sealed` donne son nom et son namespace.
- La CLI `kubeseal` est installée, dans une version compatible avec ce contrôleur (`kubeseal --version`).
- `openssl` est disponible pour générer les identifiants.
- Le namespace `collector` existe déjà (déploiement actuel).

Les identifiants sont hexadécimaux : ils sont insérés dans l'URL de connexion du Job (`MC_HOST_collector`), où `:`, `@` ou `/` casseraient l'adresse.

### Ordre des opérations

1. **Appliquer les patchs sur la branche** `feat/annonces-photos`, sans fusionner. Le contrôle « SealedSecret minio-credentials absent » de la CI est alors attendu.

2. **Générer et chiffrer le Secret** (adapter `--controller-name` et `--controller-namespace` au résultat des prérequis) :

   ```bash
   MINIO_ROOT_USER="collector$(openssl rand -hex 6)"
   MINIO_ROOT_PASSWORD="$(openssl rand -hex 32)"

   kubectl create secret generic minio-credentials \
     --namespace collector \
     --from-literal=MINIO_ROOT_USER="$MINIO_ROOT_USER" \
     --from-literal=MINIO_ROOT_PASSWORD="$MINIO_ROOT_PASSWORD" \
     --dry-run=client -o yaml \
   | kubeseal \
     --controller-name sealed-secrets-controller \
     --controller-namespace kube-system \
     --format yaml \
   > infra/k8s/base/minio/sealed-secret.yaml

   unset MINIO_ROOT_USER MINIO_ROOT_PASSWORD
   ```

   La commande `kubectl create secret … --dry-run=client` ne crée rien dans le cluster : le Secret en clair ne quitte pas le tube vers `kubeseal`. Ne jamais l'écrire dans un fichier.

3. **Contrôler le fichier produit** avant de le référencer :

   ```bash
   grep -E "^kind: SealedSecret$" infra/k8s/base/minio/sealed-secret.yaml
   grep -E "^  name: minio-credentials$|^  namespace: collector$" infra/k8s/base/minio/sealed-secret.yaml
   grep -A3 "encryptedData:" infra/k8s/base/minio/sealed-secret.yaml   # longues valeurs chiffrées (préfixe Ag…), jamais lisibles
   ```

4. **Seulement ensuite**, référencer le fichier dans `infra/k8s/base/kustomization.yaml`, après `minio/job-bucket.yaml` (Kustomize échoue si le fichier référencé n'existe pas) :

   ```yaml
     - minio/sealed-secret.yaml
   ```

5. **Valider localement**, puis pousser la branche et ouvrir la Pull Request :

   ```bash
   kubectl kustomize infra/k8s/overlays/local | grep -A2 "kind: SealedSecret"
   git diff --check
   git status --short   # seul sealed-secret.yaml doit apparaître en plus, jamais un Secret en clair
   ```

   La CI doit alors être verte.

6. **Fusionner**, puis laisser Argo CD synchroniser (voir ci-dessous).

Le Secret scellé n'est déchiffrable que par ce contrôleur, pour ce nom et ce namespace. Si le cluster ou la clé du contrôleur est recréé, il faut refaire l'étape 2. Après un changement d'identifiants, redémarrer `minio-0` pour qu'il relise le Secret.

## Déploiement

Après fusion sur `main`, Argo CD synchronise l'application `collector-local` dans cet ordre :

1. vague 0 : le `SealedSecret` (le contrôleur crée le Secret `minio-credentials`), le Service, la NetworkPolicy et les autres ressources de Collector ;
2. vague 1 : le StatefulSet `minio`. Si le Secret n'est pas encore déchiffré, kubelet relance simplement le conteneur ;
3. hook `PostSync` : Argo CD ne crée le Job `minio-bucket-photos` qu'une fois la synchronisation réussie et **toutes les ressources Healthy**, donc avec le Secret présent et MinIO prêt. Le Job attend encore la disponibilité de l'API (`mc ready`), crée le bucket s'il n'existe pas (`mc mb --ignore-existing`), puis retire tout accès anonyme (`mc anonymous set private`).

```bash
kubectl kustomize infra/k8s/overlays/local
kubectl get applications -n argocd
kubectl rollout status statefulset/minio -n collector
```

### En cas de blocage

Si MinIO arrive dans le cluster sans son Secret (par exemple après un contournement de la CI) :

- `kubectl get pods -n collector` montre `minio-0` en `CreateContainerConfigError` ;
- `kubectl describe pod minio-0 -n collector` indique `secret "minio-credentials" not found` ;
- l'application Argo CD reste `Progressing` et le Job `minio-bucket-photos` n'est pas créé : le bucket n'est jamais initialisé sans Secret.

Résolution : réaliser l'étape 2 et fusionner le Secret scellé ; Argo CD reprend la synchronisation. Si l'opération en cours reste bloquée, l'interrompre depuis l'interface Argo CD (*Terminate*) ou avec `argocd app terminate-op collector-local`, puis relancer une synchronisation.

## Vérifications

```bash
# Pod MinIO prêt (1/1) et volume persistant lié (STATUS Bound).
kubectl get pods -n collector -l app=minio
kubectl get pvc minio-data-minio-0 -n collector

# Job du bucket terminé (COMPLETIONS 1/1) et journaux de chaque étape.
kubectl get job minio-bucket-photos -n collector
kubectl logs job/minio-bucket-photos -n collector -c attendre-minio
kubectl logs job/minio-bucket-photos -n collector -c creer-bucket
kubectl logs job/minio-bucket-photos -n collector -c rendre-prive

# Politique d'admission présente.
kubectl get namespacedimagevalidatingpolicies -n collector
```

Accès local à l'API S3, à garder actif dans un terminal dédié :

```bash
kubectl port-forward -n collector svc/minio 9000:9000
```

Dans un autre terminal :

```bash
# Santé du serveur : HTTP 200 attendu.
curl -i http://localhost:9000/minio/health/ready

# Requête anonyme sur le bucket : refus attendu (HTTP 403, AccessDenied).
curl -i http://localhost:9000/collector-annonces-photos/
```

Contrôle complet avec le client `mc` installé sur le poste (facultatif). Les identifiants sont lus depuis le cluster sans être affichés :

```bash
export MC_HOST_collector="http://$(kubectl get secret minio-credentials -n collector -o jsonpath='{.data.MINIO_ROOT_USER}' | base64 -d):$(kubectl get secret minio-credentials -n collector -o jsonpath='{.data.MINIO_ROOT_PASSWORD}' | base64 -d)@localhost:9000"
mc ls collector                                         # collector-annonces-photos/
mc anonymous get collector/collector-annonces-photos   # aucun accès anonyme (private)
unset MC_HOST_collector
```

Persistance : supprimer le Pod (`kubectl delete pod minio-0 -n collector`), attendre qu'il redevienne prêt, puis relancer `mc ls collector` : le bucket et ses objets doivent toujours être présents.

## Création manuelle du bucket

Le Job est idempotent : `mc mb --ignore-existing` ne modifie pas un bucket existant, et `mc anonymous set private` garantit l'absence d'accès anonyme. Pour le relancer hors synchronisation Argo CD, relancer une synchronisation de `collector-local` ou, avec le port-forward et `MC_HOST_collector` ci-dessus :

```bash
mc mb --ignore-existing collector/collector-annonces-photos
mc anonymous set private collector/collector-annonces-photos
```

Hors Argo CD, un `kubectl apply` ne peut pas modifier un Job existant (champ `template` immuable) : supprimer d'abord `job/minio-bucket-photos`.

## Sécurité

- Le bucket n'est jamais public. Les photos seront lues et écrites par le backend, qui contrôlera les droits ; aucun identifiant S3 ne sera placé dans React.
- Aucune exposition hors du cluster : l'API S3 n'est joignable que par le Service interne, et localement par `kubectl port-forward`.
- La NetworkPolicy `minio-acces-restreint` n'autorise sur le port 9000 que le backend (`app: annonces-service`) et le Job du bucket. Son application dépend du plugin réseau (CNI) du cluster : vérifier qu'il prend en charge les NetworkPolicies avant d'en faire une garantie.
- Conteneurs non root (`65532`), profil seccomp `RuntimeDefault`, aucune élévation de privilèges, toutes les capacités Linux retirées, système de fichiers racine en lecture seule, ressources limitées et jeton d'API Kubernetes non monté.

## Limites et prochaines étapes

- Une seule instance, sans haute disponibilité ni sauvegarde automatique du volume.
- Trafic HTTP non chiffré à l'intérieur du cluster local.
- Le Job utilise les identifiants administrateur. Avant de connecter le backend, créer un utilisateur MinIO dédié, limité au bucket `collector-annonces-photos`, et le fournir au backend par un second Secret scellé.
