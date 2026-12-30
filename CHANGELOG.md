# Changelog

## 0.30.0
- **Home screen widgets**: six of them. Today (one line of advice with steps, sleep, energy and exercise), Goals (three rings), Steps this week, Water, Quick start (walk, breathe, desk break) and Watch (battery and sync). Add them in Settings → Home screen widgets, or by holding your home screen. Heart rate, stress and blood oxygen stay off, because others can see your home screen
- **Water**: tap + when you finish a bottle or glass, on Today or on the widget. You choose the size and your daily target, and see your day, week and month
- **Drink reminder** says how far you are and when you’re behind, and stays quiet once you reach your target. Don’t track water? Then it stays the simple reminder it was

## 0.29.1
- **Weekly review on Monday** now says “Last week”, and its tip is for “This week”. It still said “Next week” from the night before

## 0.29.0
- **Your numbers first on Today**: the advice and the weekly review no longer fill the top of the screen. They are one line each under your first card, and a tap opens the reasons. Only a reading you should look at right away, like low blood oxygen, still comes first
- **Honest morning advice**: “Good day to train hard” now needs a measured night of sleep. Without one you get a normal day and the reason, and every “Normal day” says why
- **Routes survive more**: recording goes on after the app restarts, after a pause where the watch lost contact, and on hikes longer than 4 hours. When part of a route is missing or can’t be saved, you hear why
- **Workouts started from the phone** end by themselves when the watch stops answering for 10 minutes and you’re no longer moving
- **Tapping a message during a workout or breathing exercise** no longer throws it away. The page opens when you’re done
- **Weekly review**: still comes when your phone was off on Sunday evening
- **Sync**: one where the watch gives no answer no longer counts as done
- **Weekly backup**: choosing a new folder that doesn’t work keeps the old one. Settings also says when “Manual only” sync holds up the backup or the morning advice

## 0.28.0
- **Morning advice**: one clear answer on Today, your phone and your watch: a good day to train hard, a normal day, or take it easy, with the reasons. It compares last night’s resting heart rate, HRV and sleep and yesterday’s training with your own normal. It needs a few nights with the watch on, and says so when it can’t tell. It’s an indication, not medical advice
- **Weekly review**: on Sunday evening you get your week in a few lines and one tip for the next. You choose the time of both messages, or turn them off, in Settings
- **Routes keep recording**: while you’re still moving, the phone goes on even when the watch goes quiet. You see “Recording your route” in the app, get a message when it’s saved, and hear why when it isn’t
- **Sleep**: asked from the watch the way that worked in the first versions
- **Weekly backup**: choose a folder once and WristLink saves your health data there every week. It keeps the last 4
- **Weekly exercise goal**: now yours to set, from 30 to 450 minutes
- **Back where you were**: going back or switching tabs keeps your place on the page
- **Advice first**: measurement pages start with what to do, and what the number means is one tap away. A walk starts with the map
- **Looks**: the same cards everywhere, a readable “Start workout” button in dark mode, chart hours in the right place, and Today appears all at once
- **Breathing exercises** ask before they stop, and keep what you did

## 0.27.0
- **Bluetooth off and on**: WristLink connects to your watch again by itself, instead of staying on “connecting” until you restarted the app. It also starts over when a connection gets stuck halfway
- **Workouts count once**: a guided workout that your watch recorded too is one workout now, with the watch’s heart rate. The minutes used to count double
- **Runs and bike rides are no longer treated as walks**: a run gets running calories (about double), a ride gets calories from your heart rate, and only walks get a walk score and count for your cardio fitness. Your earlier runs and rides are corrected too
- **Energy drops more slowly**, so an ordinary day ends around a third to a half. The last week is worked out again at the next sync
- **Calmer stress message**: only after two high readings in a row (60 or more) while you’re sitting still, not during or just after a workout, and at most every 4 hours
- **One answer per page**: moderate effort now means the same heart rate everywhere, and the advice for heart rate and HRV no longer contradicts itself
- **GPS stops by itself** when the watch’s “workout ended” gets lost, instead of running for up to 4 hours. Your route is also saved every 2 minutes along the way
- **Health data backup**: Settings → Health saves all your data to a file, and puts it back on a new phone. Restoring only adds what’s missing
- **Private texts stay out of the log**: messages, callers, reminders, quick replies and music titles are no longer in it. It still holds your health readings, so be careful who you share it with. Older saved logs are unchanged
- Pages no longer reload dozens of times during a sync, and the watch gets the new time when the clocks change or you travel
- Fixed: possible crashes when Bluetooth permission is taken away or the phone is full, and an update that stayed on “Installing…”

