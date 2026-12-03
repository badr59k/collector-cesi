# GitOps

**À quoi ça sert ?** Fait de Git la source de vérité de la configuration de déploiement. Les changements d'infrastructure sont relus et historisés comme du code.

**Dans Collector :** les pipelines proposent une Pull Request GitOps pour mettre à jour le digest SHA-256 des images dans `infra/k8s/overlays/local/kustomization.yaml`. Les branches `deploy/collector-frontend` et `deploy/collector-backend` sont séparées. Après validation humaine et fusion sur `main`, Argo CD synchronise automatiquement les manifests. Les jobs vérifient qu'aucun commit plus récent concernant leur application ne rend l'image obsolète.
