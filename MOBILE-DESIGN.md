# WristLink design

## App Read
APP READ: smartwatch companion, lively data-first language, the main screen answers "how did I sleep and how am I now" at a glance.
dials: EXPRESSION 6 · MOTION 4 · DENSITY 5 (brand tiles and charts, plain motion, several metrics).
network: local-first, offline N/A (only the optional weather fetch and the optional street map go online).
signature element: the gradient measurement tiles on Today; the battery ring on the Watch card.

## Nav Read (as built)
destinations (4): Today · Exercise · Watch · Settings (NavigationBar).
Settings as a tab breaks the skill's rule (gear in the top bar instead); keeping it until decided.
pushes: metric/{kind}, exercise/{id}, workout/{id}, activities, activity/{start}, profile, apps, alarms, watch-health, watch-pages, watch-setup, watch-reminders, advanced.
full screen: play/{id}, practice/{id}, breathe/{id} (close + back, stop confirm while running).
back: system back = top-bar back; back on a tab goes to Today first. Tabs and pages keep their scroll position; a closed page starts fresh.

## Tokens (ui/Theme.kt)
- Accent: Brand blue 2F6FED light / 8FB1FF dark. Neutrals: cool blue-greys.
- Gradients (white text on top): one per measurement or exercise category, plus Watch (brand blue) and breathe.
  **Every stop keeps at least 3:1 against white, the dark end 4.5:1** (chosen over a darker full 4.5:1). Check new stops before adding them.
- Text on a gradient: OnGradient.text (fully white, never dimmed). Chips behind text: OnGradient.chip (black 16%).
- MetricColors: one colour per measurement for charts and icons on plain surfaces.
- StatusColors good / warn / bad; goodOnGradient / warnOnGradient for dots and rings on a card.
- Shapes: small 12 · medium 20 · large 28; gradient cards 26.
- Icon style: Filled (material-icons-core) plus Material Symbols drawables.

## Decisions and exceptions
- 2026-12-30: home screen widgets (widget/Widgets.kt) are RemoteViews, no Glance dependency. White/dark cards for overviews, a gradient only for Water and Watch. Texts are set in code (app language, not the launcher's). Never heart rate, stress or blood oxygen on a widget (Insight.discreet, urgent becomes "open WristLink"). Water is counted per finished bottle, not per sip; averages only over tracked days.
- 2026-12-28: Today opens on the user's own cards. Advice and the weekly review are folded one-line rows (FoldRow) in one card under the first row of cards; only urgent readings (Insight.urgent) are shown in full above them.
- 2026-12-10: gradients deepened so white text is readable (stress was 1.6:1). Watch card moved off violet to brand blue, Exercise to pink, so violet only means sleep (and the strength category).
- 2026-12-10: settings rows use plain grey icons; a row keeps a measurement colour only when it is about that measurement.
- 2026-12-11: 0.17.4 was too dark; light ends brightened to 3:1+ (large-text level). Workout cards use heightIn so large fonts fit. Exercise gets a "Done recently" list (phone sessions + watch workouts).
- 2026-12-19: Exercise shows the 3 newest activities with "See all" (activities, grouped by month) instead of every walk under each other. A GPS route and the watch workout of the same walk are one activity. Tapping one opens activity/{start}: route (street map from OpenStreetMap only when "Show streets" is on, off by default), stat tiles, heart-rate line, share as picture. Walks and watch workouts count toward the weekly exercise goal.
- 2026-12-19: WristLink calculates a walk's numbers itself (the watch's own sums aren't trusted): only raw readings are kept from the watch (HR and step rhythm every 5 s, step count); distance, speed, splits and moving time come from timed phone GPS points; zones (208 - 0.7 x age), calories (ACSM walking equation with GPS, Keytel from HR without), stride and the walk score (length 40, brisk 40, kept moving 20) are computed in health/WalkAnalysis.kt. "Your details" (Settings, push profile) holds birth year, weight and sex on the phone only. The route picture zooms (pinch, double-tap) and swaps to a twice-as-detailed render past 1.5x.
- 2026-12-19: Cardio like other sports apps, all computed in health/WalkAnalysis.kt + Cardio.kt: the weekly goal counts intensity minutes (moderate x1, vigorous x2; heart-rate reserve 40%/60% with the resting HR from all-day readings, or 100+ steps/min, or GPS speed); cardio load per walk = Banister TRIMP, weekly vs the 4 weeks before; cardio fitness = VO2 max from brisk 30-s stretches (ACSM walking oxygen use / share of HR reserve, median, 10+ stretches), from 2+ walks in 90 days, else Uth 15.3 x HRmax/HRrest; level from Shvartz & Reibold. Exercise tab has a Cardio card under the week ring. Route stretches with points >40 m apart are dashed (no GPS fix).