## 0.26.0
- **Every measurement explains itself**: what the number means and what’s normal, why it looks like this, and what you can do. This goes for heart rate, stress, blood oxygen, HRV, breathing, energy, noise and steps
- **Why was my heart rate high?** WristLink looks at what was going on at that moment: a workout, walking around, stress, or no clear reason, and then names the usual causes. You can look back at earlier days too
- **Today warns you** when your heart rate was 100 or higher in the last two hours while you were hardly moving, with what to do
- **Workouts end with “Next time”**: the one change that helps you most. Pace, heart rate, cardio load and zones now say what they mean and how to use them

## 0.25.1
- **Fixed: no notification for a new version**. The background check stopped with an error every time, because WristLink was missing a permission to see whether there is internet
- New in 0.25: what to do now on Today, a plan to improve your cardio fitness, advice on every measurement page, and a setting for update notifications

## 0.25.0
- **What to do now**: Today starts with at most three things worth doing, based on your readings: how much exercise is left this week, when to take it easy, when your stress usually peaks
- **Cardio fitness with a plan**: tap “How to improve it” to see what’s average for your age, how far you are from it, your next step with the heart rate to aim for, and what your walks, tennis or other workouts of the last 4 weeks did for it
- **What to do with this**: every measurement page now starts with advice. The long list of numbers is folded away until you want it
- **Fitness levels corrected**: the names sat one step too high compared with the study they come from. The number itself stays the same for men; for women the first rough estimate uses its own formula and comes out a little lower
- **You hear about updates sooner**: WristLink checks for a new version every few hours instead of twice a day. Settings → Updates lets you choose between an Android notification and only a message in the app

## 0.24.0
- **Faster sync**: WristLink waited almost a second after each of the 12 kinds of data for answers that never came. That wait is gone, which was most of the 15 seconds a sync took
- **Real background sync**: it now also runs while your phone is asleep, at the interval you choose in Settings (every 3 hours is a new choice). Opening the app only syncs when the last sync is older than that
- **Exercise page split in two**: the Exercise page is now only for things to do. Tap the minutes card at the top to see what you did: minutes per day, the workouts behind them and what each one counted for, your cardio fitness, and earlier months
- **Calmer walk page**: each walk is split into Overview, Pace and Heart rate instead of one long page
- During quiet hours, heart-rate and blood-oxygen alerts stay on the phone and don’t buzz the watch

## 0.23.0
- **The right icon on the watch**: WristLink now knows which app every picture on your watch belongs to. Messages, Gmail, Calendar, Instagram, Telegram, Discord, YouTube, TikTok, Netflix and more show their own icon, and every other app shows the Messages speech bubble instead of WhatsApp’s
- **Heart-rate breakdown like on the watch**: the walk page shows the share of the workout in each zone in the watch’s colours and names (warm-up, fat burning, aerobic, anaerobic, extreme), and below that how long you spent at every 5 beats
- **Energy**: a new card on Today with your energy level from 0 to 100, worked out by WristLink. Calm sleep charges it; being up, effort and stress use it. Tap it for the day, week and month. You get a message when it runs low
- **Stress alerts that fit you**: a fixed limit of 80 is too high for many people, so the alert never went off. It now compares with your own last 14 days and suggests a minute of calm breathing; tapping it starts the exercise. It’s on by default and stays quiet during quiet hours
- **Health alerts on the watch**: they were sent at the very end of a sync, when the watch is probably still busy and doesn’t show them. They now wait a few seconds first
- The log now also shows how the watch’s own heart-rate, stress and blood-oxygen alerts are set

