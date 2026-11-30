# The image of the web interface. Built from the web folder:
#   docker build --build-arg NODE_VERSION=26 --build-arg NGINX_VERSION=1.31.7 web
# "make up-all" does that through Docker Compose, with the versions in web/.node-version and
# .nginx-version.

ARG NODE_VERSION=26
ARG NGINX_VERSION=1.31.7

# --- Build: installs the dependencies and builds the files a browser is sent. Nothing of this
# stage is in the image. ---
FROM node:${NODE_VERSION}-alpine AS build
WORKDIR /web

# pnpm, at the version package.json names.
COPY package.json ./
RUN npm install --global "$(node --print "require('./package.json').packageManager")"

# The dependencies first, exactly as the lock file names them, so that this step is only done
# again when they change. pnpm-workspace.yaml says which of them may run install scripts; pnpm
# refuses to install without it.
COPY pnpm-lock.yaml pnpm-workspace.yaml ./
RUN --mount=type=cache,target=/root/.local/share/pnpm/store \
    pnpm install --frozen-lockfile

COPY . .
RUN pnpm build

# --- The image itself: a web server and the built files, nothing else. This variant of the
# nginx image runs as an ordinary user, not as root, and so listens on 8080 and not on 80. ---
FROM nginxinc/nginx-unprivileged:${NGINX_VERSION}-alpine

# The image fills in the address of the server from API_URL when the container starts.
COPY nginx.conf.template /etc/nginx/templates/default.conf.template
COPY --from=build /web/dist /usr/share/nginx/html

# Where requests for /api are passed on to. Docker Compose sets it to the API's service.
ENV API_URL=http://api:8080
# Has the image put the container's name servers in NGINX_LOCAL_RESOLVERS, for the template.
ENV NGINX_ENTRYPOINT_LOCAL_RESOLVERS=1
EXPOSE 8080
