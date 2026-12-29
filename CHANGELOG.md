# Changelog — Bedtime RW+

Bedtime RW+ is a fork of Bedtime Mode Reworked. Versions up to 1.4.2 are the original app's.

## 1.5.2
- When a hidden chat is removed before bedtime ends, the copy you get now has every message Android still had for it, with who wrote each one, instead of only the last message
- If the app puts that chat back itself later, the copy goes away, as long as the real one has all of its messages
- History and the diagnostic log say what made a hidden notification go, as far as the phone can tell: its app was opened (needs the "Usage access" permission), updated, or closed by force, or none of these. Android clears an app's notifications when it is updated or closed by force, hidden ones too. The log also has the last update of apps with notifications. Only app names and times, kept on the phone
- Debug builds: "Test what comes back" also tests a chat with several messages, and what the phone does with notifications their app refreshes while they are hidden

## 1.5.1
- Fixed: real notifications could be missing in the morning. Opening an app during bedtime (Gmail, for example) makes it withdraw all of its hidden notifications, and Android then can't bring them back. Bedtime RW+ took that as "already read" and gave you nothing for them. Now you get a copy of every one
- New "Always bring everything back" switch (Settings → What to hide), on by default. Turn it off if you don't want copies from apps you opened during bedtime. The "Usage access" permission is only needed when it's off
- Those copies now appear about 4 seconds after bedtime ends instead of 45, and show the newest message of a chat instead of the first one
- Several emails whose text Android hides from other apps (one-time codes and similar) are no longer taken for the same one, so each gets its own copy
- The same goes for alerts that repeat the same words, like a doorbell's "motion at your front door": each one gets its own copy, unless both arrived at the same moment
- Notices that are simply over (charging complete, a finished download or map update, anything from the clock app) no longer get a copy
- Notifications you tapped, swiped away or cleared yourself during bedtime don't get a copy either
- History shows for each withdrawn notification whether you got a copy and, if not, why
- New: "Only while charging" (in the schedule settings, off by default), from the original app's version 1.5. Bedtime starts when you plug in during your bedtime hours and runs until you unplug, even past wake-up time. Unplugging for less than 10 seconds doesn't count, and a night with the charger unplugged in between stays one night in History. It needs "Turn on automatically"
- Debug builds: "Test what comes back" (Settings → About) runs through these cases with test notifications and shows the result
- License: the charging feature is by Ivan Tymoshenko under the PolyForm Noncommercial License 1.0.0 (https://polyformproject.org/licenses/noncommercial/1.0.0), so from this version Bedtime RW+ is free for noncommercial use only. Required Notice: Copyright (c) 2026 Ivan Tymoshenko (https://github.com/IvanTymoshenko/bedtime-mode-reworked)

## 1.5.0
- New: "Messages from" (Settings → Sound, under Calls from). Messages from the people you pick still show in the notification shade during bedtime: Nobody, Starred contacts, Chosen contacts, All contacts, or Same as calls. Nobody until you pick, so updating changes nothing
- Works for your phone's default SMS app, WhatsApp, WhatsApp Business, Telegram (and Telegram X, Nekogram, Plus, Nagram, Cherrygram, OwlGram), Signal and Molly, each with its own switch, and any other app you add
- Group chats stay hidden, even when an allowed contact writes in them, unless you allow the group: pick it from the groups this phone has seen (name and chat ID only, kept on the phone) or type its name. For each group: "Everyone in this group" or "Only my allowed contacts"
- New "Allowed messages" choice in Settings → Sound: Silent, Vibrate or Sound (your notification sound, even while the phone is muted). Sound until you change it. Each person in Messages from → Chosen contacts can have their own Silent / Vibrate / Sound
- Apps that can still notify: choose Silent, Vibrate or Sound for each allowed app. Silent (as before) unless you change it. Only notifications that would normally make a sound do: not ongoing ones (music, downloads), not ones the app sends quietly, and not quiet updates
- Bedtime's Do Not Disturb rule asks Android (15 and later) to ignore the phone's own Do Not Disturb exceptions ("apps that can interrupt"), so the Silent / Vibrate / Sound choice decides. ColorOS doesn't follow this: there, an app on that list still makes its own sound or vibration, so take it off the list to keep it quiet. When an allowed app gets through Do Not Disturb, the diagnostic log says why, and it now also shows the phone's Do Not Disturb settings
- Turning bedtime off brings hidden notifications back almost at once (was about a second), and Do Not Disturb (the moon in the status bar) turns off as soon as they are back instead of 4 seconds later
- Morning copies of notifications an app removed during the night show that app's icon. On Android 13 and later they are shown as a one-message conversation, so the app's icon can take the place of the moon
- "Recent checks" shows what each messaging app reported for the last messages and why they were shown or hidden (no message text)
- Who wrote is read from the conversation data apps attach for Android, never from the message text, so it works in any language. If the sender or chat can't be identified, the message stays hidden
- This is now a separate app, "Bedtime RW+", that installs next to the original: its own Do Not Disturb rule ("Bedtime RW+"), Quick Settings tiles ("Bedtime RW+", "Grey RW+") and updates from its own GitHub page
- Debug builds: a "Test messages" card in Settings → About (with a "Sample morning copy" button), and scripts to post fake one-to-one and group messages

## 1.4.2
- Times follow your phone's 12/24-hour setting everywhere (time pickers, clock, status notice). Before, the picker was always 24-hour, so "9:30" could end up as 9:30 in the morning
- Changing your bedtime or wake-up time after "Turn off for tonight" keeps the pause instead of turning bedtime back on
- "Setup needed" is now the first thing on the main screen, so missing permissions are easy to spot
- Fixed: a message that arrived while you already had its app open during bedtime (e.g. Gmail) still came back as a copy in the morning

## 1.4.1
- Fixed: in the morning, messages you had already read during bedtime came back as copies, and some came back twice. Copies are now only made for notifications that were really lost
- New permission "Usage access" (asked once after updating, and in the first-run setup): lets the app see that you opened an app during bedtime, so what you read there doesn't come back. Only the time you opened each app is checked, on the phone; nothing is stored or sent
- Group summaries (e.g. Gmail's bundle header) and music player notifications no longer come back as copies

## 1.4.0
- New: "Calls from" (Settings → Sound) picks whose calls ring through on the FIRST call: Nobody, Starred contacts, Chosen contacts (pick people in the app, no permission needed) or All contacts. Works for phone calls and calling apps like WhatsApp (matched by name there). Starred and All contacts ask for access to your contacts; nothing leaves the phone
- "Repeat callers" is now its own switch, so you can let only chosen people through and keep spammers who call again and again out
- Fixed: repeat callers didn't get through for regular phone calls on ColorOS (only for apps like WhatsApp)
- Your current setup stays the same after updating: "Let calls through" on becomes Starred contacts + Repeat callers, off becomes Nobody

## 1.3.1
- Fixed: some apps (Telegram especially) remove a notification while it's hidden, so it never came back in the morning. Now the app shows its own copy of it (title and text, tap opens the app), so nothing from the night gets lost
- The app now follows your phone's auto-rotate setting instead of always rotating

## 1.3.0
- Fixed: a hidden notification could stay hidden after bedtime ended. The app now checks that everything really came back and tries again (up to 3 times) for anything missing, also after the app was restarted in the meantime
- History: tap a night to see what didn't come back (usually things the app removed itself, e.g. messages you read on another device)
- Repeat calls now really get through: with "Let calls through" on, if the same person calls twice within 20 minutes (phone, WhatsApp, Telegram, Signal or any app that shows a call), the second call rings with your ringtone and shows the call screen, even on a locked phone. Before, this only worked for phone calls, and ColorOS often blocked even those. Hidden notifications stay hidden
- New optional "Grey screen" Quick Settings tile (Settings → Black & white screen → Add): black & white anytime, even without bedtime, without muting or hiding anything. Off unless you add it
- Black & white without "Mute sounds" no longer turns on Do Not Disturb, and switching Do Not Disturb off in Quick Settings no longer turns the grey screen off
- New: Settings → About → "Save diagnostic log" saves a .txt file (phone model, settings and the last two weeks of what the app did; times and app names only, no message text) to send with bug reports. No extra permissions
- The Fancy look's title now says "Bedtime RW"
- "Buy me a coffee" in Settings → About, if you'd like to support the app
- Code cleanup and automated tests for the schedule logic (no change in behaviour)

## 1.2.0
- New: "End when an alarm rings" (under Schedule). Bedtime turns off the moment any alarm starts ringing, however it was turned on. Handy if you wake up at different times: set the wake-up time to the latest you'd get up, and your alarm ends it earlier. Off by default
- The setting shows your next alarm, so you can see when bedtime will end
- Works with any clock app, including ColorOS Clock. No extra permissions
- Updates now show as a pop-up when you open the app (instead of a card on the main screen). Tap "Later" to stay on your version; the pop-up and the "update available" notification then remind you once a week
- Settings → About shows an "Update to …" button while an update is waiting
- Fixed: after "Turn off for tonight", the app and the Quick Settings tile showed the next bedtime as tomorrow morning's wake-up time instead of tomorrow evening's bedtime

## 1.1.3
- New: black & white screen during bedtime (Android 15+). Choose separately for scheduled bedtime and for turning it on by hand (Settings → Black & white screen). No extra permissions needed
- Fixed: on unfolded foldables, Settings in the Fancy look couldn't scroll to the bottom of the left column

## 1.1.2
- "Check for updates" (Settings → About) now opens a pop-up: update right there, or see that you're up to date

## 1.1.1
- The "Bedtime is on" notification no longer shows how many notifications are hidden (turn on "Show how many are hidden" in Settings if you want it)
- New option to turn off the "Bedtime is on" notification completely
- Settings are grouped (Look, Schedule, Sound, What to hide, "Bedtime is on" notice, Permissions, About) with simpler wording
- Tap anywhere on a setting to switch it, not just the switch
- Unfolded foldables (and other wide screens) now use two columns even when held upright

## 1.1.0
- New "Fancy" look: a 24-hour dial you drag to set bedtime and wake-up, with everything in big rounded tiles
- Pick one of 8 colours for the Fancy look (Blue, Amber, Coral, Rose, Green, Teal, Lime, Silver)
- Switch between Fancy and Classic anytime ("Fancy look" at the top of Classic, Settings → Look in Fancy)
- History shows the last 3 nights, with "Show all" for the full list
- Tap a night in History to see how many notifications each app had

## 1.0.1
- "Check for updates" now contacts GitHub once per tap and shows which version you have

## 1.0.0
- Hides all notifications at bedtime and brings them back to the shade when it ends
- Keeps the phone silent with its own Do Not Disturb rule (alarms still ring)
- Schedule with start/end time and days
- Quick Settings tile to turn bedtime on/off anytime
- "Bedtime is on" notification with a Turn off button
- History of what was hidden each night
- Allowed apps
- Option to hide or show system notifications
- Own log of everything hidden (7 days), viewable in the app
- Step-by-step setup
- In-app updates
