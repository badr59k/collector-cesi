# Etape 1 : compiler notre application React.
FROM node:24-alpine AS build

WORKDIR /app

# Installer les dependances npm.
COPY package.json package-lock.json ./
RUN npm ci

# Copier et compiler le frontend.
COPY . .
RUN npm run build

# Etape 2 : servir le frontend avec Nginx.
FROM nginxinc/nginx-unprivileged:stable-alpine

# Passer temporairement en root pour appliquer les correctifs.
USER root

# Supprimer les modules inutiles et appliquer les correctifs.
RUN apk del nginx-module-geoip nginx-module-image-filter nginx-module-njs nginx-module-xslt \
    && sed -i -E '/^nginx=/s/=[^[:space:]]+$//' /etc/apk/world \
    && apk upgrade --available --no-cache \
    && nginx -t \
    && rm -f /tmp/nginx.pid

# Revenir a l'utilisateur non privilegie.
USER 101

# Copier uniquement les fichiers compiles.
COPY --from=build /app/dist /usr/share/nginx/html

# Exposer le port HTTP sans privileges root.
EXPOSE 8080