# Tablet Remote – phone remote for tablet volume + Spotify (offline)

One app, two modes:

* **Host mode (tablet)** – foreground service that advertises over Google Nearby Connections, sets the tablet's
  `STREAM_MUSIC` volume, and drives the local Spotify app through the **Spotify App Remote SDK**.
* **Client mode (phone)** – discovers the tablet automatically (Bluetooth/BLE + Wi-Fi Direct, no router or internet),
  shows track/artist, play/pause/skip/seek, a synced volume slider, and a locally stored playlist picker.

Kotlin, Jetpack Compose, minSdk 26, compile/target SDK 35.

---

## 1. Add the Spotify App Remote SDK (required before it compiles)

The App Remote SDK is **not on Maven**. Download it and drop the `.aar` into `app/libs/`:

1. Open <https://github.com/spotify/android-sdk/releases> and download the latest release
   (for example `spotify-app-remote-release-0.8.0.aar`).
2. Copy the file to:

   ```
   TabletRemote/app/libs/spotify-app-remote-release-0.8.0.aar
   ```

`app/build.gradle.kts` picks up every `*.aar`/`*.jar` in that folder automatically; Gson (a dependency the SDK needs)
is already declared in `libs.versions.toml`.

## 2. Register the app in the Spotify Developer Dashboard

1. Go to <https://developer.spotify.com/dashboard> → **Create app**.
2. Enable the **Android** API/SDK option, and set the **Redirect URI** to:
   `tabletremote://spotify-callback` (must match `SPOTIFY_REDIRECT_URI` in `gradle.properties`).
3. In the app's **Settings → Android packages**, add:
   * Package name: `com.example.tabletremote` (change it if you rename `applicationId`)
   * **SHA-1 fingerprint** of the key that signs your build (below).
4. Copy the **Client ID** into `gradle.properties`:

   ```
   SPOTIFY_CLIENT_ID=your_client_id_here
   ```
5. While the app is in "Development mode", add the Spotify account you'll use under **User Management**.

### Getting your SHA-1

Both debug and release builds are signed with the debug keystore in this project, so one fingerprint covers both.

```bash
./gradlew signingReport          # look for "SHA1" under Variant: debug
# or
keytool -list -v -keystore ~/.android/debug.keystore -alias androiddebugkey -storepass android -keypass android
```

(On Windows use `gradlew.bat`, or run *Gradle → app → Tasks → android → signingReport* in Android Studio.)
Every machine has its own debug keystore, so register the fingerprint of the machine that builds the APK.

## 3. Build & install

1. Open the `TabletRemote` folder in Android Studio (Ladybug or newer, JDK 17). Gradle 8.9 downloads automatically
   from `gradle/gradle-wrapper.properties`. The `gradle-wrapper.jar`/`gradlew` scripts aren't bundled; if you want them,
   run `gradle wrapper` once or let Android Studio handle the sync.
2. Run the same APK on **both** the tablet and the phone.
3. Tablet needs the **Spotify app installed and logged in** (Premium is needed to start specific playlists/tracks on demand).

## 4. First-time use

**Tablet**
1. Open the app → *Host mode*. Grant Bluetooth/Nearby (and notification) permissions.
2. Tap **Connect / authorise Spotify** once and approve Spotify's dialog.
3. Tap **Start host service**. The notification shows the service is alive.
4. Optionally tap *Battery optimisation settings* and exempt the app, so the link survives long screen-off periods.

**Phone**
1. Open the app → *Client mode*. Grant permissions. It searches and connects automatically, and reconnects with
   backoff if the link drops.
2. Use the controls, volume slider and playlist list. Playlists are stored on the phone (`SharedPreferences`, JSON), so
   you can add/edit them (paste a `spotify:playlist:…` URI or an `open.spotify.com` share link) while online and use
   them offline. Four placeholder presets are included; replace them with your own.

Set the same **Pairing PIN** on both devices (main screen, default `0000`). It is a basic gate to stop nearby strangers
auto-connecting, not strong security.

## Wire protocol

Newline-delimited JSON in Nearby `Payload.fromBytes()`.

| Direction | Message |
|-----------|---------|
| Client → Host | `{"cmd":"SET_VOL","val":65}` (0–100) · `VOL_UP` · `VOL_DOWN` |
| | `{"cmd":"PLAY_URI","uri":"spotify:playlist:..."}` |
| | `PLAY` · `PAUSE` · `NEXT` · `PREV` · `{"cmd":"SEEK","pos":ms}` · `{"cmd":"SHUFFLE","val":true}` · `GET_STATE` |
| Host → Client | `{"evt":"STATE","spotify":true,"track":"..","artist":"..","paused":false,"pos":1234,"dur":200000,"shuffle":false}` |
| | `{"evt":"VOL","val":65}` (also pushed when hardware volume buttons are pressed) |
| | `{"evt":"ERR","msg":".."}` |

## Project layout

```
app/src/main/java/com/example/tabletremote/
  MainActivity.kt          mode switch (Compose)
  Protocol.kt              JSON protocol, line framing
  AppPrefs.kt / PlaylistStore.kt / Permissions.kt
  nearby/NearbyHost.kt     advertise + accept (tablet)
  nearby/NearbyClient.kt   discover + connect + auto-reconnect (phone)
  host/HostService.kt      foreground service, AudioManager, ContentObserver
  host/SpotifyController.kt  App Remote wrapper + PlayerState subscription
  client/ClientViewModel.kt
  ui/                      Compose screens
```

## Troubleshooting

* **Phones/tablets on Android 11 or below** need *Location* switched on (system toggle) for Bluetooth discovery.
* **"Spotify isn't connected"**: open the Spotify app once on the tablet, re-run *Connect / authorise Spotify*, and check
  the Client ID, redirect URI and SHA-1 in the dashboard. The service retries every 15 s.
* **Service killed on some vendors' ROMs**: also whitelist the app in the vendor's own battery/auto-start settings.
  The service uses `START_NOT_STICKY`, so after a reboot or force-stop, start it again from the app.
* **Foreground service types**: `connectedDevice|mediaPlayback` (Android 14+ requires the matching permissions, which
  are declared in the manifest).
* Library versions are pinned in `gradle/libs.versions.toml`; bump them if Android Studio suggests newer ones.
