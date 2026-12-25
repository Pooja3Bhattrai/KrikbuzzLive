FROM node:22-alpine AS build
WORKDIR /app
COPY package.json package-lock.json ./
RUN npm ci
COPY . .
RUN npm run build

# nginx serves the files and passes /api and /ws on, so the browser talks to one address only.
FROM nginx:1.28-alpine
COPY nginx.conf.template /etc/nginx/templates/default.conf.template
COPY --from=build /app/dist /usr/share/nginx/html
# Where the API is, and the port to listen on. The image replaces both in the template at start.
ENV API_URL=http://backend:8080 PORT=80
# The nginx variable that holds the visitor's address. If a host's own proxy stands in front, all visitors would look like one:
# then set it to the header that proxy writes, for example $http_x_real_ip on Railway. Never do that without such a proxy.
ENV CLIENT_ADDRESS=\$remote_addr
# Only these two: everything else with a $ in the template belongs to nginx.
ENV NGINX_ENVSUBST_FILTER="^(API_URL|PORT|CLIENT_ADDRESS|NGINX_LOCAL_RESOLVERS)$" NGINX_ENTRYPOINT_LOCAL_RESOLVERS=1
EXPOSE 80
HEALTHCHECK --interval=10s --timeout=3s --retries=5 CMD wget -qO /dev/null "http://127.0.0.1:${PORT}/" || exit 1
