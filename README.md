# DopamineDetox (DM Gate)

An Android app that takes the doomscrolling out of Instagram and TikTok, so you can keep talking to friends without the feed pulling you in.

## What it does

**Instagram: detox, not jail**
- **Allowed:** home feed photos, search, Explore grid, profiles, stories, DMs, view-once photos, camera.
- **Reels close within ~0.1 s**, whether opened from the Reels tab, Explore, profiles or posts.
- **Reels autoplaying in the home feed** trigger a feed refresh. If one is still there right after, the app scrolls past it.
- **A reel a friend sends you in a DM plays**, that one reel only. Swiping to the next one closes it.

**TikTok: messages only**
- **Allowed:** the Inbox message list and chats.
- **A video a friend sends you plays** if you open it from the chat. Swiping through the videos after it is fine.
- **Everything else is blocked:** For You, Following, Friends, search, LIVE, your profile (Saved, Drafts, Private), other profiles, the camera. The app taps the Inbox tab, or presses Back.

It works on the real apps (so view-once photos and everything else keep working) through an Android accessibility service. The service reads which screen is open by view ID and presses Back or taps a tab when it finds something that isn't allowed. Nothing leaves your phone: no network permission, no analytics. The normal build logs view IDs only, never on-screen text.

> Not affiliated with Instagram, Meta, TikTok or ByteDance.

## Install

Needs a JDK 17+ and the Android SDK (platform 35). With a phone connected over USB with USB debugging on:

```bash
./gradlew installDebug
```

Then open **DM Gate** on the phone and follow the setup steps:

1. Allow notifications. You get a persistent alert if the gate is ever turned off.
2. Turn on DM Gate in **Settings → Accessibility**. On Android 13+ a sideloaded app may show "Restricted setting": open App info for DM Gate, tap ⋮ → **Allow restricted settings**, and try again.

## How it works

| File | What it does |
|---|---|
| `app/src/main/assets/rules/*.json` | One rules file per app (`instagram.json`, `tiktok.json`): which screens are allowed, blocked, or a video from a friend. Edit these when an app renames something. |
| `ScreenClassifier.kt` | Pure matching logic, unit-tested, with no Android APIs. The first matching rule wins; no match gets `defaultDecision`. |
| `GateService.kt` | The accessibility service. It looks up view IDs, then acts: Back, tap a tab, refresh, or scroll past. |
| `Watchdog.kt` | Periodic check that notifies you if the service gets turned off. |

**App-level settings:**

| Setting | What it does |
|---|---|
| `package` | Which app the file is for. |
| `defaultDecision` | `ALLOW` for Instagram (block only what's listed). `BLOCK` for TikTok (allow only what's listed). |
| `escapeTabId` / `escapeTabTexts` | The tab to tap instead of Back. TikTok scrambles most view IDs, so its Inbox tab is found by label. |
| `confirmChecks` | How many checks in a row must say BLOCK before acting. |

**Screen decisions:**

| Decision | What happens |
|---|---|
| `ALLOW` | Nothing. |
| `BLOCK` | Back, or tap the escape tab. |
| `ONE_REEL` | One video is allowed. Swiping to another is blocked unless `allowSwipe` is set. `identityIds` tell videos apart. `onlyAfter` requires a given screen (e.g. the chat) right before. |
| `REFRESH` | A feed reel: refresh, then scroll past. Only acts when the view named in `measureId` covers enough of the screen. |

## When an app updates and something breaks

View IDs change sometimes. To see the real IDs on your version, build the **learn build**. It blocks nothing and logs every screen's view IDs, the current activity, and the labels of selected tabs:

```bash
./gradlew installDebug -Pgate.learn=true
adb logcat -s GateService
```

Open the screens you care about, then update the rules file and run the tests:

```bash
./gradlew test
```

## Make your own version

This project is MIT licensed. Fork it and change the rules: block stories too, allow Explore reels, or add another app by dropping a new JSON file into `assets/rules/`.

The ideas behind it came from studying open-source blockers like Scrolless, lockedin, FocusGram and an iOS DM-only Instagram wrapper. No code was copied from them.

## License

[MIT](LICENSE)
