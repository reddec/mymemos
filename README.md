# MyMemos

MOVED TO https://reddec.dev/aleks/mymemos

> [!NOTE]
> **99% vibecoded, still works.** GPL-3.0-or-later.

An offline-first Android companion for a self-hosted [Memos](https://github.com/usememos/memos)
26.x instance. Your memos live on your phone: the server is where they are backed up and shared
with the web UI. No Google services, no analytics, no account beyond your own instance.

## What it does

- **A mirror that works on a plane.** Every memo is stored in local SQLite on the first sync.
  Search, tags, day groups and the feed all run against the device, never the network.
- **Write first, sync later.** New memos, edits, deletions, comments and pictures are queued and
  replayed when there is a network. A memo written in airplane mode looks like any other memo,
  marked with a small queued dot.
- **Share target for everything.** Share a link, a paragraph, a photo or any file from any app:
  the composer opens with the payload already in it. Long-press the launcher icon for **New memo**
  and for the four tags you write most — each opens the composer with `#tag` already in place.
- **Share out: the link or the text.** A memo's Share action offers both. *Share link* mints (or
  reuses) a Memos share token and sends `{instance}/memos/shares/{token}`, which opens without an
  account; *Share text* sends the markdown itself and works offline. A memo the server has not seen
  yet, one in a space, or an instance that refuses shares falls back to the text with a notice.
- **Checkboxes you can tap.** Task lists render as real checkboxes; tapping one rewrites the line
  and syncs, which is what the Memos web UI does too. In the composer Enter carries the marker to
  the next line, so a list stays a list — and Enter on an empty item ends it. The toolbar is a row
  of icons, each a full tap target: bold, italic, code, heading, list, task, indent and date.
  Tapping list, task or heading in an empty composer starts that block instead of doing nothing;
  the indent icon nests one level per tap and takes a level back off when held; the
  calendar asks for a day and a time and inserts them formatted by the pattern in Settings. With
  *Completed tasks at the bottom* on, checked items leave the memo body — and the feed card's
  preview — and wait under a collapsible `N completed` row.
- **Everything offline, by default.** Each sync mirrors every attachment and every comment thread
  the server has, not just the memo text — so a memo reads the same in a plane as it does on the
  sofa. Images are still never decoded while the feed scrolls: the feed uses thumbnails, the reader
  uses the mirrored original.
- **Search and tags.** Always-visible search over content and tags (every word must match), a
  **date filter** (today, 7 days, 30 days, this year, or a picked range) and every tag with its
  count and multi-select filtering, in the menu: open it with ☰ or drag the feed to the right. Tags
  inside a memo are tappable too — in the card and in the reader — so `#home` filters without
  opening anything. The menu also carries one view beside the tags: **Open tasks**, the memos that
  still have an unchecked box. In the
  composer your existing tags sit under the queued files, right above the keyboard, most recently
  used first: tap one to put
  `#tag` where the caret is, or type `#` for a new one. Memos stores tags *in* the text,
  so that is what "assigning a tag" means here too.
- **Captured, not just pasted.** The composer takes a photo or a video with the system camera, or
  records a voice memo in place — both land in the same pending-file strip as a shared file.
- **Where were you.** With *Attach my location* on (Settings, and the default) a new memo is stamped
  with the current position while you write; tap the ✕ to drop it. The map button beside the place
  opens a small OpenStreetMap picker for the rarer note about somewhere you are not standing — drag
  the map, the pin stays put. Either way the place is stored by the server like any other memo field
  and shown under the date, tappable to open whatever map app you have. It asks for the location
  permission once — precise when you allow it, approximate otherwise — and uses `LocationManager`,
  no Google location service. A fix is taken when the app opens, so the composer usually starts
  already stamped instead of filling in ten seconds later; the label is
  the coordinates themselves, because reverse geocoding without Google needs an online service that
  not every instance has. The picker is the one screen that needs the network: raster tiles, fetched
  from `tile.openstreetmap.org`, nothing cached beyond the session.
