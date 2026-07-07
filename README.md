# Kids Aquarium 🐠

Kids colour paper templates of sea animals, scan them with an Android app,
and watch their drawings come to life in a projected aquarium.

```
paper template ──► kid colours it ──► Android app scans it
                                          │  (markers → warp → white removal)
                                          ▼
                                   gallery (PNG + alpha)
                                          │  POST /api/animals
                                          ▼
                              MacBook server ──► projector: aquarium UI
```

## Components

| Folder | What it is |
|----------------|------------|
| `templates/` | Printable A4 colouring templates (SVG) + print page |
| `android-app/` | Android app: scan, gallery, send to aquarium (Kotlin) |
| `server/` | Node.js server: REST API + WebSocket + aquarium UI |
| `SPEC.md` | Shared contract (marker geometry, type IDs, REST API) |

## Quick start

### 1. Print templates
Open `templates/print-templates.html` in a browser and print (A4, portrait,
100% scale — **do not** "fit to page", the corner markers must keep their size).

### 2. Run the server (MacBook with projector)
```bash
cd server
npm install
npm start          # http://<your-lan-ip>:4000
```
Open the printed URL in a browser, press `F` for fullscreen on the projector.
While the aquarium is empty it shows a QR code with the server address.

### 3. Android app
Open `android-app/` in Android Studio and run on a device (camera needed).
- Connect: scan the QR code from the projector (or type the URL).
- Scan: photograph a coloured template → the app finds the corner markers,
  cuts out the drawing, removes the white paper, and saves it to the gallery.
- Send: new scans go straight to the aquarium; anything in the gallery can be
  re-sent anytime.

Phone and MacBook must be on the **same network**.

## API in 10 seconds
```
GET    /api/info            handshake
GET    /api/animals         list
POST   /api/animals         {type, name?, image(base64 png)} → 201 {id}
DELETE /api/animals         clear aquarium
DELETE /api/animals/:id     remove one
WS     /ws                  live events for the UI
```
Full details in [SPEC.md](SPEC.md).
