# syntax=docker/dockerfile:1

# CodeSpace agent server (the "Free server" / Render bridge).
# Build from this folder:
#   docker build -t codespace-agent .
#   docker run -p 8787:8787 -e CODESPACE_API_TOKEN=change-me codespace-agent
#
# The Docker CLI below is required by the sandbox engine. It does not start a
# daemon inside this image. For real containers, either:
#   1. run this image on a Linux host and mount /var/run/docker.sock (see
#      docker-compose.sandbox-host.yml), or
#   2. point DOCKER_HOST at a remote Docker daemon over TLS or SSH.
# Altare Docker Apps cannot provide a Docker daemon/socket themselves. Use an
# Altare Workstation (full Linux VM with Docker) as the remote sandbox host.
FROM docker:27-cli AS dockercli

FROM node:22-bookworm-slim
COPY --from=dockercli /usr/local/bin/docker /usr/local/bin/docker

ENV NODE_ENV=production \
    PORT=8787 \
    CODESPACE_HOST=0.0.0.0 \
    MY_AGENT_DATA_DIR=/data \
    CHROME_PATH=/usr/bin/chromium \
    CODESPACE_CHROME_NO_SANDBOX=1 \
    npm_config_update_notifier=false

# git/python are used by the coding tools; Chromium powers the Browser panel.
# openssh-client is used by Docker CLI's SSH transport (DOCKER_HOST=ssh://...).
# The persistent /data/.ssh directory is linked into the node user's home by
# docker-entrypoint.sh, so SSH keys/config survive image redeploys.
RUN apt-get update \
 && apt-get install -y --no-install-recommends \
      ca-certificates \
      chromium \
      curl \
      fonts-liberation \
      git \
      openssh-client \
      procps \
      python3 \
      python3-pip \
      python3-venv \
 && rm -rf /var/lib/apt/lists/*

WORKDIR /app

# Install only runtime dependencies. There are no native modules in this package.
COPY package.json ./
RUN npm install --omit=dev --no-audit --no-fund

COPY . .
COPY docker-entrypoint.sh /usr/local/bin/codespace-docker-entrypoint
RUN chmod 0755 /usr/local/bin/codespace-docker-entrypoint \
 && mkdir -p /data /workspace \
 && chown -R node:node /app /data /workspace

USER node

EXPOSE 8787

HEALTHCHECK --interval=30s --timeout=5s --start-period=20s --retries=3 \
  CMD node -e "fetch('http://127.0.0.1:' + (process.env.PORT || 8787) + '/healthz').then(r => process.exit(r.ok ? 0 : 1)).catch(() => process.exit(1))"

ENTRYPOINT ["/usr/local/bin/codespace-docker-entrypoint"]
CMD ["node", "agent-server.js", "/workspace"]
