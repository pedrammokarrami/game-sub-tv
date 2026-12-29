# Game Sub TV

The Google TV / Android TV app for AIGAMERIA Game Sub: a separate app whose one
job is to show the game's subtitles on the TV.

The phone does the reading and the translation; this app joins the same
six-character code on the AIGAMERIA relay (`wss://aigameria.com/ws/gamesub/CODE`)
and draws every line the phone sends.

## What it does

- **Pair with the code on the phone.** Game Sub → Display shows a six-character
  code; type it here (Google TV shows its keyboard when the code field is
  focused) and press Connect. Recent codes are offered as buttons, so the next
  time is one press.
- **Read the lines.** The newest line is the subtitle; the one before it stays
  under it, up to as many lines as you choose (1 to 3). Each line carries its
  original text above the translation.
- **Shape the look with the remote.** Size − / + (1 to 10), Colour (six
  colours), Background (off, shade, box) and Lines (1 to 3). Everything is
  remembered on the TV.
- **Speak the lines.** Speak on/off reads each translated line with the TV's own
  voice when the TV has one for that language; without one the subtitles keep
  working silently.
- **Over any app.** "Over any app" asks for the draw-over-other-apps permission
  and then draws the subtitles in a small window over whatever is on the TV (the
  game app, or the console input), kept alive by a foreground service. The
  notification's Stop action closes it.
- **Honest status.** Connecting, Connected, Reconnecting and Not connected are
  shown on screen; the app reopens the relay with a small growing wait when the
  network drops.

Only Android TV devices see it in the launcher (leanback app, banner included,
no touchscreen required). It uses the Android framework only: no AndroidX, no
libraries, and the relay client is RFC 6455 over TLS written for this app.

The same APK also installs on an Android phone or tablet: it appears as **Game
Sub TV** in the app drawer and works as a second screen beside the game (turn
the phone sideways).

## Install on Google TV

1. Open the TV's **Downloader** app (AFTVnews) and enter:
   `https://github.com/pedrammokarrami/game-sub-tv/releases/download/tv-latest/aigameria-gamesub-tv.apk`
2. Install and open **Game Sub TV**.
3. On the iPhone / Android phone open Game Sub → **Display**, turn on the TV
   option to see the address, and type the six-character code on the TV.

The Google TV home screen shows the app under *Your apps* with its banner.

## Build

GitHub Actions → **Build the Game Sub TV APK** → the newest run → the artifact
`aigameria-gamesub-tv-debug` holds the APK (a debug APK installs on Google TV
once "unknown sources" is allowed for the Downloader app). The same run also
updates the rolling `tv-latest` release.

Locally: `gradle :app:assembleDebug` (JDK 17, Android SDK 34).

## How it talks to the phone

The phone publishes each translated line to the AIGAMERIA relay as

```json
{ "v": 1, "code": "ABC234", "seq": 3, "source": "Reload before the wave hits.",
  "target": "پیش از رسیدن موج، دوباره پر کن.", "lang": "fa", "at": 1798541337670 }
```

and the relay passes it to every other socket on that code without storing it.
This app accepts a frame only when `v` is 1, the code matches, and either the
source or the translation is non-empty.
