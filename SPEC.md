# Specification: an iPhone-style Phone app for GrapheneOS

Status: draft 2, 2026-12-25. Decisions: Unified only, full replacement, gaps accepted, public repository. Name: Ringline. Licence: MIT.

This is an independent project. It copies the behaviour and layout ideas of the iPhone
Phone app. It ships no Apple name, logo, icon, artwork, font, sound or code.

## 0. Facts this rests on

| Fact | Value | Source |
|---|---|---|
| Reference app | Phone app, iOS 27 (layout unchanged since iOS 26) | Apple guide 126076; MacRumors iOS 27 guide |
| Target phone | Pixel 8 (`shiba`) | user |
| Target OS | GrapheneOS 2026121600, based on Android 17 QPR2 | grapheneos.org/releases |
| Google services | none assumed | GrapheneOS default |
| Screen | 1080 x 2400, 420 dpi, 60/120 Hz | Pixel 8 |
| SDK on this machine | platform 37.2, build-tools 37.0.0, emulator 37.3.10, image android-37.0 x86_64 | checked locally |
| JDK / Gradle on this machine | JDK 21.0.13 at `~/Android/jdk`, Gradle 9.9.4 | checked locally |
| SDK licence | already accepted on this machine | `~/Android/Sdk/licenses` |

`minSdk 35`, `targetSdk 37`, `compileSdk 37`.

Where sources disagreed, or said nothing, a value below is marked **(check)**.
Those values come from memory of iOS and must be compared with screenshots.

## 1. What the app is on Android

The app becomes the phone's **default Phone app** (Android's `ROLE_DIALER`).
That gives it four things a normal app cannot have:

1. It draws the in-call screen and the incoming-call screen (`InCallService`).
2. It may read and write the call log.
3. It may read and change the blocked-numbers list.
4. It may read the voicemail list that the system holds.

Safety rails:

- Emergency calls always go to the system's own emergency dialer. This app never handles them itself.
- If this app crashes during a call, Telecom should fall back to the GrapheneOS dialer. **(check in the emulator by killing the app mid-call)**
- The user can switch back at Settings > Apps > Default apps > Phone app. The README says so.
- Ringing sound stays with the system. The app sets `IN_CALL_SERVICE_RINGING` to false.

No `INTERNET` permission. Nothing leaves the phone.

## 2. Screens

Decision 2026-12-25: **Unified layout only.** The Classic layout is not built.

Bottom bar: Calls · Contacts · Keypad, and a separate Search button at the far right.
Voicemail is reached from the Filter menu ("Voicemails") and from voicemail rows in Calls.

### 2.1 Calls (Unified)

- Large title "Calls". "Edit" top left (Edit Favorites, Edit Voicemail Greeting, select calls). Filter button top right.
- Favorites strip on top: up to 8 round photos with names below. **(check: Apple says 8, TidBITS says 7 plus a cluster)**. "Show All" opens the full list.
- Below: one list in time order, newest first. Calls and voicemails mixed.
- Row: round photo or initials, name or number, a second line with line type ("mobile") or voicemail text, time on the right, and a blue phone button.
- Missed calls and voicemails show the name in red.
- Tap name or photo: open the contact card. Tap the phone button: call.
- Swipe left: blue "Remind Me" (in 1 hour, tonight, tomorrow, custom) and red "Delete".
- Touch and hold: menu with Call, Message, Copy, Add to Contacts, Block, Delete.
- Reminders appear at the top of the list until done.

Filter menu, top to bottom: Calls · Missed · Voicemails · Unknown Callers · Spam · Manage Filtering.
"Spam" shows only if carrier spam labels exist. On GrapheneOS they will not. See section 5.

### 2.2 All favourites ("Show All")

- Rows: photo, name, method (mobile, message). Tap to act.
- "+" adds from contacts. "Edit" reorders by dragging and removes.
- One favourite per contact per method. Stored by this app, not as Android "starred".

### 2.4 Contacts

- Large title "Contacts". "+" top right. Search field below the title.
- "My Card" at the top, from the Android profile contact.
- Alphabetical sections with sticky headers. "#" last.
- Index A to Z on the right edge. Dragging along it jumps and gives a light tick per letter.
- New contact and edit contact screens: first, last, company, phones with labels, emails, birthday, notes, photo.

### 2.5 Contact card

- Big round photo or initials on a soft colour background. Name below.
- Row of four rounded buttons: message, call, video, mail. Ones with no data are greyed. Touch and hold one to pick the default number.
- Grouped sections: phone numbers, emails, addresses, birthday, notes.
- Recent calls with this contact.
- Actions: Send Message · Share Contact · Add to Favorites · Block Contact. Red "Delete Contact" at the bottom of Edit.
- "Message" and "video" hand off to the user's chosen apps through Android intents.

