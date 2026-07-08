# Kids Aquarium — Shared Technical Spec

This file is the **single source of truth** for everything that must match between
the paper templates, the Android scanner app, and the aquarium server.
Do not change values here without updating all three components.

## 1. Paper template geometry (A4 portrait, all values in mm)

- Page: 210 x 297 mm, white background.
- SVG viewBox: `0 0 210 297` (1 SVG unit = 1 mm).

### Corner markers (for detection + perspective correction)
Four **solid black squares, 12 x 12 mm**, one per corner:

| Marker | top-left corner (x, y) | center (x, y) |
|--------------|-----------------------|---------------|
| Top-left | (10, 10) | (16, 16) |
| Top-right | (188, 10) | (194, 16) |
| Bottom-left | (10, 275) | (16, 281) |
| Bottom-right | (188, 275) | (194, 281) |

### Crop rectangle
After detecting the four markers, the app warps the photo so the **marker
centers** map to the corners of the crop rectangle:

- Crop rect (mm): x from 16 to 194, y from 16 to 281 → **178 x 265 mm**.
- Recommended warp target resolution: **6 px/mm → 1068 x 1590 px**.

### Border erase band
After warping, the app **erases (makes transparent) a 12 mm band** inside all
four edges of the crop rect. This removes the markers' inner halves, the title
text, and the type-ID squares. The safe drawing area is therefore
x 28–182, y 28–269 (mm, page coordinates) — **all animal artwork stays inside
this area**; all text/IDs stay inside the erase bands.

### Animal type ID squares (bottom band)
Five 6 x 6 mm slots on the bottom band, centers at y = 281,
center x = 81, 93, 105, 117, 129 (i.e. top-left x = 78, 90, 102, 114, 126, y = 278).

- Slot 0 (x=78): **always solid black** (reference).
- Slots 1–4: exactly **one** is solid black (one-hot animal type):

| Filled slot | Animal type id |
|-------------|----------------|
| 1 (x=90) | `fish` |
| 2 (x=102) | `dolphin` |
| 3 (x=114) | `starfish` |
| 4 (x=126) | `octopus` |

Detection of the type ID is best-effort; the app must always let the user
confirm/override the type before saving.

### Artwork style rules
- Outlines: black, ~2.2 mm stroke, closed regions filled white (colorable).
- Interior detail lines: black, ~1.4–1.8 mm.
- No grays/light colors in the drawing area (they'd survive or confuse the
  white-removal filter).

## 2. Scan processing pipeline (Android app)

1. Photo of the template (camera or gallery import).
2. Detect the 4 corner markers (dark square blobs, one per image quadrant on a
   downscaled, adaptively-thresholded image).
3. Perspective-warp marker centers → 1068 x 1590 px crop rect (6 px/mm).
4. Erase 12 mm (72 px) border band → transparent.
5. **White removal** (colour-cast tolerant — the camera's auto white balance
   can turn the paper blue on warm backgrounds):
   a. Estimate the paper colour per horizontal band (median R,G,B of the
      border-adjacent ring) and white-balance each row against the interpolated
      band colour, so a vertically varying cast is neutralised.
   b. Refine: re-balance against the median of all bright low-saturation
      (near-paper) pixels across the sheet — corrects interior tint the border
      ring can't see (vignetting). Skipped when near-paper pixels cover < ~15%.
   c. Make a pixel transparent when it is "paper-like" on the balanced image:
      high luminance relative to the white point (feathered ~0.60–0.78 of the
      white point) AND low saturation (feathered ~0.15–0.26). Ink (dark) and
      coloured pixels stay opaque.
6. Optional cleanup: drop tiny orphan specks (connected components < ~40 px).
7. Auto-crop the result to the bounding box of opaque pixels + 8 px padding.
8. Save as PNG with alpha into the gallery; attempt type-ID detection and
   preselect it in the confirm screen.

## 3. REST API (server, default port 4000)

Base URL: `http://<macbook-lan-ip>:4000`

### `GET /api/info`
→ `200 {"app":"kids-aquarium","version":1,"name":"<server name>"}`
Used by the app as a health/handshake check.

### `GET /api/animals`
→ `200 {"animals":[{"id":"...","type":"fish","name":"...","createdAt":"ISO"}]}`

### `POST /api/animals`
Body (JSON):
```json
{
  "type": "fish | dolphin | starfish | octopus",
  "name": "optional display name",
  "image": "<base64 PNG with alpha, raw or data URL>"
}
```
→ `201 {"id":"<uuid>"}` — the animal appears in the aquarium immediately.
Errors: `400` invalid body/type/image (`{"error":"..."}`); max body size 20 MB.

### `DELETE /api/animals`
Clears the whole aquarium. → `200 {"cleared":<count>}`

### `DELETE /api/animals/:id`
Removes one animal. → `200 {}` or `404`.

### `GET /api/animals/:id/image`
→ the stored PNG (`image/png`). Used by the aquarium UI.

### WebSocket `ws://<host>:4000/ws`
Server broadcasts JSON events to the aquarium UI (and any listener):
- `{"event":"added","animal":{...}}`
- `{"event":"removed","id":"..."}`
- `{"event":"cleared"}`

### QR pairing
When the aquarium contains no animals, the UI shows a QR code encoding the
plain base URL, e.g. `http://192.168.1.23:4000`. The app scans it, stores the
URL, and verifies it via `GET /api/info`.

## 4. Animal types & behaviour in the aquarium UI

| type | movement |
|------------|----------|
| `fish` | horizontal swimming, sine bobbing, flips sprite with direction |
| `dolphin` | faster, wide arcs across upper half, occasional surface dive |
| `starfish` | drifts/crawls slowly near the sandy bottom, slow rotation |
| `octopus` | hovers in lower third, slow vertical wobble, occasional dart |

New animals enter with a bubble-burst + scale-in animation so kids can spot
their drawing appearing.
