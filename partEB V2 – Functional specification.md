# partEB V2 – Functional specification

Nov 30, 2026 · @Fabien

## Scope

partEB V2 is a full rewrite of the banda sheet-music app; this spec fixes what it does before any technology choice.

- Target: one banda (Fabien's), tablets on a rehearsal LAN, offline-first.
- Several bandas with their own libraries: ideal case, not required. The design should not block it.
- Android required. iOS nice to have, only if it costs nothing (no paid Apple developer account). This constraint matters for the technology choice: native iOS apps need the paid account for anything beyond 7-day sideloading, so free iOS support likely means a web app (PWA) or similar.
- Sources compared: Fabien's new spec (Nov 2026), the V1 MVP spec in dbMakerEB, and the current app (v0.2.2).

## Library model

A part is identified by song, instrument, voice and version; carnets and set lists are two separate ways to group songs.

| Concept | Rule |
| --- | --- |
| Song | Title, carnet and number, and an "in carnets" flag (required or not). A song dropped from the official carnets keeps its carnet and number for good (never reassigned) and stays in the catalogue: it is no longer synced by default, but can still be downloaded on request and used in set lists. |
| Carnet | Official collection. A song is in **at most one** carnet. Unit of synchronisation. |
| Set list | Ordered list of songs. A song can be in **many** set lists. Replaces V1 "custom books". |
| Instrument | e.g. Trompette Sib, Trombone, Caisse claire |
| Voice | Ordered per instrument: 1st, 2nd, 3rd… Optional (some instruments have one part only). |
| Version | Black & white (default) or colour. Kept as an open list so other versions can be added later. |
| Part | One PDF for one song × instrument × voice × version. |

Set lists are created locally on each tablet. A chef can optionally send a set list to every tablet in the LAN group, where it is saved as a local copy. Set lists can also be published with the library (made in the authoring tool): every device gets them with the update, read-only, and can copy one to make an editable local set list.

## Preferences and part selection

When a song opens, the app picks the part itself unless the choice is genuinely ambiguous, in which case it asks.

General preferences: display name, instrument, voice (optional, may be "ask me each time"), version (B&W default, or colour).

Resolution order when opening a song:

1. The part last played for this song on this tablet, if still present and for the preferred instrument: the instrument setting comes first, the memory keeps the voice chosen within it. If the song has no part for the preferred instrument, the part chosen last time is reused instead of asking again.
2. Preferred instrument + preferred voice, if a voice preference is set.
3. No voice preference, or preferred voice missing for this song: 1st voice, then 2nd, and so on. The app encourages choosing the 1st voice (each song needs at least one player on it) but never enforces it: it simply makes the user aware that other voices exist, with no network check of who plays what.
4. No part at all for this instrument: ask the user which part to open.
5. Version: preferred version; colour falls back to B&W when colour is missing.

In every case the viewer shows the names of the other parts of the song (other voices, other instruments) so the user can switch in one tap.

## Synchronisation and updates

The tablet always knows the whole catalogue but only downloads the PDFs the user chose; everything else is listed greyed out.

- The catalogue (all songs, carnets, parts metadata) is always synced in full. It is small.
- Sync choices: carnets to sync, version (B&W or colour), my instrument only or all instruments.
- Default choices: carnets already synced + general preferences, counting only songs marked "in carnets".
- Parts not downloaded appear **greyed out** in lists and in the part picker. They are downloaded only on explicit user request (one part, a song, a carnet).
- Colour missing for a part: the B&W PDF is used.
- Sources: the Internet server is the main way to update; a ZIP file import stays available as a fallback (works offline); LAN relay: one device (a tablet or the chef's phone) downloads the update once and serves it to the others over a simple local HTTP server, so 20 tablets never each download the same files over a slow Internet connection.
- When a part's PDF changes in an update, its per-song memory (rotation, zoom, chosen part) is reset. Annotations are handled separately (see Annotations).
- Each library carries a version number and a last-update date, shown in the app.

## Score viewer

The viewer shows one part full screen and remembers, per song, which part was played and how it was rotated.

- Rotation (required) and pinch zoom (zoom memory: nice to have).
- Switch part from the viewer: other voices of the same instrument, other instruments (greyed out if not downloaded).
- Per song, stored locally: part played, rotation, zoom level. One action resets them for that song.
- Kept from V1 unless dropped: page turn by tapping the left or right side, page-turn pedal (keyboard key), high-contrast mode.

Add a local voice (replaces the V1 override): the user imports their own PDF as an extra part of a song, for an instrument and a voice name they choose (for example "2nd, my arrangement"). It appears in the part list marked as local, next to the official parts, and never replaces them. Local parts stay on the tablet, are kept across library updates, and can be removed at any time.

## Network sessions

All tablets on the LAN automatically form one single group, with no server and no user action; any user can become chef after an "are you sure?" prompt, and several chefs may coexist.

- One group per LAN, always. Tablets join it automatically when the app starts: no create, join, leave, name or password.
- Become chef: confirmation dialog only, no password.
- A chef sends the current song to every connected tablet, which switches to it. Users can then browse elsewhere and get a "Return to session song" action.
- User list: display name, instrument, role, current song or sync status, connection status (connected, reconnecting, away). Chefs are listed first.
- The session survives without any chef, and after sleep, roaming or a router restart, without users rejoining by hand.
- Energy: no device kept awake all day; slow or no heartbeat in the background; catch up on state when the app returns to the foreground.

Energy in the foreground matters as much as in the background: V1 drains the battery too fast while the app is open. Likely V1 causes, to avoid in V2:

- LAN discovery (multicast DNS-SD) left running the whole time the app is open. V2: discover only at startup, on Wi-Fi change and when the group looks lost.
- A direct TCP link and a 15 s heartbeat to every other tablet (traffic grows with the square of the number of tablets). V2: few connections, slow heartbeat, messages only when something changes.
- A UI refresh every 5 s to update "last seen" times. V2: redraw only on real changes.
- PDF pages re-rendered more than needed. V2: render each page once at screen resolution and cache it.
- Screen kept fully on in the viewer. Needed while playing, but offer a dimmed mode and let the screen sleep outside the viewer.

Target: a full rehearsal day (for example 9:00 to 18:00) on one charge of a typical tablet, with the app used on and off and idle in between, and no manual rejoin after breaks.

Kept from V1: the list of songs already played, shown in the song lists, with a reset. Dropped: page-by-page sync from the chef.

## Library database

The library is a readable text manifest plus PDFs, published by the server and also packable as one ZIP file for offline sharing.

- Manifest in a readable text format (JSON today), with a format version, a library version and a last-update date.
- PDFs referenced by path and checksum, so a tablet can tell which files changed.
- A partial ZIP (some instruments or carnets only) is valid; missing PDFs become greyed-out parts.
- Updates should be simple: a new ZIP replaces the catalogue and only changed PDFs are copied.
- Authoring moves to a web tool on Fabien's server, replacing the desktop dbMaker (see Authoring web tool).

"View the different parts" means the authoring tool previews each PDF while it is being classified (see Authoring web tool). The tablet does not need to show a change list before applying an update.

## Authoring web tool

The desktop dbMaker is rewritten as a static browser app that works on one plain library folder, wherever that folder lives.

| Where | Priority | How the tool reaches the library folder |
| --- | --- | --- |
| Laptop, local folder | Required | Browser folder access (Chrome or Edge), or any small local server. No Apache needed. |
| Online Apache server | Required | A tiny PHP storage script (list, read, write files) next to the static pages. |
| Other hosting (Firebase, GitHub Pages…) with files on Google Drive | Optional, not a priority | Same static pages; a Google Drive connector added later. |

Design rule that makes all three possible: the tool is static HTML and JavaScript, and everything about storage goes through one small "storage" layer with one implementation per place. The PHP script is the only server code, and it is optional.

- On Apache: static files plus the optional PHP storage script under mod\_php. No daemon, no database server, no reverse proxy. Install = copy a folder.
- The library folder holds the PDFs and the manifest JSON, which is the only database (songs, carnets, instruments, voices, versions, which PDF is which part). No SQLite: a binary database file breaks easily under Nextcloud or Google Drive sync, a text file does not.
- The folder is synced by whatever client the user already has: Nextcloud on the server and the laptop, or Google Drive for Desktop. The tool only sees a local folder, so it needs no Nextcloud or Google API. New PDFs are found by automatic discovery (next point).
- Automatic discovery, on request (a "Scan" button, never in the background): the tool walks the library folder and lists PDFs the manifest does not know, plus known PDFs that changed or disappeared. New PDFs are grouped into proposed songs, with guesses as in V1 dbMaker: song title from the folder name, carnet from the parent folder, instrument, voice and version from the file name. Proposals are kept apart from the library, in a separate "to review" list stored in its own file, and enter the manifest only when the user reviews, edits and accepts them. When a known PDF has disappeared, the scan tries to match it to a new file (same checksum first, then a similar name or folder, which covers moves and renames) and proposes the match for review instead of a delete plus a new part.
- In the browser: add and edit songs and carnets, classify PDFs by instrument, voice and version with a PDF preview, see missing parts per song.
- Output: `manifest.json` and ZIP files, full or filtered by carnet, instrument or version.
- The same server can publish the manifest and PDFs over HTTPS, read-only, which becomes the tablets' Internet sync source.
- Access control on a public server, HTTPS only: (1) editing (the tool's pages and the PHP storage script) requires an editor login, Apache Basic auth to start; the script itself also refuses any path outside the library folder. (2) The published library is read-only, protected by a separate band-wide read password or token entered once in each tablet, so the scores are not public. (3) Local laptop use needs no login.
- Ruled out: Python or Node backends (need a long-running process and proxy setup). SQLite, for the sync reason above.

Running locally: open the tool and pick the local library folder (browser folder access), or serve it with `php -S localhost:8000` in the tool's folder, pointed at a local copy of the library folder (a partial Nextcloud sync is fine; missing PDFs show as missing). Edits go back through the sync client, so working on the server or on the laptop is the same thing. Rule to keep it simple: edit in one place at a time, since two simultaneous edits of the manifest give a sync conflict file.

On the server, the folder is Fabien's Nextcloud folder on disk; after the tool writes files there, Nextcloud must rescan it (`occ files:scan`, which can run from a cron job) so they show up in Nextcloud.

## Annotations (optional)

Users can draw or write on a part; annotations are a local layer on top of the PDF and never modify it.

- Stored per part and per PDF version (keyed by the PDF checksum).
- When an update changes an annotated PDF, the old PDF and its annotations are kept as a read-only copy. The user can open "older version" from the viewer to switch to it: the viewer shows either the current part or the older one, never both, and the older one is clearly labelled as such.
- Decided: annotations are private to the tablet. They are not shareable with other players and never broadcast by the chef.

## Open questions

All open questions are settled. The table records what happens to each V1 feature in V2; check the proposals you have not confirmed yet.

| V1 feature (exists today) | Proposal |
| --- | --- |
| Replace a part with your own PDF, view original, revert | Becomes "add a local voice" |
| Browse by carnet, alphabetical, search | Keep |
| Custom books with reordering | Becomes set lists |
| "Return to session song" | Keep (in Network sessions) |
| Songs already played in a session | Keep |
| Ask other tablets for a missing PDF | Replaced by the LAN HTTP relay |
| Tap left or right side to turn pages, pedal key | Keep |
| High-contrast mode | Keep |
| Session name, rename, end session | Drop: one automatic group per LAN |
| Page-by-page sync from the chef (V1 spec, never built) | Dropped |
| "Report an issue" with a song or part | Keep |
