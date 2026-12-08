#!/bin/sh
set -eu

# Altare preserves only the configured data folder across Docker image redeploys.
# Keep SSH client configuration and the private key there, then expose it at the
# normal OpenSSH location for the Docker CLI's ssh:// transport.
mkdir -p /data/.ssh
chmod 700 /data/.ssh
if [ -e "$HOME/.ssh" ] && [ ! -L "$HOME/.ssh" ]; then
  # Preserve any pre-existing key material on first boot.
  cp -R "$HOME/.ssh/." /data/.ssh/ 2>/dev/null || true
  chmod 700 /data/.ssh
  chmod 600 /data/.ssh/* 2>/dev/null || true
  rm -rf "$HOME/.ssh"
fi
if [ ! -e "$HOME/.ssh" ]; then
  ln -s /data/.ssh "$HOME/.ssh"
fi

exec "$@"
