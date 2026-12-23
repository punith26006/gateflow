FROM nginxinc/nginx-unprivileged:mainline-alpine-slim@sha256:a8cb0f33d51fa107c96fd2bd3a71aaf564ec131e9d2bdf8700944f0ed8b170d7
USER root
RUN apk upgrade --no-cache
USER 101
COPY deploy/edge/nginx.conf.template /etc/nginx/templates/default.conf.template
COPY deploy/public/ /usr/share/nginx/html/
