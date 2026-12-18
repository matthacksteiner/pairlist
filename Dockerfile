# Pinned Node patch release. CI checks that this line matches the Node version it
# tests with, so change both together (see docs/operations.md).
FROM node:24.24.0-alpine AS backup
WORKDIR /app
# /data and /backups are mount points for the named volumes. Docker copies this
# ownership into a new empty volume, so the unprivileged node user can write there.
RUN mkdir /data /backups && chown node /data /backups /app
COPY ops/backup.mjs ops/
USER node
ENV DATA=/data
CMD ["node","ops/backup.mjs","schedule"]

FROM backup AS app
USER root
RUN corepack enable
USER node
COPY --chown=node package.json pnpm-lock.yaml ./
# The pnpm store is only a download cache. Remove it so it does not stay in the layer.
RUN pnpm install --prod --frozen-lockfile \
 && rm -rf /home/node/.local/share/pnpm /home/node/.cache
# Only production modules allowed through .dockerignore (including service.js).
# Copied without --chown: the application code stays root-owned and read-only for node.
COPY server.js recurrence.js service.js todoist.js voice.js ./
COPY public public
ENV HOST=0.0.0.0
EXPOSE 3847
CMD ["node","server.js"]
