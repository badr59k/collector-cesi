# GitHub Actions

**À quoi ça sert ?** Automatise les tests, les contrôles de qualité, les analyses de sécurité et les étapes de publication ou de déploiement d'une application.

**Dans Collector :** deux workflows distincts contrôlent le backend Spring Boot et le frontend React. Sur les Pull Requests, chacun se déclenche lorsque les fichiers de son application ou de son workflow changent. Après un push sur `main`, les étapes de publication signent les images Docker avec Cosign, puis GitOps propose une PR de déploiement dédiée à l'application concernée.
