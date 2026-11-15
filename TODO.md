# TODO

What MyMemos does not do yet, and what each item would cost. Every one of these is a decision about
what the feature should mean, not just code.

- [ ] **Template memo** — a new memo pre-filled from a memo tagged `#template`; the feed and the tag
      list then have to hide that one reserved tag.
- [ ] **Settings inside a memo** — a value format (a JSON block in the text), a merge rule for two
      devices, and a recovery path when the block no longer parses.
- [ ] **Server views** — Memos 26 stores named views as CEL filters; honouring them offline means
      interpreting CEL locally. Until then the menu carries the local *Open tasks* view only.
- [ ] **Notification inbox** — `GET /api/users/{user}/notifications`, online only: a badge, a list,
      and archiving marks one read.
- [ ] **Spaces** — API client, a local space column and filter, `SPACE` in the visibility picker, a
      space switcher, and a sweep rule that knows which space was asked for.
- [ ] **Inline tag autocomplete** — complete a tag while typing `#`; the cheap step is filtering the
      existing chips by that prefix.
- [ ] **Rich editor** — style the text as it is typed, then let the toolbar reflect the caret's line.
- [ ] **Home-screen widget** — add a memo from the launcher, with `RemoteViews` or Glance.
- [ ] **Shared colour** — a tag per memo would carry the tint to a second device; not worth the tag
      today, so the colour stays local.
- [ ] **Share-link expiry** — the app creates and reuses links; expiring and revoking them stays in
      the Memos web UI.
- [ ] **Feed paging** — a reload reads every memo from SQLite; it stays cheap at a few thousand rows
      (see [README](README.md#verified-on-a-device)).
