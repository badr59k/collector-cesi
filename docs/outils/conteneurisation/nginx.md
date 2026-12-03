# Nginx

**À quoi ça sert ?** Est un serveur web capable de distribuer efficacement des fichiers statiques.

**Dans Collector :** Le build Vite du frontend est copié dans une image `nginx-unprivileged`. L'application est exposée sur le port 8080 à l'intérieur du conteneur. Le routage React utilise les fragments d'URL (`#/...`), sans règle de réécriture Nginx.
