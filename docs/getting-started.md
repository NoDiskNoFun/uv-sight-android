# Nocked and Anchored: getting started

Anchored is the small box on your bow sight. Nocked is the app on your phone. Together they count your shots, show the angle and the cant of the bow, light the pin when it gets dark, and keep a diary of your training. This guide takes you from the box in your hand to your first scored end. It assumes nothing: no computer, no technical words. Where a word in the app matters, it is written *like this*, exactly as it appears on the screen.

## What you need

- The Anchored sight, mounted on your bow, with a charged battery. It charges through the USB-C socket with any phone charger; a full charge takes about two hours. The small light near the socket shows charging.
- An Android phone (Android 8 or newer) with Bluetooth. iPhones are not supported.
- The Nocked app. Open this link on the phone and tap **nocked.apk**: <https://github.com/NoDiskNoFun/uv-sight-android/releases/latest>. Then open the downloaded file and allow the installation when Android asks; this needs the one-time permission "install unknown apps" for the app you opened the file with, usually your browser or files app. Later updates come through the app itself, see "Updates" below.

## 1. Wake the sight

The sight sleeps while the bow lies still, to save its battery. **Pick up the bow and move it**; the sight wakes within a second and stays awake while the bow moves, and for five minutes after. Whenever the app says it cannot find the sight, this is the first thing to check: the bow was lying still.

## 2. Open the app and choose your sight

Open Nocked. On the first start it asks for **Bluetooth** (and on newer phones "Nearby devices"); allow it, the app cannot find the sight without it. Android 13 and newer also ask about **notifications**; allowing them lets the app tell you about the session while the phone is in your pocket. You can say no, the app works without them.

Then a window called **Connect a sight** opens. It lists every Anchored sight in range that is awake, with its name and battery. If the list stays empty, move your bow. **Tap your sight.** From now on the app connects to this sight and no other, even when club mates' sights are in the same room. (If you ever change your mind: *Settings → Sights → Connect a new sight*.)

## 3. Name it and say which bow it is on

Once the app has talked to the sight for the first time, a window called **A new sight** appears. Two things:

- **Name of this sight**: anything you like, for example the bow's name. It helps when you have more than one sight.
- **Bow**: *Compound*, *Recurve*, *Barebow* or *Traditional* (hunting bow, longbow). Pick the one you shoot. The app then sets the sight up for that bow: how much cant counts as cant, whether the pin blinks when you cant, and for bows without a sight it switches the light off. Every one of these can be changed later under *Settings*, so a wrong choice costs nothing.

Tap **Done**. The status screen now shows the sight: battery, light, cant, last shot.

## 4. Calibrate the cant once

The sight has to learn how it sits on your bow. This takes a minute and is done once:

1. Go to *Settings → Cant and aiming range → Calibration* and tap **Calibrate**.
2. **Step 1:** put the bow in a stand or hold it very still, level it (the bubble in your sight, or just by eye), and aim straight ahead. Tap **Measure** and keep the bow still until the app says so.
3. **Step 2:** keep the bow level but aim clearly upwards, arrow tip up, at least 20 degrees, like shooting at a far target. Tap **Measure** again, keep still.
4. Tap **Done**.

Check it later during shooting: with the bubble centred, the cant reading on the status screen should stay near 0°.

## 5. Shoot

Nothing to start: the first shot starts a session by itself, and the sight counts every shot. After each end, the app asks you for the scores. The **Scoring** card on the *Training* tab is a keypad: tap the arrows in any order (**X**, **10**, **9** … **M** for a miss), then **Save**. If you prefer, **Score from photo** photographs the face and marks the arrows for you once the app has learned to recognise them (see the end of this guide).

Two things worth knowing:

- **Distance**: set the distance on the Training tab before the first end if the app did not recognise it: − and + walk the usual distances (5, 10, 15, 18, 20, 25, 30 m and the tens above), a tap on the number lets you type any other. The app remembers the last distance for each sight, so a new session starts with the distance you usually shoot with that bow, 18 m on one sight and 50 m on another, say. The sight remembers the aiming angle per distance and warns with a double or triple blink when the angle does not fit the distance, so an arrow does not fly over the target.
- **Hints**: under the last end the app says what the numbers show, for example a group sitting left, an unsteady hold, a canted bow. Always compared with your own earlier ends, never with anybody else.

A session ends by itself after an hour without a shot, or with **End session** on the Training tab.

## 6. What the light does

With a compound or recurve sight, the pin's UV light comes on by itself when it is dark and a session is running (that is, after the first shot, or after **Start session now**). It blinks when you cant the bow, faster the more you cant; one double blink or triple blink while aiming means the aiming angle is too low or too high for the distance you set. *Settings → LED* changes all of this; *On* lights it all the time, *Off* never.

## 7. Afterwards: the history

The *History* tab lists every session with its ends, average and X count, and shows your progress over time. Everything stays on your phone; the sight keeps a copy of the sessions, so the app can pick them up again after a phone change. **Backup** on the History tab saves everything to a file, **CSV** exports it for a spreadsheet.

## Everyday things

