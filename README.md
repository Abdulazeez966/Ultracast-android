# UltraCast for Android (APK 1)

What this version does: finds your laptop on the phone's hotspot, adds it with the matching 4-digit number (only the laptop confirms), reconnects later with no number, shows the laptop screen, lets you control it by touch and typing, and sends files both ways.

Not in this version (APK 2): showing the phone's screen on the laptop and controlling the phone from the laptop, floating window, power actions.

## Build the APK in GitHub's cloud (no Android Studio needed)

1. Put this folder's contents in a GitHub repository (see BUILD-GUIDE.md).
2. Open the repository's **Actions** tab. The "Build APK" run starts by itself (or press **Run workflow**).
3. When the run has a green tick, open it and download **UltraCast-apk** under Artifacts. Unzip it to get `app-debug.apk`.
4. Copy it to the phone and tap it. Allow "install unknown apps" once when Android asks.

## Tests that run without Android

`sh tools/core-test/run.sh` (needs `kotlinc`, Java 17+ and, for the live checks, `node` and the laptop project in the sibling folder `ultracast-windows`). It compiles the phone's logic and checks it against the real laptop code: matching number, proofs, file transfer and the opening conversation with the real laptop server.

## Not verified yet

The Android screens and the connection to Android's own video (WebRTC) library were written without being able to compile them with the Android tools. The first GitHub build is the real test. If it fails, copy the red error text from the failed run and send it back.


## Version 0.7.0 (2026-10-27)
- Fixed: the laptop picture was cropped on the phone. It is now sized to fit, and turns the phone sideways (button: Upright / Sideways).
- The connection now stays alive while you use other apps. A notification shows while connected, with a Disconnect button. Only Disconnect (or the laptop closing) ends it.
- New: show this phone's screen on the laptop, and let the laptop tap, swipe and type on it (Accessibility). Not yet tried on real hardware.
- New Settings layout: small choices are menus, Files and Trusted laptops are their own pages.
- Trusted laptops still reconnect silently, with no number.

## Version 0.7.1 (2026-10-27)
- Settings: Video quality (Auto, Low, Medium, High; the laptop obeys), Laptop sound switch, Save files to (UltraCast folder or ask each time), Disconnect when idle (Never or after 10 minutes; default Never).
- A file whose name is already saved now asks: Replace it, Keep both or Skip.
- Transfer history is its own page, opened from the connected page or from Devices. It is kept between sessions.
- Viewer: pinch to zoom, drag to move around, double tap to go back to the whole picture. While controlling, tap "Zoom view" to do this; tap "Back to control" to go back. Two-finger drag scrolls the laptop and pinching zooms it while controlling, as before.
- Needs laptop app 0.6.1 for the Video quality setting to take effect.

## Version 0.8.0 (2026-10-28) - the final build
- The laptop screen page: full screen (system bars hide), with a small black square menu (3 cyan lines) in the top right instead of the bar of buttons. All the old buttons live in that menu.
- Floating window: the laptop's picture floats over other apps (drag, - / +, Control, open app, close). Needs "Display over other apps" (Settings > Display over other apps).
- Power: "Laptop power" (Lock, Sleep, Restart, Shut down). The laptop asks its owner to confirm all but Lock. The laptop can also lock this phone or open its power menu (needs Accessibility on; lock needs Android 9+, power menu Android 12+).
- The laptop can turn this phone's screen landscape / portrait / automatic (uses a 1-pixel invisible window, needs "Display over other apps").
- Copy and paste both ways (text, up to 6000 characters; Settings > Copy and paste). Laptop to phone works any time. Phone to laptop works while UltraCast is in front, or from the notification's "Send clipboard" button. Text a password manager marks as secret is never sent. What was on either clipboard before connecting is not sent.
- Font: Jost (Futura-style, words and numbers; numbers use tabular figures), SIL Open Font License, in res/font.
- Security: a returning laptop and phone now sign every call description with their shared key, so nobody in between on the hotspot can swap the call's encryption keys. Needs laptop app 0.7.0. Older phone apps are refused by the new laptop app until updated.
- None of the new screens has been compiled or run on a real phone yet. The first GitHub build is the test.

## Version 0.8.1 (2026-10-28)
- New: this phone's sound goes to the laptop while the phone screen is shared (Settings > This phone's sound on the laptop, on by default). Uses Android's "audio playback capture" (Android 10+). Android asks for the Microphone permission when sharing starts; UltraCast never records the microphone, only what apps play. Apps that forbid being captured (many streaming, DRM and calling apps) stay silent. The phone keeps playing the sound itself as well.
- Sound travels as plain 48 kHz stereo pieces beside the picture (about 1.5 Mbit/s on the hotspot). The laptop has Phone sound on/off in the screen page menu.
- Needs laptop app 0.7.1. Not tried on a real phone.

