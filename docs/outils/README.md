# Outils DevSecOps — Collector

Ce dossier présente les outils utilisés dans Collector. Chaque fiche conserve le format **« À quoi ça sert ? »** et **« Dans Collector : »**.

## Frontend

- [React](frontend/react.md) — Interface utilisateur.
- [TypeScript](frontend/typescript.md) — Typage du code frontend.
- [Vite](frontend/vite.md) — Développement et compilation.
- [Vitest](frontend/vitest.md) — Tests frontend.
- [Oxlint](frontend/oxlint.md) — Analyse statique du code React.

## CI/CD et GitOps

- [GitHub Actions](ci-cd/github-actions.md)
- [Checkout](ci-cd/checkout.md)
- [Setup Java](ci-cd/setup-java.md)
- [Maven](ci-cd/maven.md)
- [GHCR](ci-cd/ghcr.md)
- [GitOps](ci-cd/gitops.md)
- [Argo CD](ci-cd/argocd.md)

## Qualité et tests

- [Checkstyle](qualite/checkstyle.md)
- [JUnit](qualite/junit.md)
- [MockMvc](qualite/mockmvc.md)
- [JaCoCo](qualite/jacoco.md)
- [SonarQube Cloud](qualite/sonarqube-cloud.md)

## Sécurité

- [CodeQL](securite/codeql.md)
- [Gitleaks](securite/gitleaks.md)
- [Trivy](securite/trivy.md)
- [Hadolint](securite/hadolint.md)
- [Syft](securite/syft.md)
- [Cosign](securite/cosign.md)
- [Kyverno](securite/kyverno.md)
- [Semgrep](securite/semgrep.md)
- [Sealed Secrets](securite/sealed-secrets.md)

## Conteneurisation et orchestration

- [Docker](conteneurisation/docker.md)
- [Docker multi-stage](conteneurisation/docker-multistage.md)
- [Nginx](conteneurisation/nginx.md)
- [Kubernetes](conteneurisation/k8s.md)
- [Kustomize](conteneurisation/kustomize.md)
- [Helm](conteneurisation/helm.md)

## Base de données

- [PostgreSQL](base-de-donnees/postgresql.md)

## Observabilité

- [Coroot](observabilite/coroot.md)
- [Prometheus](observabilite/prometheus.md)
- [ClickHouse](observabilite/clickhouse.md)
- [eBPF](observabilite/ebpf.md)

Pour comprendre l'assemblage de ces outils, consulter [l'architecture de Collector](../architecture/README.md).
