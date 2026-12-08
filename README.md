# NAS Hub

An Android app for phone and tablet that opens the apps on your QNAP NAS and lets you use them inside the app:
QTS, Control Panel, File Station, App Center apps (including MCP Assistant), and everything running in Container Station (Jellyfin, Sonarr, Radarr,
SABnzbd, Bazarr, Seerr, your own web apps…).

## What it does

- **Finds your apps.** Add the NAS once (address, QTS port, user, password), tap *Find apps*. NAS Hub signs in
  to QTS and reads the App Center and Container Station, works out the port of each container, and lets you
  pick which ones become tiles. 2-step verification is supported (asked once; NAS Hub then stays signed in).
  *Scan for web apps* finds web pages on the usual ports without signing in.
- **Opens them inside the app.** Each app runs in its own page that stays alive in the background, so you can
  switch between Sonarr and SABnzbd without anything reloading. Uploads, downloads (to Downloads/NAS Hub),
  full-screen video, browser-style logins and *Desktop site* all work.
- **Tablet: two apps side by side.** Open an app beside the current one from the split button or a tile's
  long-press menu. The open apps sit in the side rail.
- **Home and away.** Give the NAS a remote address too (ZeroTier, VPN or DDNS). NAS Hub uses the local address
  when it answers and switches to the remote one automatically. Open pages move along.
- **Status at a glance.** Green/red dots on the tiles, local/remote/offline per NAS, CPU and memory use.
- **Container controls.** Long-press a container tile to start, stop or restart it (administrator account).
- **Home-screen shortcuts** for single apps; the four most used appear when you long-press the NAS Hub icon.
- **Favourites, search, sorting, large tiles, light/dark theme.**
- **App lock** with fingerprint, face or screen lock.
- **Self-signed certificates:** NAS Hub shows the certificate's fingerprint and asks once; it then trusts that
  exact certificate for that address and asks again if it ever changes.
- **Save / load setup** to move the NAS list and tiles to another phone or tablet (passwords not included).
- Passwords are encrypted with a key in the Android Keystore. NAS Hub only talks to your NAS and, for updates,
  to GitHub.

## Build and install

Every push to `main` is built by GitHub Actions and published as `NasHub.apk` on the **Releases** page,
signed with the `SIGNING_KEYSTORE` secret (the same key as Calm Launcher and Calm Live). Without that
secret the build is only checked, not published.

First install: open the latest release on the phone or tablet and install `NasHub.apk`
(Android asks you to allow installs from the browser once). Or from a computer:

```
adb install -r NasHub.apk
```

After that, *Settings → Updates* installs new versions from GitHub Releases.

## Notes

- The QTS port is the one in *Control Panel → General Settings* (8080 by default).
- Containers that publish a port on the NAS follow the NAS between its local and remote address.
  Containers with their own network address get a fixed address.
- Finding containers and controlling them needs an administrator account (a Container Station rule).