## 0.22.0
- **Intensity minutes**: the weekly goal now counts the minutes that work your heart, like Garmin and Fitbit do. Brisk minutes count once, hard ones twice. Easy strolling doesn’t count anymore
- **Cardio load**: each walk gets a number for how much it asked of your heart and lungs, and the Exercise page shows this week’s load compared with your usual week
- **Cardio fitness**: a VO2 max estimate on the Exercise page, rated for your age and sex. At first a rough one from your resting heart rate; once you’ve done two brisk walks with the watch and phone GPS, it comes from those, with a trend
- **Gaps in the route**: where the phone had no GPS fix, the route is dashed, so you can see where it cut straight across

## 0.21.2
- **In short**: each walk now starts with a few plain sentences: how brisk it was, what your heart rate says, your speed compared with brisk walking, how it compares with your previous walk, and your minutes that week
- **Fixed the log import**: it read the time at the start of each next line as data, which gave a wrong step rhythm and a heart rate of 32. Import the same text again to replace the walk
- Heart-rate zones have clearer names: warm-up, easy, aerobic, threshold, maximum

## 0.21.1
- **Bring back older watch workouts**: Settings → Advanced → Log can import watch workouts from a saved or copied log, for workouts the watch sent before WristLink could read them

## 0.21.0
- **WristLink works out your walk itself**: from the watch it only takes what it measures (heart rate and step rhythm every 5 seconds, and your steps), and from your phone’s GPS the route, distance and speed. Everything else is calculated in the app
- **More on the walk page**: a walk score out of 100 (length, how brisk, kept moving), time per kilometre, moving time, pace while moving, step length, speed through the walk, heart rate with zones, and your step rhythm
- **Your details**: Settings → Your details holds your birth year, weight and sex for calories and heart-rate zones. They stay on the phone
- **Zoom the route**: pinch or double-tap the route to zoom in; with streets on it loads a sharper map as you zoom
- Walks you record from now on keep the time of each GPS point, which the splits, speed and score need. Walks saved before this only show distance and time

## 0.20.0
- **Tap a walk to see it**: the route big, with distance, time, average pace, steps, calories and heart rate (with a heart-rate line through the walk) when the watch recorded it too
- **Street map, if you want it**: “Show streets” under the route puts it on an OpenStreetMap map with street names. It’s off until you turn it on, because the map pictures come from OpenStreetMap, which then knows the area of your walk
- **Share**: the share button sends a picture of the route with the numbers to any app
- **Tidier Exercise page**: Done recently shows the newest three, with “See all” for the rest, grouped by month. A walk recorded by both your phone and your watch is one entry, no longer two
- **Walks count toward your weekly exercise**: walks and workouts on the watch now count toward the weekly minutes (a walk recorded twice counts once)

## 0.19.2
- **Watch workouts are read now**: walks did come through from the watch, but in a layout WristLink couldn’t read yet, so they were skipped. From your next walk on, steps, time, calories, distance and heart rate show under Exercise → Done recently. The route from the phone’s GPS was saved as before, under Outdoor walks
- **GPS stays connected on the watch**: about a minute into a walk the watch said GPS was lost. When the phone found its GPS position, WristLink sent the watch 0 m, so the distance went backwards. The phone’s distance now carries on from where the watch was, and never goes down

## 0.19.1
- **Test: workouts and sleep from the watch**: the watch has never handed over a recorded workout or a night’s sleep, though it did record your walks. WristLink now asks for both the same way as for steps and heart rate, and if that still gives nothing, once more the old way. The log says which way brought records ("type 04 with flag 1: 1 record(s)"). Walks still stored on the watch should show up under Exercise → Done recently

