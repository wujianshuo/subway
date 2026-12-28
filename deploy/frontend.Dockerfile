# 前端构建 + Nginx 站点。构建阶段需要 Node 20+。
FROM node:20-alpine AS build
# AMap JS key injected at build time from deploy/.env (never committed).
ARG VITE_AMAP_WEB_KEY
ARG VITE_AMAP_SECURITY_CODE
ENV VITE_AMAP_WEB_KEY=$VITE_AMAP_WEB_KEY
ENV VITE_AMAP_SECURITY_CODE=$VITE_AMAP_SECURITY_CODE

WORKDIR /source
COPY frontend/package.json frontend/package-lock.json ./
RUN npm ci
COPY frontend/ ./
RUN npm run build

FROM nginx:1.27-alpine
COPY deploy/nginx/metro2.conf /etc/nginx/conf.d/default.conf
COPY --from=build /source/dist /usr/share/nginx/html
EXPOSE 80 443
