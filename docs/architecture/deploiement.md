# Déploiement GitOps — Collector

## Principe

La configuration Kubernetes est versionnée dans Git. Une image applicative publiée et signée n'est pas déployée automatiquement sans revue : le pipeline crée une PR GitOps distincte pour le frontend ou le backend.

## Parcours d'une modification

1. Création d'une branche fonctionnelle et d'une Pull Request vers `main`.
2. Exécution du pipeline de l'application modifiée : compilation, tests et contrôles de sécurité.
3. Après merge sur `main`, publication de l'image sur GHCR, signature et vérification Cosign.
4. Proposition d'une PR depuis `deploy/collector-frontend` ou `deploy/collector-backend`.
5. Revue du digest SHA-256 dans `infra/k8s/overlays/local/kustomization.yaml` et merge humain.
6. Synchronisation de `collector-local` par Argo CD, puis contrôles Kubernetes et Kyverno.

Les workflows vérifient que des modifications plus récentes de leur propre application ne rendent pas obsolète la version à proposer. Les deux PR peuvent néanmoins modifier le même fichier Kustomize : contrôler la présence des deux digests après chaque merge.

## Contrôles utiles

```bash
kubectl kustomize infra/k8s/overlays/local
kubectl get applications -n argocd
kubectl get pods -n collector
kubectl rollout status deployment/annonces-service -n collector
kubectl rollout status deployment/collector-frontend -n collector
kubectl rollout status statefulset/minio -n collector
```

Mise en place et vérifications de MinIO (digests, Secret scellé, bucket privé) : voir [MinIO](minio.md).

## Interfaces locales

Chaque commande doit rester active dans un terminal dédié :

```bash
kubectl port-forward -n collector svc/collector-frontend 8081:8080
kubectl port-forward -n argocd svc/argocd-server 8082:443
kubectl port-forward -n coroot svc/coroot-coroot 8083:8080
```

- Frontend : `http://localhost:8081`
- Argo CD : `https://localhost:8082`
- Coroot : `http://localhost:8083`

Ces URL sont locales à la machine exécutant les port-forwards, et non des adresses publiques de production.