## 0.19.0
- **Update notification**: every few hours WristLink quietly checks GitHub, and when a new version is out you get one notification per version. Tap it to go straight to Settings → Updates. The Updates channel can be switched off in Android's notification settings
- **Update pop-up**: when you open WristLink and a new version is waiting, a pop-up offers Update now or Later. Later keeps it quiet until the next version; the Today banner and the Settings card stay

## 0.18.0
- **Updates from inside the app**: Settings → Updates checks GitHub for a new WristLink, downloads it, lets Android install it over this version and then deletes the download, so nothing piles up in Downloads. The first time, Android asks once to allow installs from WristLink. When a new version is out, a banner on Today takes you there
- **Finds your watch by name**: WristLink now looks for the paired AR-01 watch by its name and remembers it on this phone, instead of using an address written into the app. Nothing changes for you; if no AR-01 is paired, the log says so

## 0.17.5
- **Brighter colours** on all tiles and cards. They stay dark enough that the big numbers and titles are clearly readable (at least 3:1 against white, the minimum for large text); the darker end of each tile is as deep as in 0.17.4
- **Exercise: text no longer cut off**: workout and breathing cards now grow with their text, so the "4 min · 6 exercises" line shows in full with a large font
- **Exercise: Done recently**: right under This week, a list of the last 15 things you finished, newest first: workouts and breathing sessions in WristLink and workouts your watch recorded (with time, distance, steps, calories and heart rate). It replaces the separate From the watch list

## 0.17.4
- **Easier to read tiles**: every coloured tile and card (Today, measurement pages, Watch, Exercise, workout and breathing players) now uses deeper colours, so the white text passes the normal readability contrast of 4.5:1. Stress, noise, breathing and HRV were the hardest to read before. The small captions are now fully white too, and the little boxes behind text on a tile darken instead of lighten
- **Colours mean one thing**: the Watch card is now the app’s own blue and the Exercise tile is pink, so neither looks like the sleep colour any more. Rows on the Watch and Settings tabs have plain grey icons instead of coloured circles; only rows about one measurement (step goal, move reminder, health alerts) keep that measurement’s colour. The low heart rate alert is now heart-coloured instead of sleep-coloured

## 0.17.3
- Watch tab: the line under the watch now shows today's steps and your latest heart rate from the last sync, with the time it was updated. The AR-01 never answers the live steps/heart rate request, so that line used to show nothing. Battery level, charging and battery saver are still live
- Log: the watch's "2000 more steps" signal is no longer called a memory-full warning, the battery % in the status line is no longer marked as a guess, and charger connected/removed now show by name