### 2.6 Keypad

Layout **(check sizes)**:

- 3 x 4 grid of round keys. Digit large and light, letters small below ("ABC").
- Light: key fill #E5E5EA. Dark: #333333. Pressed: lighter, fades back in about 300 ms.
- Green round call button below the grid, centred. Delete key to its right, only when a number exists.
- Number shown large above the grid. Shrinks to fit. "Add Number" appears under it when typed.
- A matching contact appears under the number while typing. Tap it to use it.

Behaviour (Apple guide):

- Touch and hold 0: "+". Touch and hold *: pause ",". Touch and hold #: wait ";".
- Touch and hold the number area: Paste.
- Call with no number: fills in the last number dialled. Second tap calls.
- Hold Delete: clears faster and faster.
- Tones: system DTMF tones, following the system "dial pad tones" setting. Haptic tick on press.
- Dual SIM: line choice at the top, if two lines exist.

### 2.7 Voicemail

- List of messages from the system's voicemail store.
- Tap a row to expand it in place: progress bar, play/pause, speaker, call back, delete, share.
- Transcript text appears if the carrier supplies one.
- "Deleted Messages" list with "Undelete".
- "Greeting" button. Recording a greeting needs carrier support.
- If no visual voicemail exists, the screen says so plainly and offers "Call Voicemail".

### 2.8 Search (Unified)

- Searches calls, voicemails and contacts together.
- Calls first. Five results per group, then "See All".

### 2.9 Incoming call

- Phone locked or screen off: full-screen. Caller photo blurred as background. Name, "mobile", and a "slide to answer" track.
- Phone unlocked inside this app: the same screen with round red "Decline" and green "Accept" buttons.
- Phone unlocked in another app: the system draws a call notification. It will look Android-like. See section 5.
- Buttons above: "Remind Me" and "Message" (quick text replies).
- Volume or power press: silence the ring.

### 2.10 In-call screen

Arrangement **(check)**, two rows of three round buttons:

| | | |
|---|---|---|
| Audio | Video | Mute |
| More | End (red) | Keypad |

- Name at top, then the timer.
- "Audio": earpiece, speaker or Bluetooth. With no Bluetooth, it toggles the speaker.
- "Video": greyed. There is no video calling on a plain mobile call here.
- Touch and hold "Mute": hold.
- "More": Hold, Add Call, Merge, Swap, Hold Assist greyed.
- "Keypad": the in-call keypad fades in, with "Hide".
- Second call: Send to Voicemail, Message, Remind Me, End & Accept, Hold & Accept.
- Screen turns off near the ear (proximity sensor) while on the earpiece.
- Leaving the screen shows a green call pill. Tap to return.

## 3. Gestures

| Gesture | Where | Result | If interrupted |
|---|---|---|---|
| Tap | everywhere | act | lift outside: cancel |
| Touch and hold | rows, keys, card buttons | menu or alternate key | moving past slop cancels |
| Swipe left | call and voicemail rows | reveal actions | release before half: close |
| Full swipe left | call rows | delete | spring back if not past 60% |
| Drag | contacts index | jump to letter | lift: stay there |
| Drag | slide to answer | answer at the end | release early: knob springs back |
| Drag | favourites in Edit | reorder | lift: drop in nearest slot |
| Scroll | lists | large title shrinks to small title | — |
| Back gesture | Android edge | page follows the finger (predictive back) | release early: page returns |

The iPhone's own left-edge swipe is not copied. On Android that edge belongs to the system back gesture.

## 4. Look and motion

- **Type**: system font (Roboto on GrapheneOS). Large titles 34 sp bold. Body 17 sp. Secondary 15 sp. **(check: bundling the Inter font would look closer to iOS. It adds about 300 KB.)**
- **Colours**: this project's own palette, close in feel but not Apple's values. Light / dark:
  - accent blue #2F7BF6 / #4C8DFF
  - call green #2DBE60 / #3ACF6A
  - destructive red #F2453D / #FF5A50
  - background #FFFFFF / #000000
  - grouped background #F1F2F6 / #000000
  - grouped cell #FFFFFF / #1B1C20
  - keys #E3E4E8 / #303136
  - separator #C8C9CE / #36373C
- **Bars**: frosted glass bottom bar and top bar, as in iOS 26. A setting turns the glass off.
- **Corners**: grouped cells 10 dp. Bottom bar pill fully round.
- **Motion**:
  - Push and pop: about 350 ms. Page below moves 30%.
  - Tab change: instant, as on the iPhone. The highlight in the bar slides.
  - Menus: grow from the button in about 250 ms, with a blurred backdrop.
  - Expanding a voicemail row: about 300 ms.
