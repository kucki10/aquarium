# Kids Aquarium — Server

The aquarium server: REST API for the Android scanner app, WebSocket live
updates, and the fullscreen projector UI. API & behaviour contract:
[`../SPEC.md`](../SPEC.md) sections 3 & 4.

## Run

```bash
cd server
npm install     # first time only
npm start
```

The console prints the LAN URL, e.g.

```
   🐠  Aquarium running → http://192.168.1.23:4000
```

Open that URL in a browser on the projector machine. The Android app pairs by
scanning the QR code that the aquarium shows while it is empty (also available
at `GET /api/qr`).

Options (environment variables):

| Variable        | Default         | Purpose                          |
|-----------------|-----------------|----------------------------------|
| `PORT`          | `4000`          | HTTP/WebSocket port              |
| `AQUARIUM_NAME` | `Kids Aquarium` | Name reported by `GET /api/info` |

Animals are persisted in `server/data/` (PNGs + `animals.json`) and survive
restarts. Delete that folder to reset everything.

## Projector tips

- Press **F** (or click the ⛶ button) for fullscreen; the cursor and the
  button hide automatically after a few seconds of no mouse movement.
- Keep the Mac (and display) awake for the whole session:

  ```bash
  caffeinate -d
  ```

  Run it in a second terminal and leave it running (Ctrl-C to stop).
- The page reconnects to the server automatically every 2 s, so you can
  restart the server without touching the projector browser.
- MacBook and phones must be on the **same Wi-Fi/LAN**. If the app cannot
  connect, check the macOS firewall (System Settings → Network → Firewall)
  and allow incoming connections for `node`.

## API quick reference

- `GET  /api/info` — handshake: `{"app":"kids-aquarium","version":1,"name":"..."}`
- `GET  /api/animals` — list
- `POST /api/animals` — `{type, name?, image}` (base64/data-URL PNG, ≤ 20 MB) → `201 {id}`
- `DELETE /api/animals` — clear all → `{cleared: n}`
- `DELETE /api/animals/:id` — remove one
- `GET  /api/animals/:id/image` — the stored PNG
- `GET  /api/qr` — QR code PNG of the base URL
- `ws://host:port/ws` — broadcasts `added` / `removed` / `cleared` events