## 0.8.2: screens that go dark
- Stays awake while connected (a screen-bright wake lock), released on disconnect.
- Laptop menu "Black out phone screen, keep it working": lowest brightness via a 1-pixel invisible window (needs "Display over other apps"); nothing black is drawn, so the mirror stays real. "Wake the phone" lights it for 5 s.
- Phone menu "Hide laptop screen (black cover)" while controlling.
- The laptop is told when the phone locks/unlocks and vice versa; locked notices only. No PIN is stored and nothing unlocks for you.
- Not verified on hardware: brightness 0 from an overlay on every phone make; a fully locked phone may stop the capture.

## 0.8.3: fonts
Jost for words and numbers; Barlow dropped in 0.9.5 (it is a grotesk, banned by the font guide).

## 0.9.0: staying connected, and easier to use
- **Leaving the app no longer ends control.** Control stays on while you use other apps. If the link drops, the phone knocks again by itself for 2 minutes ("Reconnecting...") before giving up; a "Try again" button follows.
- **Four tabs: Home, Control, Devices, Settings.** Control is reachable any time and shows a helpful empty state when nothing is connected.
- Connects by itself when a trusted laptop is nearby (Settings > Connect automatically; Disconnect pauses it until the laptop has been away). Opens straight to the last direction used, and opens the laptop's picture by itself.
- Home shows a one-tap Connect and a setup checklist (Notifications, no battery limit, Accessibility, Display over other apps).
- Scan the code on the laptop (Google's scanner, no camera permission); the matching number is still confirmed on the laptop.
- The screen menu is grouped (Control, View, Send, Laptop) and only shows what can work now.
- Rare settings moved under Settings > Advanced. A three-screen intro on first start (can be shown again).
- Share > UltraCast in any app sends the file to the connected laptop.
- New dependency: play-services-code-scanner (the first GitHub build must download it). Not verified on hardware.

## 0.9.1
Settings > Advanced > **Screen sharing log**: a diary of every step when the laptop looks at this phone (request, Android's answer, service start with its exact types, capture start, offer signed or not, laptop's answer, link state) with the exact Android error if a step fails. Refresh, Copy and Clear buttons. Also the failure note now names the error type.

## 0.9.2
Fixes from the first real screen-sharing log (Android 16): (1) Android's check "Media projections require a foreground service of type MEDIA_PROJECTION" sometimes failed right after the permission; the service now restarts its foreground state before sharing and the app retries twice (0.5 s apart) with the same permission. (2) A late "stopped" message from an older capture used to end the new share a moment after it began; each capture now only listens to its own stop.

## 0.9.3
Colors: the dark theme's navy is now neutral gray, same values as laptop 0.8.7. The cyan accent and glow are unchanged. Light theme unchanged. Changed in Theme.kt, the screen menu, the intro and reconnect overlays, the floating window bar and colors.xml.

## 0.9.4 (design guides applied)
- Glow only on active things: primary buttons no longer glow (cards for a nearby, connecting or controlling laptop still do).
- Reduced motion: with Android's "Remove animations" on, the wavy ring is drawn still.
- Privacy and licenses: Settings > Advanced > Privacy and licenses, PRIVACY.md, and the Jost OFL license text in the app's assets.

## 0.9.5
- Barlow removed (grotesk, banned by the font guide). Jost does numbers too, with tabular figures.
- Bottom bar: the highlight slides to the tab you pick (about 0.22 s; jumps instead if the phone's animations are off).
- Not verified on a device: this build has only been syntax-checked here, the GitHub build is the real compile test.

## 0.9.6
- New app icon (concept A, the ring: dot, solid ring, wavy outer ring) as an adaptive icon on the #121315 background, plus a monochrome version for Android 13+ themed icons. Not seen on a real launcher yet.

## 0.9.7
- Light theme: the slight blue tint is gone (neutral gray backgrounds, borders and text; accent unchanged). Dark theme and design guides unchanged. Syntax-checked only; the GitHub build is the real compile test.

## 0.9.8
- The phone now answers the laptop's menu commands (turn the screen, dark screen, lock/power menu) that arrive over the phone-screen control lane, so they work when only "This laptop controls the phone" is running. Before, they were only understood on the main link. Turning the screen and dark screen work without Accessibility; both still need "Display over other apps" (the phone says so if it is off).
- Not verified: only brace-balance checked here (no Kotlin compiler in this environment); the GitHub build is the real compile test.

## 0.9.10
Housekeeping only, no behaviour change. Removed an unused list-of-choices screen piece, an unused lock check, an unused colour and three unused imports. Kept `ControlState.pause()` because the core test uses it.

## 0.9.9
- Settings > Approvals > "Don't ask me for my laptop": a trusted laptop can look at this phone and send files without UltraCast asking first (sets "Laptop asks to see this phone" and file receiving together). Android's own "Start recording or casting?" box cannot be removed and still appears.
- The laptop can ask to see the phone while UltraCast is not open: a pop-up notification "The laptop wants to see this phone" appears; one tap opens Android's box (Android does not let apps open it from the background any other way). If nobody taps within 90 seconds the request is declined politely. With "Ask me first" the notification says to tap to answer.
- Not verified: only brace-balance checked (no Kotlin compiler here); the GitHub build is the real compile test. Needs the Notifications permission (Home checklist).
