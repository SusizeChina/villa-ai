# Stage 1: Build Next.js static export (out/)
FROM node:22-alpine AS builder
WORKDIR /app
ARG NPM_REGISTRY=https://registry.npmmirror.com
COPY frontend/package.json frontend/package-lock.json* ./
RUN --mount=type=cache,target=/root/.npm \
    for registry in "$NPM_REGISTRY" https://registry.npmjs.org; do \
      npm ci --registry="$registry" --replace-registry-host=always --prefer-offline --no-audit --no-fund \
        --fetch-retries=1 --fetch-retry-mintimeout=2000 --fetch-timeout=30000 --maxsockets=8 \
        && test -x node_modules/.bin/next && exit 0; \
    done; exit 1
COPY frontend/ ./
ARG NEXT_PUBLIC_PROVIDER_MODE
ARG NEXT_PUBLIC_LOCKED_PROVIDER_BASE_URL=https://ai.lihq.chat/v1
ARG NEXT_PUBLIC_LOCKED_PROVIDER_APPLY_URL=https://ai.lihq.chat
ARG NEXT_PUBLIC_LOCKED_PROVIDER_NAME=官方 AI 算力中转
ENV NEXT_PUBLIC_LOCKED_PROVIDER_BASE_URL=${NEXT_PUBLIC_LOCKED_PROVIDER_BASE_URL}
ENV NEXT_PUBLIC_LOCKED_PROVIDER_APPLY_URL=${NEXT_PUBLIC_LOCKED_PROVIDER_APPLY_URL}
ENV NEXT_PUBLIC_LOCKED_PROVIDER_NAME=${NEXT_PUBLIC_LOCKED_PROVIDER_NAME}
RUN npm run build

# Stage 2: Lightweight Nginx unified gateway serving static web + reverse-proxying /api and /files
FROM nginx:1.27-alpine
COPY deploy/nginx/default.conf /etc/nginx/conf.d/default.conf
COPY --from=builder /app/out /usr/share/nginx/html
EXPOSE 80
CMD ["nginx", "-g", "daemon off;"]
