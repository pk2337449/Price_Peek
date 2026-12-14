# Hosting PricePeek

Use a single Java 17 server with a writable persistent disk. Do not run multiple replicas with this local SQLite file and in-memory sessions. The local app uses port 8081. Stop it before starting another instance on the same port.

## Option A — executable jar

Copy the packaged jar to a new service directory. Configure the following variables through the hosting provider's settings. Keep credentials outside the repository.

| Variable | Setting |
|---|---|
| SERVER_PORT | Optional override. Otherwise the app uses PORT or defaults to 8081 |
| SERVER_ADDRESS | 0.0.0.0 inside a managed container or 127.0.0.1 behind a local reverse proxy |
| SPRING_DATASOURCE_URL | jdbc:sqlite:/data/pricepeek.db?foreign_keys=on |
| SERPAPI_KEY | Your private provider key |
| PRICEPEEK_MAIL_USER | Your sender Gmail address |
| PRICEPEEK_MAIL_PASSWORD | An app password for this sender |
| SERVER_SERVLET_SESSION_COOKIE_SECURE | true when served over HTTPS |

Mount persistent storage at /data and grant write access to the service user. Start with `java -jar pricepeek-1.0.jar`. Route HTTPS to the service and use GET / for health checks. Confirm that outbound SMTP to the configured provider is available.

## Option B — Docker Compose

Set the same provider and mail variables in the host environment. Run `docker compose up --build -d` in the source folder. The container writes to a named volume and exposes the app on the host loopback interface. Route HTTPS to 127.0.0.1:8081 and enable secure cookies in the service environment for a public deployment. The image uses UID 10001. For a mounted disk, give this UID write access. Stop with `docker compose down` and keep the volume.

## Launch checks

1. Use a fresh database. Set PRICEPEEK_ADMIN_EMAIL and PRICEPEEK_ADMIN_PASSWORD together in Render before starting the updated app. Use a Gmail address and a unique 8–128 character PricePeek password without leading or trailing spaces. Keep both settings private and outside Git. On a fresh database the app creates the administrator at startup. An existing administrator keeps their stored password. An existing shopper with that address blocks startup to prevent accidental promotion. Leave both variables unset to disable automatic creation. The project includes no default admin credentials.
2. Confirm that the shop opens, a shopper can log in, and an ordinary account cannot open admin data. Restart once and confirm the same shopper can log in again.
3. Check a single live comparison and confirm the model and delivery at the seller. Check the reset email with a mailbox you own. Do not share any codes.
4. Before a public launch, configure HTTPS, request limits for paid API calls, data retention and backups. The current registration form validates email format without proving ownership. Review access and privacy requirements with the institution.
5. Stop the service before copying the SQLite file for an offline backup. Keep the previous jar and database snapshot together for rollback.

The included Java package was tested locally. Docker and an internet-hosted deployment were not tested in this workspace.

## Render Blueprint

The included render.yaml defaults to a free demo. SQLite data can disappear on restart or redeploy. Use test accounts only. For durable storage, choose a paid instance and mount a persistent disk at /data before creating real accounts.

Connect the private source repository at https://dashboard.render.com/blueprints/new and select main. Enter SERPAPI_KEY in Render when prompted. Review the plan before applying. After the health check passes, open the HTTPS address and test registration, login and live search. Password recovery requires a configured sender and outbound SMTP access.
