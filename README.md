# Ringline

An iPhone-style phone app for Android. It is built for GrapheneOS on a Pixel 8.

It copies the layout and behaviour of the iOS Phone app's Unified view.
It does not use Apple's artwork, icons, fonts, sounds or colours.
It is an independent project. It is not made by or connected with Apple or Google.

## What it does

- **Calls**: favourites row, recent calls grouped by number and day, missed calls in red.
  Swipe to delete or set a reminder. Touch and hold for more actions.
  Filter by Missed, Voicemails or Unknown Callers.
- **Contacts**: A–Z list with an index bar, My Card, contact card, edit and create.
- **Keypad**: tones, contact match as you type, long press for `+`, `,` and `;`.
- **Search**: one field for calls, contacts and voicemail.
- **Calls on screen**: its own incoming and in-call screens.
  Mute, keypad, speaker and audio route, hold, call waiting, merge and swap.
  Slide to answer when the phone is locked.
- **Settings**: Silence Unknown Callers, blocked numbers, quick text replies,
  Appearance (Automatic, Light or Dark) and Frosted Glass on or off.

It becomes the phone's default Phone app. Emergency calls are always left to the system.

It asks for no internet permission. It sends nothing anywhere.

## What it does not do

| Feature | Why |
|---|---|
| FaceTime | Apple service |
| Call Screening that asks the caller's reason | Android does not let apps hear or play into a mobile call |
| Hold Assist, call recording, live translation | Same reason: no call audio for apps |
| Live Voicemail, voicemail summaries | Need the carrier or Apple services |
| iCloud sync, Contact Posters, NameDrop | Apple services |
| Carrier spam labels | Carrier service |
| A call banner drawn over other apps | Android shows its own call notification instead |
| Apple ringtones | Apple property. The system ringtones are used |

Visual voicemail works only if the carrier and GrapheneOS support it.
If not, the Voicemail filter offers "Call Voicemail".

## How it was tested

**Emulator only.** No real phone has run it yet.

The emulator was an Android 17 Pixel 8 image with 5,000 test contacts and 3,000 test calls.

Checked there:

- setting it as the default Phone app;
- Calls, Contacts, Keypad and Settings in light and dark;
- the Appearance setting, in all three choices;
- an incoming call and an active call, faked with `adb emu gsm call`;
- scrolling speed: about 4% slow frames in a long fling, no work when idle.

Not checked yet:

- a real SIM, carrier, earpiece, proximity sensor, Bluetooth or dual SIM;
- visual voicemail;
- outgoing calls, call waiting and the locked slide-to-answer screen;
- what happens if the app is killed during a call;
- TalkBack. Menus and alerts are drawn by the app and are not yet read aloud.

## Install

Download `ringline-0.1.0.apk` from the [Releases](../../releases) page. Open it on the phone to install.
Or, with a computer:

```bash
adb install ringline-0.1.0.apk
```

Open Ringline and tap Continue. Android asks you to confirm it as the Phone app.

Release builds are signed with this certificate (SHA-256):

`73d8daa0927d98cecbeb8edaebf2966df8b0fdd6a24d8f98b96eee9500a6e860`

Apps such as AppVerifier can check it. Later releases use the same key, so they install as updates.

## Build

Needs the Android SDK (platform 37) and JDK 21.

```bash
./gradlew assembleRelease
```

The APK is written to `app/build/outputs/apk/release/`.
Without a signing key it is signed with your debug key.
To sign with your own key, pass a properties file with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`:

```bash
./gradlew assembleRelease -Pringline.signing=/path/to/signing.properties
```

Keep that file and the key out of git.

## Switch back to the system Phone app

Settings → Apps → Default apps → Phone app. Pick the one you want.

## Licence

MIT. See [LICENSE](LICENSE).
