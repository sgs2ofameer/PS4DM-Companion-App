<p align="center"><img src="docs/icon.png" width="128" alt="PS4DM Companion"></p>

<p align="center">
  <a href="README.md"><img alt="English" src="https://img.shields.io/badge/English-1f6feb?style=for-the-badge"></a>
  <a href="README.ar.md"><img alt="العربية" src="https://img.shields.io/badge/%D8%A7%D9%84%D8%B9%D8%B1%D8%A8%D9%8A%D8%A9-6e7681?style=for-the-badge"></a>
  <a href="README.pt-BR.md"><img alt="Português (Brasil)" src="https://img.shields.io/badge/Portugu%C3%AAs%20(Brasil)-6e7681?style=for-the-badge"></a>
</p>

<h1 align="center">PS4DM Companion</h1>

<p align="center">An Android app that captures direct download links from file-hosting sites and sends them to <a href="https://github.com/kelvinries/PS4-Download-Manager">PS4 Download Manager</a>, so the console downloads the file itself.</p>

<p align="center"><a href="https://github.com/sgs2ofameer/PS4DM-Companion-App/releases/latest"><b>⬇ Download the latest APK</b></a></p>

<table align="center">
  <tr>
    <td align="center"><img src="docs/screenshots/en-home.png" width="240" alt="Home"><br><sub>Home</sub></td>
    <td align="center"><img src="docs/screenshots/en-options.png" width="240" alt="Download options"><br><sub>Download options</sub></td>
    <td align="center"><img src="docs/screenshots/en-downloads.png" width="240" alt="PS4 downloads"><br><sub>PS4 downloads</sub></td>
  </tr>
</table>

## Requirements

- A phone with **Android 7.0** or later.
- A PS4 running **[PS4 Download Manager (PS4DM)](https://github.com/kelvinries/PS4-Download-Manager)**. See its page for what the console needs.
- The phone and the PS4 on the **same home network**.

## Install

1. Download the APK from **[Releases](https://github.com/sgs2ofameer/PS4DM-Companion-App/releases/latest)**.
2. Open it, and allow your browser or file manager to install apps if Android asks.

## Link your PS4

1. Open **PS4DM** on the console. The TV shows an address (port 8130) and a 4-digit code.
2. Open the app. The **PS4 connection** window appears on every start until linking is complete.
3. Tap **Find my PS4**, or type the address yourself.
4. Type the TV code, tap **Test connection**, then **Save**.

You can change these later in **Settings → PS4 connection**.

## Capture and send a link

1. Open the file page on any file-hosting site inside the app.
2. Complete the site's steps and tap its download button.
3. The direct link is captured. Open **Links** and tap **Send to PS4**.

You can also share a link or a text file from another app to PS4DM Companion.

### Download options

Before sending, you can choose:

- The folder on the PS4 (browse the drives or create a new folder).
- The number of connections and a speed limit for all downloads.
- **TorBox**, with your own API key, including switching to it when a link fails.
- Extract and install when done, the archive password, and deleting the archive.
- A SHA-256 check.

Turn on **Remember these choices** to send the next links right away, or **Send captured links to PS4 automatically** in Settings.

## Follow your downloads

Open **⋮ → PS4 downloads**, or the download icon in the Links list:

- Progress, size, speed and time left.
- Pause, resume, retry, and removing finished downloads.
- Cancelling asks first, because it **deletes the downloaded part** from the PS4.

The **PS4** button in the top bar opens PS4DM's own page.

## Alerts and error messages

After you send a link, the app keeps following the console, also in the background:

- A window (app on screen) or a notification (app in the background) when a download, TorBox, extraction or installation fails, when an archive needs its password, or when TorBox waits for you to choose files.
- PS4DM's messages in your language, and the reason for common TorBox refusals.
- Fixes where they apply: **Retry**, **Change folder**, or **Enter password**.
- While following, a quiet notification stays up, with a **Stop following** button. It goes away a minute after the console has nothing left to do.

Allow notifications when Android asks. The downloads screen shows where files are being saved; tap that line to change it.

## The built-in browser

- Tabs, incognito tabs, desktop site, pull down to reload.
- Favorites: tap the star to add a site. Press and hold to edit or drag to reorder.
- Ad and pop-up blocker with updatable filter lists and your own rules.
- Saved passwords, encrypted on the phone.
- Links history, with search and export.
- Back up and restore your data to a file.
- Light and dark themes. English, Arabic and Brazilian Portuguese, following the phone's language.

## Updates

The app checks this page for new versions. Tap **Update**, then confirm the installation. You can also check from **Settings → Version**.

## Troubleshooting

| Problem | What to do |
|---|---|
| The PS4 is not found | Keep PS4DM open on the console and check both devices are on the same Wi-Fi. Guest networks often block this. Type the address by hand. |
| Wrong or missing code | Type the 4 digits now shown on the TV. PS4DM makes a new code after several wrong tries. |
| A download failed | The link may have expired. Open the file page again and send the new link. |
| No alerts while the app is in the background | Allow the app's notifications. Some phones (Xiaomi, POCO and others) stop background apps: set the app's battery setting to **No restrictions**. |

## Privacy

No accounts, no ads, no analytics. Your data stays on the phone. The app connects to the sites you open, your PS4, the filter-list sites and GitHub (for updates).

## Developer

[@sgs2ofameer on X](https://x.com/sgs2ofameer)

## License

Proprietary software. © 2026 @sgs2ofameer. All rights reserved. Personal use is allowed; copying, modifying or redistributing without permission is not.

This project is independent. It is not affiliated with Sony Interactive Entertainment or with the PS4DM developer. Download only files you have the right to download.
