# Stage 1: Build Next.js static export (out/)
FROM node:22-alpine AS builder
WORKDIR /app
ARG NPM_REGISTRY=https://registry.npmmirror.com
COPY frontend/package.json frontend/package-lock.json* ./
RUN npm install --registry=${NPM_REGISTRY} --no-audit --no-fund
COPY frontend/ ./
ARG NEXT_PUBLIC_PROVIDER_MODE=locked
ARG NEXT_PUBLIC_LOCKED_PROVIDER_BASE_URL=https://ai.lihq.chat/v1
ARG NEXT_PUBLIC_LOCKED_PROVIDER_APPLY_URL=https://ai.lihq.chat
ARG NEXT_PUBLIC_LOCKED_PROVIDER_NAME=官方 AI 算力中转
ENV NEXT_PUBLIC_PROVIDER_MODE=${NEXT_PUBLIC_PROVIDER_MODE}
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