- **Orientation**: portrait only, as the iPhone Phone app.
- **Icons**: drawn for this project. No SF Symbols.

## 5. Will not do

| Feature | Why |
|---|---|
| FaceTime audio and video | Apple service |
| Call Screening "Ask Reason for Calling" | Android does not let apps play audio into or listen to a mobile call |
| Hold Assist | Needs the call's audio. Android does not give it to apps |
| Live Voicemail | Needs the carrier or Apple to stream the message as it is left |
| Voicemail summaries and Call Context | Apple Intelligence |
| Live Translation on calls | Needs call audio and a translation model |
| Call recording | Android blocks call audio for third-party apps |
| Contact Posters sent to other iPhones, NameDrop | Apple service |
| iCloud sync | Apple service. Contacts sync with whatever account the phone uses |
| Carrier "Spam" labels | Carrier service. The filter entry is hidden |
| An iOS-style banner over other apps | Android draws call notifications itself. It would need the "display over other apps" permission. Not planned |
| Apple ringtones and sounds | Apple property. The system ringtones are used |

Partial, depending on the carrier and GrapheneOS:

- **Visual voicemail and transcripts.** GrapheneOS says this may not work. If it does not, the Voicemail screen offers "Call Voicemail".
- **Silence Unknown Callers.** Possible through Android's call screening role. Unknown calls go to voicemail and the Unknown Callers list.
- **Video button.** Shown greyed, to keep the layout.

## 6. Feature priority

**Must match** (first minute):

1. Keypad look, feel, tones and long-press keys.
2. Calls list with favourites on top.
3. Placing a call, the in-call screen, ending a call.
4. Incoming call screen, locked and unlocked.
5. Contacts list with index, and the contact card.
6. Light and dark, frosted bars.

**Should match** (first week):

1. Favourites with edit and reorder.
2. Voicemail list and playback.
3. Search across calls and contacts.
4. Remind Me, quick text replies, blocking, Unknown Callers.
5. Second call, hold, merge, swap.
6. Contact editing, sharing, My Card.
7. Dual SIM line choice.

## 7. Performance budget

| Measure | Budget |
|---|---|
| APK size | under 1 MB |
| Cold start to usable keypad or Calls list | under 300 ms |
| Incoming call: ring to screen drawn | under 500 ms, also from a cold process |
| Key press to tone and highlight | under 30 ms |
| Memory while browsing | under 40 MB |
| Frames drawn while idle | 0. The in-call timer redraws once per second only |
| Background work after leaving the app | none, except during a call |

## 8. Architecture

As the handoff, section 5. One `Activity` for browsing. One `Activity` for calls, shown over the lock screen.

```
MainActivity
 └─ root FrameLayout
     ├─ tab pages: Calls/Recents, Favorites, Contacts, Keypad, Voicemail
     ├─ pushed screens: contact card, edit, search, settings
     └─ glass bars and popups
CallActivity (showWhenLocked, turnScreenOn)
 └─ incoming / in-call / keypad overlay
PhoneInCallService (InCallService, binds to Telecom)
 └─ CallRegistry: list of calls, state, audio route, listeners
```

Data: call log and contacts from the system providers, read into primitive arrays (handoff 7.1). Favourites, reminders and settings in small files.

## 9. Build order

| Stage | Build | Gate |
|---|---|---|
| 1 | Empty app, theme, light and dark, insets, default-dialer request | Minified build installs, asks for the role, starts |
| 2 | Call log and contacts loading, with 5,000 test contacts and 3,000 test calls | First screen from cache, loads in background |
| 3 | Calls list and Contacts list with index | Fast fling with almost no late frames, 0 frames idle |
| 4 | Tab bar, glass bars, Filter menu, touch-and-hold menus, swipe actions | Back works from every state |
| 5 | Keypad and placing calls | Calls connect in the emulator. Tones and long-press keys work |
| 6 | InCallService, in-call screen, incoming screen | `adb emu gsm call` rings, answers, mutes, holds, ends. App killed mid-call: call survives |
| 7 | Contact card, edit, favourites, search | Empty, one-item and huge cases look right |
| 8 | Voicemail, blocking, Unknown Callers, Remind Me, quick replies | Each action shows in the system providers |
| 9 | Large text, dark mode, permissions refused, role refused | Handoff section 8 checklist passes |
| 10 | README, licence, signing, release | Fresh download installs and runs |

## 10. Testing limits

- The emulator can fake calls with `adb emu gsm call <number>`. It cannot fake a real carrier, VoLTE, visual voicemail or Bluetooth.
- A real Pixel 8 is needed for: proximity sensor, earpiece audio, Bluetooth routing, dual SIM, visual voicemail.
- Until then, the README says "tested on an emulator only".
