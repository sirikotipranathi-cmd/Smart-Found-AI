# Cloud deployment

SmartFind AI can be built as a Docker image. The container compiles the Java
backend from `backend/src`, includes the existing MySQL Connector/J jar and
serves the existing frontend from the same origin. The Windows `start.bat` and
`start.ps1` scripts remain available for local development.

## Required configuration

Set these environment variables in the hosting platform's service settings.
Do not commit production credentials to the repository.

| Variable | Required | Description |
| --- | --- | --- |
| `PORT` | Platform-provided | HTTP port assigned by the hosting platform. Defaults to `8080` for local/container use. |
| `SMARTFIND_DB_URL` | Yes | JDBC URL for the managed MySQL database, including its database name. |
| `SMARTFIND_DB_USER` | Yes | MySQL account used by the application. |
| `SMARTFIND_DB_PASSWORD` | Yes | Password for that MySQL account. |

For example, the URL has the form
`jdbc:mysql://<mysql-host>:3306/<database>?useSSL=true&serverTimezone=UTC`.
Use the connection options and TLS settings required by your MySQL provider.
The existing local defaults in `DBConnection` are intended for development,
not cloud deployments.

Create the named database in the managed MySQL service before starting the
application, and grant the configured account the table creation, alteration,
read, write, update, and delete permissions needed by the app. At startup,
the existing schema initializer creates or updates the `users`, `items`,
`notifications`, and `handover_requests` tables. If the named database does
not exist, its existing fallback attempts `CREATE DATABASE`, which may require
additional privileges from the provider. Keep the managed database persistent;
report and account data, including report images, is stored in MySQL.

## Build and run

Build from the repository root:

```sh
docker build -t smartfind-ai .
```

For a local container, provide the database values and publish the default
port:

```sh
docker run --rm -p 8080:8080 \
  -e PORT=8080 \
  -e SMARTFIND_DB_URL="jdbc:mysql://<mysql-host>:3306/<database>?useSSL=true&serverTimezone=UTC" \
  -e SMARTFIND_DB_USER="<database-user>" \
  -e SMARTFIND_DB_PASSWORD="<database-password>" \
  smartfind-ai
```

On a cloud platform, deploy the image built from this Dockerfile, configure
the three `SMARTFIND_DB_*` variables as secrets/settings, and allow the
platform to supply `PORT`. The server binds to all network interfaces on that
port. The frontend and API are served by the same process, and the frontend's
existing relative `/api` requests therefore continue to use the deployed
origin. A simple readiness check is `GET /api/test`.

## Runtime behavior to account for

Authentication tokens are currently held in process memory. Run one
application instance to preserve the existing session behavior: restarting
the instance clears active sessions, and requests routed to multiple
instances may not recognize a token created by another instance. Supporting
multiple replicas or durable sessions would require a separate session-storage
change.
