# Infernum Playtime

[![License](https://img.shields.io/github/license/Infernum-Studio/Infernum-Playtime?style=for-the-badge&logo=opensourceinitiative&logoColor=white)](LICENSE)
[![Build](https://img.shields.io/github/actions/workflow/status/Infernum-Studio/Infernum-Playtime/ci.yml?branch=main&style=for-the-badge&logo=github)](https://github.com/Infernum-Studio/Infernum-Playtime/actions/workflows/ci.yml)

Mod que cuenta el tiempo que pasa cada jugador en el servidor.
Usado en los eventos de Infernum Studio. Nuestro [launcher](https://github.com/Infernum-Studio/Infernum-Launcher) muestra el tiempo jugado y en Discord sale si estás en el menú o en el servidor.

Puedes adaptar este mod para que funcione con tu propio sistema.

## Instalación

Pon el mismo jar en `mods/` del servidor y del cliente. Es opcional en el cliente, ya que el cliente solo le indica a nuestro launcher si está en el servidor o en el menú de Minecraft. Si no está en el servidor, no contará el tiempo jugado de cada jugador.

Enciende el servidor y pon tus datos en `config/infernum-playtime.toml`:

```toml
apiUrl = "https://api.example.com"
apiKey = "..."
eventId = "mi_evento"
```

- `apiUrl` es solo el dominio, con https.
- `apiKey` es la clave secreta. No la compartas en ningún sitio.
- `eventId` solo se permites **minúsculas**, **números** y **_**.

Si dejas vacíos `apiUrl` o `apiKey`, el tiempo se cuenta pero no se envía a ningún lado.

El mod esta pensado para que cada evento se juegue en un mundo diferente, ya que los datos estan guardados en la carpeta del mundo.

## Qué se guarda

El servidor guarda los segundos de cada jugador por día, en UTC, en `infernum_playtime.json`, dentro de la carpeta del mundo.

A la API le llega un UUID diferente del de Minecraft de cada jugador, por lo que los datos estan anonimizados.

El cliente escribe todos los datos en `infernum/status.json`, en la carpeta de Infernum Launcher para que el launcher lo lea.

## API

El servidor envía los datos al encenderse, cada 30 minutos y al apagarse, a `POST /v1/stats/server-playtime` con el header `Authorization: Bearer <apiKey>`:

```json
{
  "eventId": "mi_evento",
  "entries": [
    { "playerId": "63c61ae1-898b-4fed-af9e-058ac2b1c13e", "date": "2026-12-25", "seconds": 3540 }
  ]
}
```

`seconds` es el total de segundos de este día, no lo que se ha jugado desde el último envio de datos. Máximo 500 entradas por petición.

La API tiene que responder 200 con el último día que acepta (por ejemplo
`{ "latestDate": "2026-12-26" }`). Con una respuesta diferente, el mod lo vuelve a intentar la siguiente vez que lo envie.
