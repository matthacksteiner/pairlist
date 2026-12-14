FROM node:24.24.0-alpine AS backup
WORKDIR /app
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
RUN pnpm install --prod --frozen-lockfile
# Only production modules allowed through .dockerignore (including service.js).
COPY server.js recurrence.js service.js todoist.js ./
COPY public public
ENV HOST=0.0.0.0
CMD ["node","server.js"]
