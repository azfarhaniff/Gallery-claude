# Gallery

Offline, folder-first Android gallery. Kotlin, Compose, Room, MediaStore. Android 10+.

## Build the APK
1. Create a **private** GitHub repository and upload the *contents* of this folder to its root.
2. Check `.github/workflows/build.yml` is there. It is a hidden folder and uploads often skip it.
   If missing: Add file > Create new file, type that path as the name, paste the contents.
3. Actions tab > "Build APK" run > Artifacts > `gallery-apk`. Unzip and install.

`app/personal.keystore` is intentionally not checked in. If you keep a personal key there
locally, debug and release builds use it; otherwise, builds use the local debug key. Neither key
is for a store release. Also download the `room-schema` artifact and commit it as `app/schemas/`
before ever changing the database, so a migration can be written.

## Verification so far
- 12 JVM tests (sync engine, queue, sorting, file names) pass.
- The Android code (UI, viewer, file operations) has **not been compiled or run**.
- Test file operations on copies first.

## Features
- Folder grid/list, search, sort, filter, columns, favorites, excluded and hidden folders.
- Viewer: swipe, zoom, rotate, video playback, bottom actions, gestures.
- Delete, rename, copy, move, create folder, rename folder, share, edit, set as, properties, recycle bin.
- Settings, export/import of favorites and settings.

## Permissions
Browsing needs only photo/video access. File changes, hidden items and the recycle bin ask for
**All files access** (the plan advised against it for browsing; browsing still does not use it).
Google Play restricts this permission, so revisit it before any store release.

## Behaviour to know
- A new empty folder is not shown on the main screen. It is offered as a Copy/Move destination.
- Hidden files cannot go to the recycle bin and are deleted permanently.
- Android empties the recycle bin itself after about 30 days.
- Rotate in the viewer changes the view only, not the file.

## Not included
App password, language, custom colors, file loading priority, included folders,
separate video screen, two-double-tap 1:1 zoom, instrumented tests, performance numbers.

## Decisions
- minSdk 29. Android 11+ syncs changes by generation and compares IDs to find deletions.
- Reduced permission hides items in the index, never deletes them.
- Versions are a known compatible set, not the newest.

## Device checklist (record results)
- [ ] Fresh install with existing media
- [ ] Relaunch: folders appear at once
- [ ] New folder with an image appears; added image updates count and cover
- [ ] Move and delete in another app: both folders update
- [ ] Reduce access to selected photos, then restore
- [ ] Reboot and reopen; add media while open
- [ ] Thousands of items: scrolling and memory
- [ ] Copy, move, rename, delete a test photo; delete a whole test folder
- [ ] Recycle bin: delete, restore, empty
- [ ] Video playback, zoom, rotate, favorites, export/import

Sync duration: `adb logcat -s GallerySync`. Cold start: `adb shell am start -W com.azfar.gallery/.MainActivity`.

| Measure | Result |
|---|---|
| Cold start | |
| First index | |
| New photo to folder update | |