- **Battery**: the status screen shows it. The sight warns when it gets low. Charging through USB-C; the sight stays awake and connected while it charges. On the charger the ring shows a charging display with the time left instead of a percentage. About ten minutes after the charger has finished, the app shows **Fully charged** and notifies you; the sight has then measured what "full" means for its battery, so the percentage starts at 100 % when you unplug.
- **Battery health**: the *Status* tab also shows the charge cycles and, after three charges from below 60 %, the battery's health: its capacity compared with the first measurements. It is a trend with a tolerance of about a tenth, not a laboratory value. After fitting a new battery, send `bat reset` from the console so the values start over.
- **The sight learns your shots**: during your first session it notes how strong your shots are and how strong everything else is (nocking, setting the bow down), by comparing with the arrows you score per end, misses entered as M. After 36 shots from at least 6 ends it sets its shot threshold between the two (firmware 7.10; older firmware waits for the end of a session with 8 ends or more); *Settings → Shot detection and sessions* shows the result. If it later counts a different number of shots than you score in several ends, the app offers to calibrate again.
- **Not connected**: move the bow and tap **Connect** on the *Status* tab. The app also reconnects on its own when you save scores.
- **Disconnecting**: **Disconnect** at the bottom of the *Status* tab ends the connection, for example to let another phone connect. The app then stays disconnected until you tap **Reconnect**. If the app knows more than one sight, it goes back to the start of the *Status* tab instead, where you choose the sight and tap **Connect**.
- **Phone in the pocket**: with the session notification allowed, the connection stays alive and the notification shows the running end.
- **A second sight, or a club mate's**: *Settings → Sights → Connect a new sight*. The app never connects to a sight it has not been introduced to.
- **Your sight is locked to your phone**: after the first setup the app locks the sight so that it answers only to this phone. The app works the password out from this phone and the sight each time it connects; you never see or type it, and it can always open its own sight again. *Settings → Mode → On this sight → Remove the lock* undoes it, for example to hand the sight to someone else. If a sight is ever locked to a phone that no longer has the password, connect the sight to the phone with a USB-C cable and tap *Remove the lock over USB*; a factory reset of the sight also removes the lock (*Settings → App and firmware → Factory reset*).
- **Sharing a sight in the club**: *Settings → Mode* lets several archers use one sight with their own names and lets a trainer see everyone; see the project page for that.

## Updates

The project publishes every new build of the app and of the sight's firmware on GitHub. The app looks there once a day while it is open (*Check now* under *Settings → App and firmware* looks right away; with *Expert settings* on, *Check daily* switches the daily look off) and shows a notification when something newer exists. Nothing installs by itself.

- **App**: under *Settings → App and firmware* a line "Nocked … is available" appears with an **Update** button. It downloads the new version and opens Android's installer; the app keeps all its data. The first time, Android asks you to allow Nocked to install apps: switch that on and tap **Update** again.
- **Firmware** (the program on the sight): the line "Firmware … is available for the sight" has an **Update** button too; it shows while the sight is connected over Bluetooth. Tap it and a window guides you through six steps: the app downloads the firmware, you plug a USB-C cable into the sight and into the phone (the phone powers the sight and acts as the computer), the app switches the sight to update mode, Android asks once whether Nocked may use the USB drive of the sight (allow it), the app copies the firmware, and the sight restarts and connects again. The cable must carry data; some cheap cables only charge. A phone without USB OTG cannot do this; use a club mate's phone with the app then.

## Scoring from photos and the arrow detector

**Score from photo** on the Training tab photographs the face. The app looks for the face by its colours and marks it for you (the classical face finder, on by default under *Settings → Photo scoring*); **Face** on the arrow step leads back to check it, and you can drag every point. If it finds nothing, or you switched it off, you mark the centre of the face and four points on the edge of the blue ring yourself (on a 40 cm spot face each of the three spots in turn, top to bottom, with **Next spot** between them). Then you mark the arrows where they enter the face; the app reads the rings, on a spot face from the spot the arrow sits in. A spot shows the rings 10 to 6; outside the blue is a miss. With a compound (the bow type set on the sight) the indoor rule applies on spots: only the small inner ring scores 10, the rest of the 10 zone scores 9. Once enough photos have been collected (*Settings → Photo scoring → Collect training data*), a model can be trained on a computer that finds the arrows on its own and checks the face the classical finder found; the app then proposes the marks, and you only check them. Ready-made models can be downloaded under *Settings → Photo scoring → Models from GitHub*: *Fast*, *Medium* or *Strong*, the larger the more exact and the slower. That part is described on the project page under "Detection models".

## Using the app without a sight

The app also works without a sight: *Settings → App and firmware → Use the app → Without sight*. On the Training tab you tap **Start session**, then type the scores of each end, or use **Score from photo**, and tap **Save end**. The app keeps the session itself: it runs from **Start session** until you tap **End session**. History, the play mode and the hints that come from where the arrows sit work as described above. Choose your bow under *Settings → Bow*, because without a sight the app cannot know it. What only a sight measures is left out: the shot count, the aiming angle, cant and hold.

## If something does not work

| What you see | What to do |
|---|---|
| The sight is not in the list of *Connect a sight* | Move the bow, wait two seconds, look again. Check that Bluetooth is on and the app has the Bluetooth permission (Android settings → Apps → Nocked → Permissions). |
| *Connected. Waiting for data from the sight…* for a long time | Move the bow once; if nothing changes, tap *Connect* again. |
| The cant reading is far from 0° with a level bow | Calibrate again (section 4). |
| The sight ended the session by itself and was gone for a moment | It restarted. When it connects again, the app shows what happened and offers *Share report*: send it to the developer (any messenger or mail). The session up to the restart is saved. |
| Shots are not counted, or bumps are counted | *Settings → Shot detection and sessions → Calibrate the shot threshold automatically → Calibrate again*, then shoot 36 arrows and score every end with all its arrows. The sight sets the threshold as soon as they are in. Do this after moving the sight on the bow, too. By hand: lower the shot threshold if the sight misses shots, raise it if it counts bumps. |
| The light does not come on | It only lights when it is dark **and** a session is running. Set *LED* to *On* in the settings to test it. For a barebow or traditional bow it is off on purpose. |
| The app lost its settings after an update | The debug version of the app and the signed version cannot be installed over each other. Install the signed APK once by hand; later versions update over it. |

Enjoy your training.
