<p align="center">
  <img src="docs/icon.png" width="96" alt="Bedtime RW+ icon">
</p>

<h1 align="center">Bedtime RW+</h1>

<p align="center">
  <b>A bedtime mode that actually works, now with "Messages from".</b><br>
  Hides every notification at night, keeps your phone silent, and hands everything back in the morning.
  Messages from the people (and group chats) you choose still get through.
</p>

<p align="center">
  <a href="../../releases/latest"><b>⬇ Download the latest APK</b></a>
  &nbsp;·&nbsp; Android 10+ &nbsp;·&nbsp; Free &amp; open source &nbsp;·&nbsp; No ads, no tracking
</p>

<p align="center">
  <a href="../../releases/latest"><img src="https://img.shields.io/github/v/release/Shakmax-26/bedtime-mode-reworked?label=latest&color=4c6ef5" alt="Latest release"></a>
  <img src="https://img.shields.io/badge/Android-10%2B-3DDC84?logo=android&logoColor=white" alt="Android 10+">
  <a href="#license"><img src="https://img.shields.io/badge/license-free%20for%20noncommercial%20use-555" alt="Free for noncommercial use"></a>
</p>

> **This is a fork.** Bedtime RW+ is based on
> [Bedtime Mode Reworked](https://github.com/IvanTymoshenko/bedtime-mode-reworked) by Ivan
> Tymoshenko ([license](#license)), who wrote everything except "Messages from". It is a **separate app**
> with its own app ID, so it installs **next to** the original: its own settings, its own Do Not
> Disturb rule ("Bedtime RW+") and its own Quick Settings tiles ("Bedtime RW+", "Grey RW+").
> Use only one of the two at a time (see [Installing next to the original](#installing-next-to-the-original)).
> Like the original? [Buy its author a coffee](https://buymeacoffee.com/mr.ivan.tymoshenko).

---

## Why this exists

*(The original author's story.)* I use an OPPO Find N6. On **ColorOS 16**, Bedtime mode was my favourite feature: when it was on,
**nothing** showed up in the notification shade and nothing pushed or buzzed. When the scheduled
bedtime ended, usually in the morning, **every notification came back to the shade**, so I could
calmly review them all at once.

Then I updated to **ColorOS 17** (17.0.0.101 Global). Bedtime mode still exists and can still be
scheduled. But while it's running, notifications **still appear in the shade and still pop up**,
which completely defeats the point. On top of that, the Bedtime toggle was removed from the
quick settings panel.

So I built the app myself: it does what Bedtime mode used to do, and it doesn't depend on the
phone's broken built-in feature.

If your phone's bedtime mode lets notifications through, this is for you. It works on any
Android 10+ phone, not just OPPO.

## What it does

<p align="center">
  <img src="docs/screenshots/shade-during-bedtime.png" width="560" alt="Notification shade during bedtime: only the 'Bedtime is on · 16 hidden' notice and ongoing system status are visible">
  <br><sub>During bedtime, the shade shows only the app's own "Bedtime is on" notice and ongoing system status.</sub>
</p>

- 🌙 **Hides notifications at night.** Nothing shows in the shade, no banners, no pop-ups.
- 🔕 **Keeps the phone silent.** No sound or vibration. **Alarms still ring.** Optionally let calls
  through from starred contacts, people you pick, or all your contacts, and/or repeat callers
  (the same person calling twice within 20 minutes). Works for phone calls and calling apps
  like WhatsApp; the call rings and shows the call screen.
- 💬 **Messages from** *(new in RW+)*: messages from chosen people still show in the shade and make
  your notification sound, in your SMS app, WhatsApp, WhatsApp Business, Telegram (and forks),
  Signal, or any app you add. Group chats stay hidden unless you allow a group. See
  [Messages from](#messages-from).
- ☀️ **Gives everything back.** When bedtime ends (or when you turn it off), every hidden
  notification returns to the shade, untouched, with its buttons and actions still working.
- 🌑 **Black & white screen** (Android 15+). Turns the screen grey during bedtime so it's less
  tempting to scroll. Choose separately for scheduled bedtime and for turning it on by hand. No
  extra permissions; colour comes back when bedtime ends. There's also an optional **Grey screen**
  Quick Settings tile for black & white anytime, without muting or hiding anything.
- ⏰ **Schedule** with start/end time and the days of the week. Times follow your phone's
  12/24-hour setting.
- ⏰ **Ends with your alarm** (optional: *End when an alarm rings*, under Schedule).
  Bedtime turns off the moment any alarm starts ringing, so it fits days when you wake up at
  different times. The setting shows your next alarm. The wake-up time becomes the latest bedtime
  can last, for days with no alarm. Works however bedtime was turned on (schedule, tile or app),
  with any clock app, and needs no extra permissions.
- 🔌 **Only while charging** (optional, off by default, in the schedule settings). Bedtime starts when
  you plug in during your bedtime hours and runs until you unplug, even past wake-up time. A loose
  cable (under 10 seconds) doesn't count. It needs *Turn on automatically*; plugging in or
  unplugging also resets a manual on/off. From the original app's version 1.5.
- ⚡ **Quick Settings tile** to turn bedtime on or off anytime, regardless of the schedule.
  Turning it back on resumes tonight's schedule and ends at the usual time. *Turn off for
  tonight* stays in place even if you change the bedtime or wake-up time afterwards.
- 📌 **"Bedtime is on" notice** in the shade while active, with a *Turn off* button.
- 📜 **History**: what was hidden each night, by app, how much came back, and what didn't (with
  its text). The app also keeps its own on-device copy of everything it hid for 7 days, so you can
  never miss anything. After each night it checks that everything came back and retries if not.
  If an app withdrew a notification during the night (Gmail does that with all of its own as soon
  as you open it), Android can't bring it back, so you get a copy with that app's icon a few
  seconds after bedtime ends. Notifications you tapped or swiped away yourself, and notices that are
  over (charging complete, a map update, an alarm reminder), get no copy. The copy of a chat has
  all its waiting messages. On Android 13 and later copies are shown as conversations, which
  should let phones like ColorOS draw the app's icon instead of Bedtime RW+'s moon. With *Usage
  access* allowed, History also says whether you had opened that app on the phone. The same can
  happen when the phone updates an app or closes it by force at night; History shows that too. Don't want
  copies from apps you opened during bedtime? Turn off *Always bring everything back*.
- ✅ **Allowed apps** that are never hidden, plus an option to hide or show system notifications.
  *(New in RW+)* For each allowed app, choose **Silent**, **Vibrate** or **Sound** (your phone's
  notification sound, even while muted). Ongoing notifications and anything the app itself keeps
  quiet stay silent. An app on your phone's own Do Not Disturb exceptions ("apps that can
  interrupt", or *Override Do Not Disturb* in its notification settings) makes its own sound or
  vibration whatever you choose here: remove it from that list to keep it quiet. (Bedtime's rule
  asks Android 15 and later to ignore that list, but ColorOS doesn't follow it.)
- 🎨 **Two looks.** *Fancy*: a dark screen with a 24-hour dial you drag to set your bedtime,
  everything in big rounded tiles, and 8 accent colours to choose from. *Classic*: simple Material
  cards. Switch any time.
- 🔄 **In-app updates.** When a new version is out, you get a notification and a pop-up in the app
  with what changed and an *Update now* button, so you don't need to come back here. Tap *Later*
  to stay on your version: you'll be reminded once a week, and can update any time from
  Settings → *Check for updates*.

### Fancy look

<p align="center">
  <img src="docs/screenshots/fancy-phone.png" width="270" alt="Fancy look on a phone: schedule dial showing 'Sleeping until 08:00' and a Turn off button">
  &nbsp;
  <img src="docs/screenshots/fancy-phone-tiles.png" width="270" alt="Fancy look on a phone: tiles for days, held notifications, Do Not Disturb, starred calls and last nights">
  &nbsp;
  <img src="docs/screenshots/fancy-colours.png" width="270" alt="Fancy look settings: pick one of 8 accent colours">
  <br><sub>On a phone (or a foldable's cover screen). Pick from 8 colours: Blue, Amber, Coral, Rose, Green, Teal, Lime, Silver.</sub>
</p>

<p align="center">
  <img src="docs/screenshots/fancy-unfolded.png" width="720" alt="Fancy look: 24-hour schedule dial showing 'Sleeping until 08:00', a Turn off button, and tiles for held notifications, Do Not Disturb, starred calls and recent nights">
  <br><sub>Unfolded / tablet / landscape: two columns (shown in Amber). Drag the moon (bedtime) or the dot (wake up) around the dial.</sub>
</p>

<p align="center">
  <img src="docs/screenshots/fancy-settings.png" width="360" alt="Fancy look settings page">
  &nbsp;
  <img src="docs/screenshots/classic-unfolded.png" width="360" alt="Classic look with Material cards">
  <br><sub>Settings page (left), with the switch between Fancy and Classic. The Classic look (right).</sub>
</p>

<p align="center">
  <img src="docs/screenshots/quick-settings-tile.png" width="320" alt="Quick Settings panel with the Bedtime tile">
  <br><sub>The Bedtime tile in Quick Settings: one tap to turn it on or off.</sub>
</p>

## Messages from

Settings → Sound → **Messages from** (in both looks, under *Calls from*).

- **Who:** Nobody (the default, so nothing changes until you pick), Starred contacts, Chosen
  contacts (picked in the app, separate from the calls list), All contacts, or Same as calls.
  Their messages are not hidden: they show in the shade.
- **Sound:** *Allowed messages* in Settings → Sound: **Silent**, **Vibrate** or **Sound** (Sound by
  default). Each person in *Chosen contacts* can have their own choice too (Messages from →
  Chosen contacts, under their name). Do Not Disturb mutes every app, and ColorOS ignores the
  rule's list of who may get through, so for Vibrate or Sound the app lifts muting for a few
  seconds, vibrates or plays your phone's default notification sound (and vibrates, following the
  ring mode), then mutes again. Each message plays once; a ring mode of Silent stays silent. Something
  else arriving in those few seconds could make its sound too.
- **Apps:** your phone's default SMS app (whichever it is), WhatsApp, WhatsApp Business, Telegram
  and its forks (Telegram X, Nekogram, Plus, Nagram, Cherrygram, OwlGram), Signal and Molly, each
  with its own switch, plus *Add another app*.
- **Group chats** stay hidden, even when an allowed contact writes in them, unless you allow the
  group: tap **Groups** next to an app. Android can't list an app's groups, so the list shows groups
  that have sent a notification to this phone (with bedtime on or off); only their name and chat
  ID are kept, on the phone. You can also type a group's name. For each group, choose *Everyone in
  this group* or *Only my allowed contacts* (checked every 2 minutes, so their message can take up
  to 2 minutes to show). Muted groups don't send notifications, so they can't come through.
- **Recent checks** (bottom of Messages from): the last 20 messages checked during bedtime, what
  their app told about them (group or not, sender, number, contact link, chat ID) and what
  happened. On the phone only, no message text, cleared when the app restarts.

How it decides, without reading any message text (so any language works): apps attach
conversation data to their notifications for Android's conversation features: who sent each
message (a "person", sometimes with a phone number or contact link), whether it's a group, the
group's name and a chat ID. Bedtime RW+ only uses that. **If the sender or chat can't be
identified, the message stays hidden.** Known limits:

- Telegram (and Signal for people who aren't in your contacts) only give the sender's **name**, so
  a stranger using the same name as your contact could get through.
- Telegram channels look like one-to-one chats named after the channel; Telegram X marks them as
  bots, which stay hidden.
- WhatsApp and Telegram X add a message count to group names while several messages wait
  ("Family (3 messages)"). Groups picked from the list are recognised by their chat ID, so that
  doesn't matter; a typed name is compared with the name seen before the count was added.
- Signal with the privacy setting "No name or message" identifies nobody, so it stays hidden.
- WhatsApp Business and group chats in Google Messages couldn't be checked from published data:
  use *Recent checks* to see what they report on your phone.
- Changing Messages from during bedtime applies to new messages; what's already hidden stays
  hidden until morning.

## Installing next to the original

Bedtime RW+ (`io.github.shakmax26.bedtimemode`) and Bedtime Mode Reworked
(`io.github.ivantymoshenko.bedtimemode`) are separate apps. Both can be installed, but only one
should run its schedule: two apps hiding and muting at once get in each other's way. While you use
RW+, open the original app and turn **Turn on automatically** off (and turn bedtime off there).

## Install

Bedtime RW+ updates itself from inside the app (from this repository's releases).

1. On your phone, open the **[latest release](../../releases/latest)** and download
   `BedtimeRWPlus-x.y.z.apk`.
2. Open the downloaded file. If asked, allow your browser or file manager to
   **install unknown apps**. *(ColorOS may say "Risk detection failed". Tap **Continue installation**.)*
3. Open **Bedtime RW+** and follow the setup. It's one permission per screen, with instructions:

| Step | Why it's needed |
| --- | --- |
| **Notification access** | To hide notifications at night and bring them back. Nothing is read, stored online or sent anywhere. |
| **Do Not Disturb access** | To keep the phone silent. Usually granted automatically with the step above. |
| **Notifications** | For the "Bedtime is on" notice and update alerts. |
| **Unrestricted battery** | So the phone doesn't stop the app in the middle of the night. |
| **Turn off the phone's own Bedtime / DND schedules** | So they don't fight with this app. |
| **Quick Settings tile** | One-tap on/off from the top-right swipe-down panel. |
| **Your bedtime** | Pick when it starts and ends. |

> **"Restricted setting" / switch greyed out?** Android blocks notification access for apps
> installed from a downloaded file. Go to **App info → ⋮ (top-right) → Allow restricted settings**,
> then try again.

> **ColorOS / OxygenOS:** also go to **App info → Battery usage → Allow background activity**,
> and lock the app in Recent apps.

## How it works (for the curious)

- **Hiding:** the app uses Android's built-in **notification snooze** (through notification access).
  Snoozed notifications leave the shade and Android itself puts them back when the snooze ends.
  If you turn bedtime off early, the app ends the snooze right away and everything returns
  almost at once.
- **Silence:** the app creates its **own Do Not Disturb rule**, called *Bedtime RW+* in
  your DND schedules. Keep it enabled. Your other DND settings are never touched. When bedtime
  ends, the rule stays on just until the hidden notifications are back (so they return
  silently), usually well under a second, then turns off.
- **Never hidden:** alarms, calls, ongoing notifications (music, navigation, downloads),
  any apps you allow, and messages allowed in *Messages from*.
- **Bundled chats:** WhatsApp and Telegram put several chats under one "bundle header". Hiding a
  header hides every chat under it, so a header is never hidden while an allowed chat under it
  shows, and is hidden again as soon as no allowed chat is left.
- **Ending with your alarm:** the app notices when something starts playing as an alarm sound
  (ColorOS Clock rings without a notification, so this is the reliable signal), or when a clock
  app posts a ringing-alarm notification. Snoozing still counts as the alarm having rung.
- **On time, even on aggressive phones:** some phones delay app timers by up to an hour to save
  battery. The app works around this so bedtime starts and ends on the minute.
- **Privacy:** the only network request is checking GitHub Releases for updates. Everything else
  stays on your phone.

## Google Play

Bedtime RW+ is not on Google Play. The original Bedtime Mode Reworked has a Google Play beta: see
[its page](https://github.com/IvanTymoshenko/bedtime-mode-reworked#google-play-beta-test).

## Tested phones

Tested with the original Bedtime Mode Reworked (Messages from is new in RW+ and still being tested):

| Phone | OS | Status |
| --- | --- | --- |
| OPPO Find N6 | ColorOS 17 (Android 17) | ✅ Works |
| OPPO Find X9 Ultra | ColorOS 17 (Android 17) | ✅ Works |
| OnePlus 15 | ColorOS 17 (Android 17) | ✅ Works |
| OnePlus 13 | ColorOS 17 (Android 17) | ✅ Works |
| realme GT 7 Pro | ColorOS 17 (Android 17) | ✅ Works |

Tried it on another phone? [Open an issue](../../issues) with your model and OS version and it'll be added here.

## FAQ

**Will I lose notifications?** No. Hidden notifications are snoozed, not dismissed, and they come
back when bedtime ends. If an app withdraws its own notification while it is hidden, you get a copy
instead; only notices that are over, like "charging complete", are left out. The app also keeps its
own 7-day log of everything it hid (*History → See everything that was hidden*).

**Does it drain the battery?** No. It does nothing until a notification arrives or bedtime starts
or ends.

**Can I still be reached in an emergency?** Alarms always ring. In Settings → Sound, *Calls from*
picks who rings on the first call: starred contacts, people you choose in the app, or all contacts
(phone, WhatsApp, Telegram or any calling app), with your ringtone and the call screen. *Repeat
callers* separately lets anyone through who calls twice within 20 minutes; turn it off if spam
callers keep trying. *Messages from* does the same for messages (see [Messages from](#messages-from)).

**I wake up at different times. Can bedtime end with my alarm?** Yes. Turn on *End when an alarm
rings* and set the wake-up time to the latest you'd ever get up. Bedtime then ends whenever your
alarm goes off, and at the wake-up time on days without one.

**My phone isn't an OPPO. Will it work?** Yes. It only uses standard Android features (Android 10+).

## Troubleshooting

| Problem | Fix |
| --- | --- |
| Notification access switch is greyed out | App info → ⋮ → *Allow restricted settings* |
| Stops working overnight | Allow unrestricted battery / background activity; lock the app in Recents |
| Phone still makes sounds | Check *Silence with Do Not Disturb* is on, and that *Bedtime RW+* is enabled in DND schedules |
| Two bedtime modes fighting | Turn off the system Bedtime (Digital Wellbeing → Bedtime mode → routine: *None*), and the original Bedtime Mode Reworked's schedule if it's installed |
| An allowed app set to *Silent* still vibrates or rings | It is on the phone's own Do Not Disturb exceptions. Take it off: in its notification settings turn off *Override Do Not Disturb*, or remove it from Do Not Disturb's allowed apps. The diagnostic log names the app ("got through do not disturb") |
| An allowed message stayed hidden | Settings → Sound → Messages from → *Recent checks* shows what its app reported and why |

Found a bug? [Open an issue](../../issues). Include your phone model and Android/OS version, and
if you can, the file from Settings → About → *Save diagnostic log* (times and app names only, no
message text).

## Building from source

Requires JDK 17+ and the Android SDK (platform 36).

```bash
./gradlew assembleGithubDebug  # debug build ("Bedtime RW+ Debug", a separate app)
./gradlew test                 # unit tests (schedule, on/off rules, Messages from)
./gradlew assembleGithubRelease # release build (needs keystore.properties, see below)
scripts/install.sh --debug     # build + install the debug build over adb + pre-grant permissions
```

**Trying Messages from with fake messages:** in a debug build, Settings → About has a *Test
messages* card that posts a fake one-to-one or group message from this phone. With a computer and
adb: `scripts/test-notify.sh direct Mom "+65 8123 4567"` or `scripts/test-notify.sh group Family Mom`
(Windows: `scripts\test-notify.ps1` with the same arguments). These show as the app
"Test messages (debug)" in Messages from.

Release signing reads `keystore.properties` (not committed):

```properties
storeFile=/path/to/release.jks
storePassword=...
keyAlias=bedtimerwplus
keyPassword=...
```

Every release must be signed with the same key, or Android will refuse in-app updates.

**Publishing a release:** the *Release* GitHub Actions workflow builds, signs and publishes it,
with the key kept in the repository's secrets. Step-by-step setup (creating the key, adding the
secrets) and how to publish: [docs/RELEASING.md](docs/RELEASING.md). Every push is also checked by
the *CI* workflow (unit tests + debug APK).

## License

Free to use, change and share for any **noncommercial** purpose. Original app © Ivan Tymoshenko.

- Based on Bedtime Mode Reworked 1.4.2, which is under the [MIT license](LICENSE).
- *Only while charging* comes from the original's versions 1.5.0 to 1.5.3, under the
  [PolyForm Noncommercial License 1.0.0](LICENSE-PolyForm-Noncommercial.md). Because of it, the app as
  a whole can't be used commercially from version 1.5.1 on.

Required Notice: Copyright (c) 2026 Ivan Tymoshenko (https://github.com/IvanTymoshenko/bedtime-mode-reworked)
