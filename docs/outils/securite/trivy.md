# Trivy

**À quoi ça sert ?** Recherche des vulnérabilités connues et d'autres problèmes de sécurité dans les dépendances, images et configurations.

**Dans Collector :** les deux pipelines analysent les dépendances et les images Docker. Les scans d'images bloquent la publication en cas de vulnérabilités HIGH ou CRITICAL détectées selon les critères configurés dans les workflows. Des contrôles Kubernetes sont également exécutés dans le pipeline backend.
