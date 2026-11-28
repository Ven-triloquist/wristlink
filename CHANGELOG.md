# Changelog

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
