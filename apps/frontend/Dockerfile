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

# Copier uniquement les fichiers compiles.
COPY --from=build /app/dist /usr/share/nginx/html

# Exposer le port HTTP sans privileges root.
EXPOSE 8080