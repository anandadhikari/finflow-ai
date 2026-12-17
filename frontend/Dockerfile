# syntax=docker/dockerfile:1
# Build the static SPA with Node 22, then serve it from non-root Nginx on port 8080.
FROM node:22-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
# Build-time public value only. Never pass secrets as VITE_* arguments.
ARG VITE_API_BASE_URL=http://localhost:8080
ENV VITE_API_BASE_URL=$VITE_API_BASE_URL
RUN npm run build

FROM nginxinc/nginx-unprivileged:stable-alpine AS runtime
# Public API origin used in the Content-Security-Policy connect-src. Override at run time.
ENV API_ORIGIN=http://localhost:8080
COPY --from=build /app/dist /usr/share/nginx/html
# The image entrypoint runs envsubst on templates and writes /etc/nginx/conf.d/default.conf.
COPY nginx.conf /etc/nginx/templates/default.conf.template
EXPOSE 8080
HEALTHCHECK --interval=30s --timeout=3s --start-period=5s --retries=3 \
  CMD wget -qO- http://127.0.0.1:8080/healthz >/dev/null || exit 1
