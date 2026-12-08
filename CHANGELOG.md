# Changelog

## 0.1.4 · Control Panel and MCP Assistant
- New **Control Panel** tile: opens QTS and goes straight into Control Panel (also after signing in). Offered under *Find apps*, next to QTS and File Station.
- **MCP Assistant** (QNAP's App Center app) is recognised. Its page is looked up on the NAS (QTS, then ports 8442/8443) and the first address that answers is used.
- Port 8442 added to *Scan for web apps*.
- QTS tiles open as the desktop site by default.

## 0.1.3 · First version
- Add QNAP NASes with a local and an optional remote address; NAS Hub picks whichever answers
- Find apps: QTS desktop, File Station, App Center apps and Container Station containers (2-step verification supported)
- Scan for web apps on the usual ports
- Apps open inside NAS Hub and stay open in the background; uploads, downloads, full-screen video, browser logins, desktop site, text size
- Tablet: side rail with the open apps, and two apps side by side
- Online dots, NAS status with CPU and memory, start/stop/restart containers
- Favourites, search, sorting, large tiles, home-screen shortcuts
- App lock, trusted self-signed certificates by fingerprint, encrypted passwords
- Save and load the setup to move it to another device
- Updates itself from GitHub Releases
