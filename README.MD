# Project Roxy

Gestor de importes: el cobro extra por envases retornables (refresco, cerveza, garrafones).
Cada cobro genera un comprobante con QR y código corto, y cada envase se puede devolver una sola vez.

| Módulo | Contenido |
|---|---|
| `:app` | App Android del vendedor (Jetpack Compose) |
| `:server` | API con Ktor y PostgreSQL |
| `:shared` | Modelos y validaciones que usan los dos |

## App

```sh
./gradlew :app:installDebug
```

Funciona sola, sin internet ni cuenta. La cuenta (Ajustes, Respaldo) sirve para no perder los cobros y
para usar varios teléfonos en la misma tienda; necesita el servidor. En el emulador lo encuentra solo;
con un teléfono conectado por USB:

```sh
adb reverse tcp:8080 tcp:8080
./gradlew :app:installDebug -Proxy.servidor=http://127.0.0.1:8080
```

Una versión release no ofrece la cuenta a menos que se compile con `-Proxy.servidor=https://...`.

## Servidor

Requiere JDK 17 o posterior y PostgreSQL. Las tablas se crean solas al arrancar.

```sh
sudo -u postgres createuser --pwprompt roxy
sudo -u postgres createdb --owner=roxy roxy

export DATABASE_URL=jdbc:postgresql://localhost:5432/roxy
export DATABASE_USER=roxy
export DATABASE_PASSWORD=...
./gradlew :server:run
```

Escucha en `127.0.0.1:8080`; se cambia con `HOST` y `PORT`. Desde el emulador de Android es
`http://10.0.2.2:8080`. Para publicarlo hace falta un proxy con HTTPS delante. El límite de
intentos de acceso es por IP, así que con un proxy hay que configurar además `XForwardedHeaders`.

## API

Todo es JSON, salvo las fotos. Excepto el registro y el inicio de sesión, todo lleva
`Authorization: Bearer <token>`.

| Ruta | Uso |
|---|---|
| `POST /v1/vendedores` | Registrar vendedor; responde con su sesión |
| `POST` / `DELETE /v1/sesion` | Iniciar / cerrar sesión |
| `GET /v1/cambios?desde={revision}` | Importes y comprobantes que cambiaron desde esa revisión |
| `PUT /v1/tipos-importe/{id}` | Crear o editar un importe |
| `PUT` / `GET /v1/tipos-importe/{id}/foto` | Foto (JPEG, PNG o WebP, máx. 2 MB) |
| `PUT /v1/comprobantes/{id}` | Registrar un cobro |
| `GET /v1/comprobantes/{id}` | Buscar por el id del QR |
| `GET /v1/comprobantes/codigo/{codigo}` | Buscar por código corto |
| `POST /v1/comprobantes/{id}/devolucion` | Registrar una devolución, total o parcial |

La app genera los identificadores, así que puede repetir cualquier petición sin duplicar nada.

## Tests

```sh
./gradlew test
```

Los del servidor usan un PostgreSQL temporal que se descarga solo; no hace falta Docker.
Los de la app usan ese mismo servidor y dejan capturas de cada pantalla en `app/build/capturas`.
