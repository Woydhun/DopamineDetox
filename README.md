# DopamineDetox (DM Gate)

An Android app that takes the doomscrolling out of Instagram without taking Instagram away.

- **Allowed:** home feed photos, search, Explore grid, profiles, stories, DMs, view-once photos, camera.
- **Reels are closed within ~0.1 s** — from the Reels tab, Explore, profiles or posts.
- **Reels autoplaying in the home feed** trigger a feed refresh; if one is still there right after, it is scrolled past.
- **A reel a friend sends you in a DM plays** — that one reel only. Swiping to the next one closes it.

It works on the real Instagram app (so view-once photos and everything else keep working) through an Android accessibility service that reads which Instagram screen is open, by view ID, and presses Back or taps Home when a reel shows up. Nothing leaves your phone: no network permission, no analytics. Logs contain view IDs only, never on-screen text.

> Not affiliated with Instagram or Meta.

## Install

Needs a JDK 17+ and the Android SDK (platform 35). With a phone connected over USB with USB debugging on:

```bash
./gradlew installDebug
```

Then open **DM Gate** on the phone and follow the setup steps:

1. Allow notifications (you get a persistent alert if the gate is ever turned off).
2. Turn on DM Gate in **Settings → Accessibility**. On Android 13+ a sideloaded app may show "Restricted setting": open App info for DM Gate, tap ⋮ → **Allow restricted settings**, and try again.

## How it works

| File | What it does |
|---|---|
| `app/src/main/assets/rules.json` | Which screens are reels, which reel came from a DM, what to do. Edit this when Instagram renames something. |
| `ScreenClassifier.kt` | Pure matching logic (unit-tested, no Android APIs). First matching rule wins; no match → `defaultDecision`. |
| `GateService.kt` | The accessibility service: looks up view IDs, acts (Back / tap Home / refresh / scroll past). |
| `Watchdog.kt` | Periodic check that notifies you if the service gets turned off. |

Rule decisions: `ALLOW`, `BLOCK` (Back, or tap the tab in `escapeTabId`), `ONE_REEL` (allow one reel, block a swipe to another; identified by `identityIds` text), `REFRESH` (feed reel: refresh, then scroll past; only when `measureId` covers enough of the screen).

## When Instagram updates and something breaks

View IDs change sometimes. To see the real IDs on your Instagram version, build the **learn build**, which blocks nothing and logs every screen's view IDs:

```bash
./gradlew installDebug -Pgate.learn=true
adb logcat -s GateService
```

Open the screens you care about, then update `rules.json` and run the tests:

```bash
./gradlew test
```

## Make your own version

This project is MIT licensed — fork it and change the rules: block stories too, allow Explore reels, target another app (change `package` in `rules.json`). Ideas behind it came from studying open-source blockers like Scrolless, lockedin, FocusGram and an iOS DM-only Instagram wrapper; no code was copied from them.

## License

[MIT](LICENSE)
