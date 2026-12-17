# syntax=docker/dockerfile:1
#
# Build the static frontend with Node 22 and serve it through nginx. The
# default build-time API base "/" makes browser requests same-origin so nginx
# proxies /api to the backend without browser CORS.

FROM node:22-alpine AS build
WORKDIR /app

COPY package.json package-lock.json ./
RUN npm ci

COPY . .
ARG VITE_API_BASE_URL=/
ENV VITE_API_BASE_URL=${VITE_API_BASE_URL}
RUN npm run build

FROM nginx:stable-alpine
COPY nginx.conf /etc/nginx/conf.d/default.conf
COPY --from=build /app/dist /usr/share/nginx/html
EXPOSE 80
