FROM node:22-bookworm-slim AS build
WORKDIR /build/frontend
COPY frontend/package.json frontend/package-lock.json ./
RUN --mount=type=cache,target=/root/.npm npm ci --no-audit --no-fund
COPY frontend/ ./
COPY src/main/resources/scene-types.json /build/src/main/resources/scene-types.json
RUN npm run build

FROM nginx:1.28-alpine
COPY deploy/nginx.conf /etc/nginx/nginx.conf
COPY --from=build /build/frontend/dist/ /srv/
USER nginx
ENTRYPOINT ["nginx", "-g", "daemon off;"]
