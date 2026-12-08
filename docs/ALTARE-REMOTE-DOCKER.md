# Altare remote Docker for CodeSpace

This setup keeps the existing CodeSpace Backend Docker App as the HTTPS API and
uses an **Altare Workstation** as the separate Docker Engine host for CodeSpace's
existing sandbox manager.

## Why a Workstation is required

An Altare Docker App runs an application image; it is not a Docker host and cannot
mount a host Docker socket. Altare Workstations are full Linux VMs with their own
kernel and Docker support. Create a **Server** workstation and select the
**Developer tools** preset (Docker, Node.js, Python and Git).

## 1. Create the Altare Workstation

In Altare Console:

1. Apps → Create → Workstation.
2. Choose **Server**, Ubuntu 24.04, and **Developer tools**.
3. Choose a size suitable for the workload. Android builds need more memory and
   disk than small Node/Python tests; start with the largest size included in
   your plan that you can afford.
4. Add an SSH public key for the backend connection.
5. Create the workstation and record its SSH hostname and port from Overview.

Do not expose the Docker TCP API publicly. CodeSpace connects using Docker CLI's
SSH transport over the workstation's existing SSH endpoint.

## 2. Prepare the workstation

Log in using the workstation's SSH command and verify Docker is available:

```sh
docker version
docker info
```

The workstation login user must be in the `docker` group (the Developer tools
preset does this). Docker group access is effectively root access on that
workstation. Use a dedicated workstation only for trusted CodeSpace build jobs.

## 3. Create a dedicated SSH key for the backend

Generate a new Ed25519 key pair on a trusted computer. Do not reuse your personal
SSH key. Add the **public** key to the workstation's SSH keys.

Upload the **private** key to the backend app's persistent data directory:

```
/data/.ssh/id_ed25519
```

The backend image links `/home/node/.ssh` to `/data/.ssh`, so this key and its
SSH configuration survive redeploys. Set the private key file mode to 0600 and
the directory mode to 0700.

Add the workstation host key to `/data/.ssh/known_hosts`. Verify its fingerprint
against a trusted Altare-provided value or a fingerprint obtained through the
Altare console before trusting it. Do not disable host-key checking.

## 4. Configure SSH

Create `/data/.ssh/config` with the actual hostname, SSH port and username shown
on the workstation's Overview:

```sshconfig
Host codespace-altare-docker
  HostName YOUR_WORKSTATION_HOSTNAME
  Port YOUR_WORKSTATION_SSH_PORT
  User YOUR_WORKSTATION_USERNAME
  IdentityFile /home/node/.ssh/id_ed25519
  IdentitiesOnly yes
  BatchMode yes
  StrictHostKeyChecking yes
  UserKnownHostsFile /home/node/.ssh/known_hosts
```

Set permissions:

```sh
chmod 700 /data/.ssh
chmod 600 /data/.ssh/config /data/.ssh/id_ed25519
chmod 644 /data/.ssh/known_hosts
```

## 5. Configure the existing CodeSpace Backend Docker App

In its Settings → Image → Variables, add:

```text
DOCKER_HOST=ssh://codespace-altare-docker
```

Do not replace the existing `CODESPACE_API_TOKEN`, public-host settings, port,
or data folder. Save and let Altare restart the app.

## 6. Verify the connection

After the updated image is deployed, the backend's Docker CLI should connect to
the workstation through SSH. Check CodeSpace's sandbox capabilities endpoint
using its existing API token. The Docker provider should report
`available: true` and a healthy Docker server. Then create a small Node or
Python sandbox, run a harmless test, and destroy it.

If it reports unavailable, inspect the backend logs for SSH authentication,
host-key, or Docker permission errors. Never paste private keys or API tokens
into logs or chat.

## Resource and security notes

- The backend's sandbox manager defaults to one concurrent sandbox. Keep that
  limit until workstation memory/disk limits and cleanup are validated.
- Docker access on the workstation is privileged. Keep its SSH key dedicated,
  restrict workstation access, and do not use it for personal workloads.
- CodeSpace's Docker sandbox defaults to no network, a read-only root filesystem,
  dropped Linux capabilities, non-root execution, and bounded resources.
- Android APK builds may need a dedicated Android SDK/JDK build image/profile and
  larger per-sandbox memory/disk settings. A working Docker connection alone does
  not mean Android APK building is already configured.
- The current backend sandbox profiles do not yet include a dedicated Android
  SDK profile. Add and test that separately before advertising APK builds as ready.
