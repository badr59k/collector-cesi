# Kubernetes (K8s)

**À quoi ça sert ?** Orchestre les applications conteneurisées : création et redémarrage des Pods, exposition des services, stockage, mise à l'échelle et déploiements progressifs.

**Dans Collector :** le cluster local Docker Desktop héberge le frontend React/Nginx, deux réplicas du backend Spring Boot et PostgreSQL dans le namespace `collector`. Les Deployments et le StatefulSet sont décrits dans `infra/k8s/`. Les probes surveillent la disponibilité, et les politiques Kyverno vérifient les signatures des images applicatives.
