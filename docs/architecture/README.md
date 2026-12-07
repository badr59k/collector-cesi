# Architecture de Collector

## Objectif

Collector est une marketplace d'objets de collection. Le projet est actuellement un **socle technique opérationnel avec une interface de démonstration**, et non encore une marketplace transactionnelle complète.

## Composants existants

| Composant | Rôle | État |
|---|---|---|
| React / TypeScript / Vite | Interface Fanzine de neuf écrans | Déployé ; données en partie fictives |
| Nginx non privilégié | Distribution des fichiers statiques | Déployé |
| `annonces-service` (Spring Boot) | API initiale des annonces | Déployé ; fonctionnalités à enrichir |
| PostgreSQL | Persistance des données backend | Déployé |
| `messagerie-service` (Spring Boot) | Messagerie acheteur-vendeur, base PostgreSQL dédiée | Construit et testé ; manifests Kubernetes préparés, activation à venir |
| MinIO | Stockage objet S3 des photos d'annonces | Bucket privé, accès par le backend uniquement |
| GitHub Actions | Pipelines DevSecOps séparés | Opérationnel |
| GHCR et Cosign | Publication et signature des images | Opérationnel |
| Kyverno | Contrôle d'admission des images signées | Configuré |
| Argo CD | Synchronisation GitOps | Opérationnel en local |
| Coroot | Observabilité locale | Installé |

## Déploiement local

```text
                        GitHub / main
                              |
                      GitHub Actions CI
                              |
                         GHCR + Cosign
                              |
                      PR GitOps validée
                              |
                           Argo CD
                              |
                Kubernetes / namespace collector
                   /               |              \
          frontend React    annonces-service    PostgreSQL
                |
             Nginx :8080
```

Les ressources applicatives sont dans `infra/k8s/base/`, les politiques d'admission dans `infra/k8s/policies/` et la configuration locale Kustomize dans `infra/k8s/overlays/local/`.

## Sécurité et limites

- Les images applicatives sont utilisées par digest SHA-256 et signées en mode Cosign keyless.
- Le pipeline applique des contrôles avant la publication ; Kyverno ajoute une vérification d'admission.
- La partie frontend utilise encore des règles métier et données de démonstration. Les validations de sécurité et les autorisations doivent être implémentées côté backend.
- L'intégration Keycloak, la messagerie persistante, les paiements et le stockage durable des photos restent à développer.

## Pour aller plus loin

- [Déploiement GitOps](deploiement.md)
- [MinIO, stockage des photos](minio.md)
- [Photos des annonces (API et cohérence)](photos-annonces.md)
- [Microservice de messagerie (responsabilités, contrat interne, Keycloak)](messagerie-service.md)
- [Infrastructure Kubernetes de la messagerie (base dédiée, Secrets, activation)](messagerie-infrastructure.md)
- [Catalogue des outils](../outils/README.md)
