# Kyverno

**À quoi ça sert ?** Permet de définir et d'appliquer des politiques de sécurité sur les ressources Kubernetes.

**Dans Collector :** Deux politiques dans `infra/k8s/policies/` contrôlent les images backend et frontend. Lors de la création des Pods, elles vérifient les signatures Cosign keyless et l'identité des workflows GitHub Actions attendus.
