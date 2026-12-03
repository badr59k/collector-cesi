# Collector — Marketplace d'objets de collection

Projet CESI — Bloc 3 | React · Spring Boot · PostgreSQL · DevSecOps

Collector est un projet de marketplace d'objets de collection. Il associe une interface React à une API Spring Boot, déployées sur Kubernetes avec une chaîne CI/CD intégrant des contrôles de qualité et de sécurité.

> **État du projet :** le socle technique et l'interface Fanzine sont opérationnels. Les annonces affichées côté frontend sont encore des données de démonstration ; l'authentification, les transactions et la plupart des parcours métier restent à connecter aux API.

## Technologies

| Domaine | Technologies |
|---|---|
| Frontend | React, TypeScript, Vite, Nginx |
| Backend | Java 21, Spring Boot, Maven |
| Données | PostgreSQL 17 |
| Qualité et tests | Oxlint, Vitest, Testing Library, JUnit, MockMvc, JaCoCo, Checkstyle, SonarQube Cloud |
| Sécurité | Semgrep, Gitleaks, Trivy, Hadolint, Syft, Cosign, Kyverno, Sealed Secrets |
| Conteneurs et déploiement | Docker, GHCR, Kubernetes, Kustomize, GitHub Actions, Argo CD |
| Observabilité | Coroot, Prometheus, ClickHouse, eBPF |

## Architecture actuelle

```text
                  GitHub / GitHub Actions
                           |
                   Tests et scans sécurité
                           |
                  GHCR + signature Cosign
                           |
             Pull requests GitOps par application
                           |
                     Argo CD (main)
                           |
                 Kubernetes (namespace collector)
                   /          |           \
            React/Nginx   Spring Boot   PostgreSQL
              frontend  annonces-service
```

Les images applicatives sont référencées dans Kustomize par **digest SHA-256**. Les politiques Kyverno vérifient leur signature Cosign lors de l'admission des Pods. Le cluster local est supervisé avec Coroot.

Pour le détail, consulter [l'architecture](docs/architecture/README.md).

## Démarrage local

### Prérequis

- Git et Docker Desktop ; Kubernetes activé pour tester le déploiement local ;
- Node.js 24 et npm pour le frontend ;
- Java 21 pour développer le backend.

### Frontend

```bash
cd apps/frontend
npm ci
npm run dev
```

Ouvrir l'URL affichée par Vite (habituellement `http://localhost:5173`).

```bash
npm run lint
npm run test
npm run build
```

### Base de données locale

Le fichier `infra/docker-compose.yml` démarre PostgreSQL sur `127.0.0.1:5434`. Il attend la configuration locale des variables `POSTGRES_USER` et du secret `infra/secrets/postgres_password.txt` (ne jamais commiter ces secrets).

```bash
# Après préparation des variables et du fichier secret local :
docker compose -f infra/docker-compose.yml up -d
```

### Backend

```bash
cd apps/backend/annonces-service
./mvnw test
./mvnw spring-boot:run
```

Sous Windows, utiliser `mvnw.cmd` si nécessaire. Pour démarrer le backend avec PostgreSQL, configurer au préalable les paramètres de connexion attendus par Spring Boot.

## Déploiement Kubernetes local

Les manifests sont organisés dans `infra/k8s/base/`, `infra/k8s/policies/` et `infra/k8s/overlays/local/`.

```bash
kubectl kustomize infra/k8s/overlays/local
kubectl get applications -n argocd
kubectl get pods -n collector
```

Argo CD synchronise l'overlay local depuis Git. Éviter les modifications manuelles durables dans le cluster : le dépôt Git est la source de vérité.

Pour consulter les interfaces via un port-forward (une commande par terminal) :

```bash
kubectl port-forward -n collector svc/collector-frontend 8081:8080
kubectl port-forward -n argocd svc/argocd-server 8082:443
kubectl port-forward -n coroot svc/coroot-coroot 8083:8080
```

- Frontend : `http://localhost:8081`
- Argo CD : `https://localhost:8082` (certificat local potentiellement auto-signé)
- Coroot : `http://localhost:8083`

## CI/CD et GitOps

Les workflows applicatifs sont dans `.github/workflows/` :

1. Une PR qui modifie `apps/frontend/**` lance la CI frontend ; une PR qui modifie `apps/backend/**` lance la CI backend. Les modifications de leurs propres workflows déclenchent également leurs contrôles.
2. Après un push admissible sur `main`, les pipelines publient les images sur GHCR et les signent avec Cosign, sous réserve de réussite des contrôles.
3. GitOps propose des PR distinctes : `deploy/collector-frontend` et `deploy/collector-backend`.
4. Après validation humaine et merge, Argo CD synchronise Kubernetes.

Voir le [fonctionnement des déploiements](docs/architecture/deploiement.md) et les [fiches des outils](docs/outils/README.md).

## État fonctionnel et prochaines étapes

**Déjà en place :** interface Fanzine de neuf écrans, données de démonstration, backend initial, PostgreSQL, conteneurisation et contrôles DevSecOps.

**À développer :** authentification Keycloak/OIDC, API CRUD complète des annonces, connexion des écrans React à l'API, stockage de photos, modération côté serveur, messagerie et commandes/paiement en environnement de test.

Les règles de commission, de contrôle d'annonces et de détection de coordonnées présentes dans le frontend sont indicatives : toute règle de sécurité ou autorisation doit aussi être appliquée côté serveur.

## Documentation

- [Vue d'ensemble de l'architecture](docs/architecture/README.md)
- [Chaîne de déploiement GitOps](docs/architecture/deploiement.md)
- [Catalogue des outils DevSecOps](docs/outils/README.md)
- [Documentation frontend](apps/frontend/README.md)
- [Installation Coroot locale](infra/coroot/README.md)

## Contexte

Projet pédagogique CESI — Bloc 3. L'environnement Kubernetes documenté est local (Docker Desktop) ; il ne constitue pas, à lui seul, une mise en production publique.
