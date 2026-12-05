# Deploy Smart Found AI to Railway

The repository-root `Dockerfile` builds the Java backend with Java 17, copies
the existing MySQL Connector/J jar, and serves the existing HTML, CSS, and
JavaScript from the same process as the API. Railway detects this Dockerfile
automatically. No separate frontend service, Node.js installation, Maven, or
Gradle build is required.

The Docker build compiles all Java sources in `backend/src/`, including
`ApiServer.java`, and runs the server on the interface and port configured by
the hosting platform. The frontend calls the API using same-origin `/api`
paths.

## Deploy from GitHub

1. In Railway, create a project and choose **Deploy from GitHub repo**.
   Select `sirikotipranathi-cmd/Smart-Found-AI` and the branch to deploy.
2. Keep the service root directory at the repository root. Railway will detect
   and build the root-level `Dockerfile`.
3. In the same Railway project, add a MySQL database service. Keep it private;
   the application connects over Railway's private network and does not need
   public database access.
4. Add the database environment-variable references listed below to the
   application service.
5. Deploy the application. In the app service's **Settings → Networking**,
   generate a public domain.
6. Optionally set the service health-check path to `/api/test`. After the
   deployment is healthy, open `https://<generated-domain>/` and check
   `https://<generated-domain>/api/test`.

Railway supplies the `PORT` environment variable. The backend reads it and
binds to `0.0.0.0`; do not hardcode a port in the Railway service. The Dockerfile
exposes `8080` as its local/default port, while the Java server uses `8080`
when `PORT` is absent.

## Application environment variables

Add these three variables to the **application service** in Railway. The
examples assume the database service is named `MySQL`; if it has another name,
replace `MySQL` in each `${{MySQL.VARIABLE}}` reference with that service's
name. Railway resolves these references at runtime, so database credentials
do not need to be copied into source files.

| Variable | Value |
| --- | --- |
| `SMARTFIND_DB_URL` | `jdbc:mysql://${{MySQL.MYSQLHOST}}:${{MySQL.MYSQLPORT}}/${{MySQL.MYSQLDATABASE}}?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=UTC` |
| `SMARTFIND_DB_USER` | `${{MySQL.MYSQLUSER}}` |
| `SMARTFIND_DB_PASSWORD` | `${{MySQL.MYSQLPASSWORD}}` |

These references use the MySQL service's `MYSQLHOST`, `MYSQLPORT`,
`MYSQLDATABASE`, `MYSQLUSER`, and `MYSQLPASSWORD` variables. Keep the database
and application services in the same Railway project/environment so the
private hostname resolves.

`PORT` is supplied by Railway and is not one of the database variables to
copy. If configuring a different host, provide its assigned `PORT` and the
application will use it.

The existing local `localhost` URL and root-user defaults in
`backend/src/DBConnection.java` are only fallbacks for local development.
Railway production must have all three `SMARTFIND_DB_*` variables set as above.
The Docker image sets `SMARTFIND_WEB_ROOT=/app`, so it does not depend on a
local computer path. The Windows `start.bat` and `start.ps1` scripts remain for
local development and are not used by the container.

## Database setup and persistence

Railway's MySQL service provides the database named by `MYSQLDATABASE`. The
application's existing startup initializer creates or updates the
`users`, `items`, `notifications`, and `handover_requests` tables inside that
database. Its database account must have the needed table create/alter and
data read/write permissions. The configured database itself should exist
before the app starts; the app's fallback attempt to create a missing database
may not be permitted by a managed database provider.

Keep the Railway MySQL service and its storage persistent. User accounts,
reports, notifications, handover requests, and report images are stored there.
Configure database backups in Railway before relying on the service for
important data.

## Local checks and limitations

To build the image locally from the repository root:

```sh
docker build -t smart-found-ai .
```

For local development, set `SMARTFIND_DB_URL`, `SMARTFIND_DB_USER`, and
`SMARTFIND_DB_PASSWORD` for your local MySQL instance and run `start.bat`.
Do not use production database credentials in local files or commit secret
values.

Authentication tokens are currently stored in server memory. Use one app
instance: a restart clears active sessions, and multiple instances may not
recognize sessions created by another instance. Durable/shared session storage
would require an application change.
