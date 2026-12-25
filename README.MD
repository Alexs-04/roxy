# Project Roxy

Manager for *importes*: the deposit charged on returnable containers (soda, beer, water jugs).
Every charge creates a receipt with a QR and a short code, and each container can only be refunded once.

Code and documentation are written in English; only text shown to users is in Spanish.

| Module | Contents |
|---|---|
| `:app` | Seller's Android app (Jetpack Compose) |
| `:server` | API built with Ktor and PostgreSQL |
| `:shared` | Models and validation used by both |

## App

```sh
./gradlew :app:installDebug
```

It works on its own, with no connection or account. An account (Ajustes, Respaldo) protects the receipts
and allows several phones in the same store; it needs the server. The emulator finds it automatically;
with a phone connected over USB:

```sh
adb reverse tcp:8080 tcp:8080
./gradlew :app:installDebug -Proxy.serverUrl=http://127.0.0.1:8080
```

Release builds do not offer accounts unless built with `-Proxy.serverUrl=https://...`.

## Server

Requires JDK 17 or later and PostgreSQL. Tables are created on startup.

```sh
sudo -u postgres createuser --pwprompt roxy
sudo -u postgres createdb --owner=roxy roxy

export DATABASE_URL=jdbc:postgresql://localhost:5432/roxy
export DATABASE_USER=roxy
export DATABASE_PASSWORD=...
./gradlew :server:run
```

It listens on `127.0.0.1:8080`; change it with `HOST` and `PORT`. From the Android emulator it is
`http://10.0.2.2:8080`. Publishing it requires an HTTPS proxy in front. Sign-in attempts are limited by
IP, so behind a proxy `XForwardedHeaders` must be configured too.

## API

Everything is JSON except photos. All routes require `Authorization: Bearer <token>`, except signing up
and signing in.

| Route | Purpose |
|---|---|
| `POST /v1/sellers` | Register a seller; returns their session |
| `POST` / `DELETE /v1/session` | Sign in / sign out |
| `GET /v1/changes?since={revision}` | Deposit types and receipts changed since that revision |
| `PUT /v1/deposit-types/{id}` | Create or edit a deposit type |
| `PUT` / `GET /v1/deposit-types/{id}/photo` | Photo (JPEG, PNG or WebP, 2 MB max) |
| `PUT /v1/receipts/{id}` | Record a charge |
| `GET /v1/receipts/{id}` | Look up by the id in the QR |
| `GET /v1/receipts/code/{code}` | Look up by short code |
| `POST /v1/receipts/{id}/refunds` | Record a full or partial refund |

The app generates the ids, so any request can be repeated without duplicating data. Error messages are in
Spanish because the app shows them to the user.

## Tests

```sh
./gradlew test
```

Server tests use a temporary PostgreSQL that is downloaded automatically; Docker is not needed.
App tests use that same server and leave screenshots of every screen in `app/build/screenshots`.