- **Every memo is a card.** Time and visibility on top, the note — rendered markdown, not a
  flattened preview: headings, emphasis, code, quotes and task checkboxes keep their shape inside
  the card — its tags, and the four things worth doing — comment, pin, share, delete — as a row you
  can see without discovering a gesture. The comment action exists only when there is a thread;
  delete keeps its real undo. A card can carry one of six colours from its ⋯ menu, which tints it
  with a soft paper tone (local only — see [Known limits](#known-limits)).
- **Delete means archive, unless you say otherwise.** By default deleting a memo archives it on the
  server (`PATCH … updateMask=state` with `ARCHIVED`), so it disappears from the app and stays
  recoverable in the Memos web UI. A setting switches the action to a permanent delete; the choice
  is captured per memo when you delete it, so changing the setting never rewrites queued deletes.
- **Comments.** Read, write and edit comment threads; a comment opens the same composer as a memo,
  files, tags and a place included — and the place is pushed with the comment like any other memo
  field. Threads are mirrored with the memos (the list
  already says which memos have one, so this costs one request per thread and nothing else), and a
  comment written offline is queued like any other memo.
- **Pinned memos, held apart.** Pinned notes get their own section instead of being mixed into the
  days, where they would put yesterday above today.
- **Tables, drawn as tables.** A GFM table renders with its header row tinted, its column alignment
  honoured (`:---`, `---:`, `:---:`) and every column sized to the text it holds; a table wider than
  the phone wraps its widest column instead of scrolling sideways, and one with many columns simply
  squeezes them. A card shows the rows one per line, which is all a clamped preview has room for.
- **Reactions.** A memo shows its emoji as chips under the text — the count, and a tap that adds or
  removes your own; the ⋯-free button beside them opens the picker, filled with the emoji set Memos
  offers by default. Cards carry the same chips read-only. A tap is queued like any other edit, so
  it works in a plane, and opening a memo re-reads its reactions: reacting does not change a memo's
  `update_time`, so the sync cursor cannot see someone else's.
- **Sync often enough.** On launch, on resume, on pull-to-refresh, right after a save, and every
  six hours in the background.

## Screenshots

Captured on an AOSP Android 16 x86_64 emulator with no Google services, against a live
Memos 26.11.0.

| Feed | Memo | Composer |
|---|---|---|
| <img src="docs/screenshots/feed.png" width="240" alt="Feed with pinned section, day groups, reaction chips and a thumbnail"> | <img src="docs/screenshots/memo.png" width="240" alt="A memo with tasks, a table, tags, reactions and a comment"> | <img src="docs/screenshots/composer.png" width="240" alt="Composer with a task list, tag chips and capture buttons"> |
| One row of chrome — menu, search, date — then cards in day groups: tasks, table rows, tags, reaction chips and a thumbnail when a memo leads with a picture, actions always visible, one button to write. | The memo itself: rendered markdown — a table with its header band — tappable tasks, tags inline, reaction chips, then the thread. | A sheet that is only the note: text, queued files, your tags, a quiet toolbar, capture and save at the bottom edge. |

| Menu | Date filter | Settings |
|---|---|---|
| <img src="docs/screenshots/panel.png" width="240" alt="Menu sliding over the feed"> | <img src="docs/screenshots/date.png" width="240" alt="Date quick search"> | <img src="docs/screenshots/settings.png" width="240" alt="Settings"> |
| The menu over the feed: sync state (tap to resync), settings, the open-tasks view, a tag search, then every tag with counts — and a selected tag turns on the filter. | Presets first, an arbitrary range behind them. | Account, sync, offline mirror, visibility, what delete means, completed tasks and the date format. |

| Filtered | Feed (dark) |
|---|---|
| <img src="docs/screenshots/filtered.png" width="240" alt="Feed filtered by tag"> | <img src="docs/screenshots/feed-dark.png" width="240" alt="Feed in dark mode"> |
| Selection is the filter; tags and dates combine as AND. | The same cards at night. |

## Use it

Requirements: Android 8.0 (API 26) or newer and a reachable Memos **26.x** instance.

```bash
./build.sh :app:assembleDebug        # debug APK (debug key, installs as-is)
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Sign in with the exact address of your instance, scheme included (`http://192.168.1.10:8081` or
`https://memos.example.com`). Nothing is guessed: a missing scheme is reported inline instead of
silently retried over the other protocol.

`./build.sh` is a convenience wrapper around a toolchain staged in `.build-env/` (useful in
sandboxes where `$HOME` is read-only). Normally just use `./gradlew` with JDK 17+ and
`ANDROID_HOME` pointing at an SDK with platform 36.

### Sign-in: one password, one token

Memos access tokens last fifteen minutes, and the refresh token only arrives as a
`Grpc-Metadata-Set-Cookie` header — no mobile HTTP client will replay that for you. So MyMemos
signs in once with your password and immediately mints **its own personal access token**
(`POST /api/users/{user}/personalAccessTokens`, never expiring). That token is what the app stores;
the password is never written anywhere. Signing out revokes the token on the server, so it does not
linger in the web UI's access-token list.

### Building a signed release APK

`app-release.apk` is **2.2 MB** (R8 + resource shrinking). Signing is opt-in: create a key once,
then release builds are signed with it; without a key the release APK is simply left unsigned.

```bash
./scripts/make-keystore.sh          # creates release.keystore + keystore.properties, prints the secrets
./build.sh :app:assembleRelease
```

`keystore.properties`, `*.keystore` and `dist/` are gitignored — the signing key never enters the
repository. Keep it: Android only replaces an installed app in place when the signature matches.

### Releasing

Pushing a tag that starts with `v` runs `.github/workflows/release.yml`, which tests, lints, builds
a signed APK and publishes a GitHub release: `mymemos-<version>.apk`, `SHA256SUMS.txt` and
`CHANGELOG.md`. Nothing else triggers the workflow — branch pushes and pull requests run no CI.
`versionName` comes from the tag, `versionCode` from the commit count, so nothing needs editing
before a release.

The changelog is the commit list between the previous tag and this one, filed by prefix —
`feat:`, `fix:`, `perf:`, `refactor:`, `docs:`, `ci:`, `build:`, `test:`, `style:`, `chore:` — and
anything else lands under *Other*. `scripts/changelog.sh v1.2.0` prints the same text locally.

If you sign with the same key as MyLinks instead of a fresh one, set the `KEY_ALIAS` secret to
`mylinks` — the workflow's fallback alias is `mymemos`, so an unset alias would fail there. One key
for both apps is convenient (one thing to back up) as long as you accept that losing it exposes
both.

## How offline and sync work

Four tables and two flags:

- `memos` mirrors the server. `name` (`memos/{uid}`) is null until a memo exists remotely; a
  client-chosen id is sent as `memoId` on create, so a retried create cannot duplicate a note (the
  replay answers `409 ALREADY_EXISTS` and the app adopts what the first attempt made).
- `attachments` holds files: pending uploads, downloaded originals and thumbnails. Only the file
  name lives in SQLite, so the cache is easy to reason about and to wipe.
- `memo_tags` is an index of the tags parsed out of the content.
- `reactions` holds one row per emoji per person — Memos keeps one reaction per person *per emoji*,
  not one per person, so a second tap on a different emoji is a second row. A row added offline has
  no server name yet and a pending flag, exactly like a memo.

A memo is one editable document, so "pending" is a **dirty flag on the row** plus a delete
tombstone — no operation queue:

1. **Push** every dirty memo, oldest edit first: upload its files (`POST /api/attachments` with
   base64 content), rewrite `local-attachment:{id}` markers into `/file/attachments/...`, then
   send the memo itself (`POST /api/memos?memoId=…` or
   `PATCH /api/memos/{uid}?updateMask=content,visibility,pinned,attachments,update_time`, plus
   `location` when the memo has one — an omitted field leaves the server's copy alone).
   Comments go to their own endpoint. A 4xx keeps the text on the device, records the server's
   reason in the memo and stops retrying until it is edited again; network errors leave the queue
   intact. Queued reactions go up after the memos they belong to (`POST
   /api/memos/{uid}/reactions`, `DELETE /api/memos/{uid}/reactions/{id}`).
2. **Pull** from a cursor: `GET /api/memos?filter=updated_ts >= timestamp("…")&orderBy=update_time
   asc&pageToken=…`. Because the order matches the filter, the cursor advances page by page. Any
   memo with queued local edits is skipped — local wins until it is pushed. The memo carries its
   reactions, so they are mirrored with it at no extra request.
3. **Sweep** once a day (and on every manual refresh): read every memo and drop the local rows the
   server no longer has. Incremental pulls cannot see deletions, which is the only reason the sweep
   exists. Comments live under their parent and the sweep never touches them. The sweep is also
   what eventually catches reactions the cursor walked past — see the note in [Known
   limits](#known-limits).
4. **Files** fill in behind the text: every attachment is copied into the cache, newest memos first,
   within a per-sync budget (200 files / 60 MB) and skipping anything above 64 MB — the next sync
   continues where this one stopped, and settings shows `N of M files`. A file the server refuses is
   marked attempted instead of being retried forever.
5. **Threads** fill in the same way: the memo list carries `COMMENT` relations, so the app knows
   which memos have comments and mirrors only those threads (newest attempts first, at most 12 per
   sync, refreshed when older than six hours).

Turning *Everything offline* off switches to the light mode: thumbnails only, and a file is kept
once you open it.

Attachments require the same Bearer token to download, so a browser cannot open them. MyMemos
fetches the file into its own cache and hands it to the system viewer through a `FileProvider` —
and for a memo that has not been pushed yet it opens the file waiting in the local queue, so a note
written offline is fully readable before it syncs.

Files are uploaded **byte for byte**, whether they were photographed, recorded or picked: the app
never re-encodes your data. It does refuse anything over 20 MB (the upload is base64 in a JSON body,
so a bigger one is not a note). If the server — or the proxy in front of it — answers `413`, the memo
stays queued with a visible `too large for the server` banner and its file stays on disk; raise the
limit and *Sync now*, which clears past refusals and retries the queue.

## Design notes

The layout measures at 108% of the system density (`MainActivity`): phone-sized type needs that, and
because everything scales together nothing drifts out of proportion. The look is warm paper, ink and
one calm accent used only for state (links, selected chips, checkboxes, the queued dot, the save
button), with cards instead of hairlines: a memo is a thing you can hold, not a line in a ledger.
Content is set in the platform sans because it is user text; the serif is reserved for display sizes
and day separators. Nothing is uppercase, nothing is monospace, and there is no motion beyond the
panel slide and the sheet.

Capture is one round button at the bottom of the feed, at thumb height, over the notes rather than
in a bar that would push them up. The feed shows a thumbnail only when a memo *starts* with an
image, and that thumbnail comes from the local cache — decoding images for every row is the fastest
way to make a scrolling notes list feel broken, so a row is otherwise text: the memo's markdown,
rendered into one clamped string and remembered by its content.

The feed spends one row on chrome — menu, search, date — and nothing else while no filter is set:
the title, the sync state and settings live in the menu, and filters appear as a strip only while
they are on. Notes get about 90% of the screen instead of 80%.

That menu opens on a horizontal drag anywhere on the feed, not just from the screen edge: under
gesture navigation the first ~24dp of the left edge belongs to the system back gesture, so an
edge-only target would be one most phones cannot hit. No card action competes for a swipe on the
same axis, so the whole surface carries the gesture, and the ☰ button is the discoverable path for
anyone who never swipes.

The composer owns its text: keystrokes stay in the sheet and reach the model only on save (or when
the sheet closes and keeps a draft). Attachment markers are never shown as text either — queued
files appear as a strip, and the markdown is appended on save.

## Constraints kept

- **No Google runtime.** No play-services, Firebase, downloadable fonts or Google-hosted runtime
  endpoint. WorkManager without play-services falls back to the platform JobScheduler. `google()`
  stays in `settings.gradle.kts` only because AndroidX is published there: a build-time fetch, not
  a runtime dependency.
- **Light.** No image loader, no DI framework, no navigation library, no JSON library, no Retrofit.
  OkHttp (the exchange) plus CommonMark (a real markdown parser is not worth hand-rolling) and the
  platform `org.json`. Release builds are R8-minified and resource-shrunk.
- **Flat.** Seven screens, one state object, plain SQLite queries; no cache layer to invalidate.

## Layout

```
app/src/main/java/net/reddec/mymemos/
  data/Api.kt         Memos 26 REST client (sign-in, token, memos, comments, attachments, shares,
                      reactions)
  data/Store.kt       all SQLite reads/writes, search, tags, reactions, dirty flags
  data/Db.kt          the tables and the schema migrations
  data/Sync.kt        push-then-pull reconciliation, file and thread mirror
  data/Markdown.kt    tags, previews, task toggling, attachment markers, editor primitives
  data/Attachments.kt file import, photo downscaling, cache directory
  data/Geo.kt         positions, map URIs, the label a place gets without geocoding
  data/Time.kt        protobuf timestamp parsing, relative dates, day headers
  data/Prefs.kt       the session and the settings
  data/Network.kt, data/Tiles.kt, data/VoiceRecorder.kt
                      connectivity, OpenStreetMap raster tiles, the microphone
  work/               WorkManager six-hourly sync
  ui/                 theme, feed, composer, memo reader, markdown renderer, reactions, menu,
                      settings, map picker, sign-in
  Shortcuts.kt        the launcher's per-tag "new memo" shortcuts
  MemosViewModel.kt, MainActivity.kt
```

## Endpoints used

| Purpose | Endpoint |
|---|---|
| Instance version | `GET /api/instance/profile` |
| Sign in | `POST /api/auth/signin` |
| Mint the app token | `POST /api/users/{user}/personalAccessTokens` |
| Revoke it | `DELETE /api/users/{user}/personalAccessTokens/{id}` |
| List (cursor + CEL filter) | `GET /api/memos?pageSize=&orderBy=update_time asc&filter=updated_ts >= timestamp(…)&pageToken=` |
| Create | `POST /api/memos?memoId=` |
| Update | `PATCH /api/memos/{uid}?updateMask=content,visibility,pinned,attachments,update_time[,location]` |
| Archive | `PATCH /api/memos/{uid}?updateMask=state` with `{"state":"ARCHIVED"}` |
| Delete | `DELETE /api/memos/{uid}` |
| Comments | `GET/POST /api/memos/{uid}/comments` |
| Share links | `GET/POST /api/memos/{uid}/shares` (a link opens as `/memos/shares/{token}`) |
| Reactions | `GET/POST /api/memos/{uid}/reactions`, `DELETE /api/memos/{uid}/reactions/{id}` |
| Upload an attachment | `POST /api/attachments` (base64 `content`) |
| Fetch one | `GET /file/{attachment}/{filename}` (± `?thumbnail=true`) |

All authenticated requests send `Authorization: Bearer <personal access token>`.

## Tests

```bash
./build.sh :app:testDebugUnitTest    # 31 hermetic tests
./scripts/e2e.sh                     # + 12 contract tests against a real Memos 26.11.0
```

The hermetic tests cover tag parsing (with the exact cases a live server reported), markdown
flattening for previews, table cells and their alignment, task toggling (including fenced code), the
open-tasks predicate, attachment markers, the composer's insert/prefix/indent primitives (tag
insertion at the caret, list continuation on Enter, prefixing an empty line, indenting twice),
reaction chips, date formatting and timestamp parsing. The card preview builds Compose text rather
than a string, so it is checked on the device rather than in a unit test.

`scripts/e2e.sh` downloads and boots Memos 26.11.0 on a scratch port, creates the bootstrap admin
and runs the contract tests: sign-in and token minting, create/edit/delete, the `updated_ts` cursor,
an offline memo keeping its own date, attachment upload and download, the comment thread, reactions,
tag agreement with the server, a share link that resolves without a session, and rejection of a bad
token. Without the script every contract test is skipped, so the normal suite never touches the
network.

## Verified on a device

Every screen is exercised on an AOSP Android 16 x86_64 emulator with no Google APIs, against a live
Memos 26.11.0: sign in, sync, the feed with its pinned section and day groups, search, tag and date
filters, the reader (tasks, tables, reactions, comments), the composer with capture and a place,
share in and out, delete with undo, and a queue that drains when the network returns. With the radio
off and the process killed, a cold start renders a memo's text, its picture and its thread from disk.

A seeded library of **1,884 memos with 98 images** measures:

- cold start **657–672 ms**;
- flinging the whole feed: **201 frames, 2 janky (1.0%)**, 90th percentile 18 ms;
- the feed query reads all 1,884 rows — content included — in **~1 ms**, and the mirrored text plus
  tags is **2.1 MB** of SQLite;
- typing drops frames at the same rate in the composer (no list involved) as in search, so the cost
  is the software GPU's text rendering, not the size of the library.

Two server behaviours shape the client:

- **A comment's create response has no `parent`** (only a `COMMENT` relation), so the app states the
  parent itself when it creates one; the listing is authoritative thereafter.
- **A memo's attachments must be listed in the request body**, not only referenced in the markdown,
  or the server never links them and the app would have nothing to cache.

## Known limits

- One server, one account per install. SSO-only instances (password sign-in disabled) are not
  supported.
- The personal access token is stored in the app's private `SharedPreferences`, not the Keystore.
- Spaces, notifications and memo relations are not implemented. Archived memos are
  absent from the mirror by design (the server lists them only on request); restore one in the web
  UI and it comes back on the next sync.
- Reactions are shown on memos, not on comments, and the picker offers the default emoji set — an
  instance that configures its own set still accepts any emoji the app sends, but the app does not
  read that setting. Reacting does not change a memo's `update_time`, so someone else's reaction
  appears when you open that memo (one request) or on the daily sweep, not on the next incremental
  sync.
- A memo's colour is local. It is stored in the app's SQLite, so it survives syncs and the daily
  sweep but not a reinstall or a second device — Memos has no colour field to carry it.
- A share link needs the network: the token is minted on the server. Offline, in a space, on a memo
  that has not synced yet, or when the instance refuses, the app offers the text instead. Links are
  never revoked or expired from the app; the web UI lists them.
- Comments are flat: this server build rejects a reply to a comment, so replies are neither shown
  nor written.
- A tapped image opens in the system gallery, so zooming, rotating and saving are the platform's
  job — the app only guarantees the file is on disk.
- The reader understands the markdown Memos writes (headings, emphasis, strikethrough, inline and
  fenced code, quotes, lists, task lists, links, images, rules, GFM tables). HTML renders as plain
  text.
- Images hosted elsewhere are not fetched — that would need a network image loader that is useless
  offline — so they appear as a link instead.
- The offline mirror skips attachments larger than 64 MB (fetched when you open them) and copies at
  most 200 files / 60 MB per sync, so a very large library takes a few syncs to become complete.
  Settings shows the progress.
- Sharing *into* the app takes text and files from any app's share sheet; a share that grants a
  MediaStore URI cannot be replayed from the emulator shell (`am` cannot delegate the read
  permission), so that entry point rests on the same importer plus a device test.
- The menu's *Open tasks* view is local. Named views saved on the server are CEL filters that only
  the server can evaluate; see [TODO.md](TODO.md).
- The feed reads every memo from SQLite on reload instead of paging. Measured on a 2000-memo
  library: see [Verified on a device](#verified-on-a-device).
- A rich editor, a home-screen widget and server-side views are listed in [TODO.md](TODO.md)
  rather than half-built.
- Search is local only, so it cannot match memos that were never mirrored (archived ones, or other
  users' private memos).
- Cleartext HTTP is allowed app-wide so LAN instances work; use https for anything exposed.
- Verified on an AOSP emulator, not on physical hardware: real-device font metrics, gesture
  navigation and OEM quirks are still unseen.

## License

GPL-3.0-or-later — see [LICENSE](LICENSE). MyMemos is an independent client: it talks to Memos'
HTTP API and contains none of Memos' code.