## 0.17.2
- Watch setup: sex, units, 12/24 h clock and wrist are now one line each that switches every time you tap it. The pairs of buttons looked like switches, so tapping the lit one changed nothing (0.17.1 didn't fix this)

## 0.17.1
- Watch setup: the switches and choices (male/female, units, 12/24 h, wrist, do not disturb, bedtime, dim at night, quick replies, weather) now change straight away when you tap them. The choice was saved, but the screen didn't show it

## 0.17.0
Everything below uses the watch maker's own message formats, found in their published code and in recordings of the official app. None of it has been tried on your watch yet.
- **Calls the standard way**: an incoming call shows on the watch's own call screen with the caller's name and number. You can **answer or reject it on the watch**, and the watch **stops ringing as soon as you pick up or the call ends on the phone**
- **Quick replies**: pick a short reply on the watch to answer a message; WristLink sends it through that app's own reply box. Edit the list in Watch → Watch setup
- **Workouts from the watch**: the workouts the watch records (duration, distance, steps, calories, heart rate) now come in with the health sync and show under Exercise → From the watch. They also count towards your weekly minutes
- **Start a workout on the watch from the phone**: Exercise → Start a workout on the watch. You see time, heart rate and steps live; outdoor sports also record a phone GPS route
- **Live heart rate and steps** and the **exact battery level** on the Watch tab
- **Find watch**: makes the watch ring from the Watch tab. Stopping Find phone on the phone now also closes it on the watch
- **Camera remote**: press the shutter on the watch to take a photo with the phone (photos go to Pictures/WristLink)
- **Watch → Watch setup**: your profile (height, weight, sex, birthday) so the watch calculates calories and distance correctly; sleep, calorie, distance and active-minute goals; km or miles, 12 or 24 h, left or right wrist; a do not disturb schedule; your bedtime window; screen brightness with dimming at night; which sports the watch shows and in what order. Your step goal from Settings now goes to the watch too
- **Event reminders**: add and delete reminders that pop up on the watch (Watch → Event reminders)
- **Weather on the watch** (off until you switch it on in Watch setup): uses your approximate location with the free Open-Meteo weather service, once an hour while the watch is connected
- The watch's week now starts on Monday

## 0.16.0
- **Outdoor walks start straight away**: when the watch asks for phone GPS after you pick outdoor, WristLink now answers “OK” at once, the way the watch maker's own apps do. Before, it answered with a code that means “failed”, so the watch kept trying to connect GPS
- **Phone GPS route**: during an outdoor workout started on the watch, the phone records your route and sends its distance to the watch. When the workout ends, the walk is saved with its route and shows under Exercise → Outdoor walks. The route stays on your phone
- **Settings → Phone GPS for outdoor workouts**: allow location there and choose “Allow all the time”, because WristLink records in the background. Without it, the watch simply uses its own distance
- **Pause, resume and end are answered**: the watch gets an “OK” to each, and paused time isn't counted in the route

## 0.15.1
- **The real cause of the Find phone problem**: WristLink was listening to the wrong signal. The one it treated as Find phone is the watch saying "the screen brightness changed", which it sends on every button press and when battery saver switches. Find phone in the watch menu sends its own start and stop signals, and WristLink now listens to those. Your button presses and battery saver holds never ring the phone any more, and Find phone from the watch rings again and stops when you stop it on the watch
- **Button shortcut instead of the Watch button choice**: the Settings → Watch button choice from 0.15.0 is gone, because a button press doesn't send anything the phone can act on. In its place, Settings → Button shortcut sets the watch's own shortcut: off, workouts, camera remote or do not disturb. The watch decides which press opens it, so try it after saving. A line under it shows whether the watch answered

## 0.15.0
- **The watch button no longer rings your phone**: a short press now just takes the watch back to the watch face, as it did with VeryFit. In Settings → Watch button you choose what a press does on the phone: nothing (the default), Find phone, or play/pause music. The watch sends the same signal for its Find phone menu item, so that only rings when you pick Find phone. Holding the button for battery saver never triggers anything, and a press always stops a ringing phone
- **Sleep message only blames VeryFit when it's true**: a night without sleep mentions VeryFit only if WristLink saw VeryFit using the watch in the last 3 days. The VeryFit card and notification also say it *can* grab data first, instead of that it always does
- **A log that keeps more of the day**: the music position update every 10 seconds is no longer written to the log (song changes still are), so events like a workout stay in the log for many hours

## 0.14.9
- **Alert when VeryFit grabs the watch**: when WristLink sees VeryFit talking to the watch, your phone shows a notification (at most once an hour) with two buttons: **Stop VeryFit** opens VeryFit's page where you tap Force stop, and **Uninstall** removes it after Android asks you to confirm. Android doesn't let one app switch off another by itself, so that one tap is still yours
- **Same buttons on the Watch tab**: the VeryFit card there now has Stop VeryFit and Uninstall buttons

## 0.14.8
- **Fix for the watch's “memory full” warning**: WristLink only ever fetched today's health data, so older days stayed stored on the watch until it filled up. It now fetches those older days one by one, the way VeryFit does, until the watch says none are left. The first sync after installing can take a few minutes; older days also show up in WristLink's history
- **Memory-full warning starts a sync**: when the watch says its memory is full, WristLink starts a health sync straight away

## 0.14.7
- **Battery saver no longer rings your phone**: holding the watch button to switch battery saver on or off also sends the Find phone signal. WristLink now waits 2.5 seconds before ringing and drops the ring when battery saver changes. A real Find phone therefore starts ringing 2.5 seconds later than before
- **Memory-full warning in the log**: the watch's “memory full” warning now shows up in the log by name. Clearing the watch's memory still needs VeryFit for now

## 0.14.6
- **Clean-up**: the same as 0.14.5, without the watch microphone experiments (the watch only opens its microphone for real phone calls, so voice replies aren’t possible). Installs over any test version

## 0.14.5
- **Outdoor workouts start straight away**: when the watch asks for phone GPS at the start of an outdoor walk, WristLink now answers "no phone GPS" at once, so the watch records the walk itself instead of trying and failing for almost a minute
- **No more Find phone when you end a workout**: holding the watch button to stop a workout also sends the Find phone signal. WristLink now ignores it during a workout and for a minute afterwards
- **Find phone shows on screen**: while the phone rings, it turns the screen on and shows a big Stop button, also on the lock screen

## 0.14.4
- **Watch pages and watch face confirm the change**: after Save or picking a face you now see "Sending to the watch…" and then "saved on the watch ✓" (or a warning) once the watch confirms it
- **Watch face list marks the face in use**: the current face is in the list with its button filled, and the list stays in alphabetical order
- **Detect cycling explains itself**: this watch won't keep cycling detection on, even though it accepts the command (VeryFit sends exactly the same one). WristLink now says that instead of "try again"
- **Alarms can ring once**: new Once / Weekdays / Every day choices, and a new alarm starts as Once
- **Sleep chips**: Deep and REM show the time on top and the percentage next to the name, so nothing is cut off
- **Blood oxygen**: "Readings below 90%: 1" instead of "1 readings"

## 0.14.3
- **Find the muting switch**: WristLink re-reads the watch's switches after a setting changes on the watch, and Advanced has a Switches button
- **Status button no longer triggers the VeryFit warning**

## 0.14.2
- **Watch alerts check**: the log compares the watch's switches with 28 Nov, when alerts still buzzed
- **Fewer false VeryFit warnings**: a late answer from the watch no longer counts as another app

## 0.14.1
- **Tap the day chart**: on a measurement's day view, tap anywhere on the line to see that hour's average and range. The hour you picked is highlighted, and tapping it again clears it
- **Find phone from the watch**: the phone now turns the alarm volume up to at least 80 % while ringing (and back afterwards), ignores a repeated press from the watch, and writes each step to the log, so the log shows what went wrong if it still stays silent
- **Exercise tile** at half width now reads "Exercise · This week" instead of a cut-off title

## 0.14.0
- **Arrange the Today tab**: tap the pencil to move cards, switch each between half and full width, or hide it. Reset layout puts everything back
- **Clearer tiles**: each tile now says whether the big number is the latest reading (with its time) or today's average, with the day's range underneath
- **Noise fixed**: 0.12 and 0.13 read the date from the wrong place in the watch's noise data and stored nothing. Noise readings now come through
- **Watch settings confirm**: after you flip raise to wake or workout detection, WristLink reads the setting back and says whether the watch saved it, kept its old setting or didn't answer

## 0.13.0
- **Health monitoring on the watch**: switch all-day heart rate, stress reminders and blood oxygen on or off, with your own high/low heart rate and low oxygen alert levels
- **Watch pages**: choose which pages you swipe through on the watch and in what order
- **Watch face**: switch between the faces installed on the watch
- **Watch language**: set the watch's language (or keep it the same as WristLink)
- **Detect cycling** next to walk and run detection

## 0.12.0
- **Noise**: the watch's ambient sound level as a new tile and detail screen, with time spent in loud surroundings (85 dB or more), the loudest moment and how quiet your night was
- **Alarms**: add, change, switch off and delete the watch's own vibrating alarms (up to 10) from the Watch tab

## 0.11.0
- **Watch settings** on the Watch tab: raise to wake on/off, with an optional pause at night
- **Automatic workout detection**: switch off walk and run detection, so the watch stops asking whether to record a walk
- **Icon for other apps**: choose the icon used for apps without their own. Tapping an icon in the picker now shows it on the watch straight away
- **Missing sleep explained**: the watch hands each night's sleep out once, and VeryFit usually takes it first. The Sleep screen and the VeryFit notice now open VeryFit's Android settings so you can remove its Nearby devices permission

## 0.10.0
- **Details per measurement**: tap a tile on Today for its own screen with day, week and month views, a chart you can tap for each hour or day, a breakdown and personal insights
- **Exercise tab** with 27 exercises, each with an animated illustration and step-by-step instructions (cardio, strength, stretching)
- **Guided workouts**: 5-minute energizer, desk break, legs, cardio blast, full body, core, morning stretch and evening wind-down, with timer, rest breaks, spoken cues, beeps and an optional buzz on the watch
- **Breathing sessions**: box breathing, 4-7-8, coherent breathing, calming sigh and belly breathing with an animated guide
- Weekly exercise minutes on Today and in the Exercise tab
- Insights link to a fitting exercise, for example breathing when stress is high

## 0.9.1
- Fix: switches and settings now update right away, instead of only after leaving and returning to the screen

## 0.9.0
- **Automatic sync**: syncs when you open the app, and in the background at an interval you choose (15 min, 30 min, 1 h, 2 h or manual only)
- **Move reminder**: the watch's own "you've been sitting too long" reminder, with your times, days and interval
- **Drink reminder**: "Time for a glass of water" on the watch at an interval you choose
- **Health alerts** (optional): high or low heart rate, low blood oxygen and high stress, with your own limits, on the phone and the watch
- **Dutch and English**: choose in Settings → Language, or in Android's per-app language settings
- Everything new is off by default

## 0.8.3
- Fix: tiles without a chart (sleep, HRV, breathing) were only partly coloured
- The VeryFit notice is calmer when VeryFit can no longer read notifications, and explains it may still take last night's sleep
- Smoother mini charts on the tiles, shorter "syncing…" text, own icon for Apps

## 0.8.2
- Fix: the Watch page could keep showing "Searching for the watch" while it was actually connected (the status didn't refresh)
- Fix: switching notifications on while already connected could silently drop the connection without reconnecting
- The background link now always reconnects when the app opens, and every disconnect is written to the log with its reason

## 0.8.1
- Much more colourful: a bright activity card, and each measurement in its own colour gradient with icons
- Watch page with a colour header, battery ring and a "Connect now" button
- Fix: after an update the app stayed on "Searching for the watch" because the background connection didn't restart. It now restarts when you open the app and right after an update

## 0.8.0
- New look: tabs for **Today**, **Watch** and **Settings**, with WristLink's own colours in light and dark mode
- Today dashboard: step ring with your daily goal, and tiles for heart rate, sleep, blood oxygen, stress, HRV and breathing
- Watch page: battery ring, connection status, setup checklist, notifications, calls and quiet hours in one place
- Settings: daily step goal, sync now, about
- Proper releases: one GitHub release per version, smaller optimised APK

## 0.7.0
- Health data from the watch: steps, distance, calories, heart rate, sleep stages, SpO2, stress, HRV, breathing rate
- Health screen with a day picker and charts

## 0.6.0
- Music control from the watch (play/pause, next, previous, volume) with title and artist on the watch
- Find phone from the watch
- Watch icons for Messenger, Facebook, LinkedIn and Snapchat

## 0.5.0
- Material 3 interface and an app icon

## 0.4.0
- Icon tour, per-app watch icons, quiet hours, incoming-call forwarding, savable log

## 0.3.0
- Background forwarding of notifications from apps you choose

## 0.2.0
- First notification sent from WristLink to the watch

## 0.1.0
- First connection to the watch
