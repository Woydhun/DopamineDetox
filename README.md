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

**Taper: cut down, don't quit cold turkey**

Quitting all at once rarely sticks, so the blocked content isn't gone right away. Each app gets a **daily allowance that shrinks every week**: 120 min/day in week 1, then 10 min less each week, down to 0 after 12 weeks.

- Opening blocked content shows a **10-second pause screen** with *Close* and *Continue*.
  - *Continue* starts a session; open the content again and it plays while today's time lasts.
  - Two minutes away from it ends the session, and the next time you open it, the pause comes back.
- When today's time is used up, everything is blocked as above until midnight.
- The app's main screen shows the week you're in and the time used today.

Why it's built this way:
- **Cutting down beats quitting.** In a 2023 experiment, a reduction group kept to its plan more often and had steadier wellbeing gains than an abstinence group ([summary](https://www.nirandfar.com/digital-detox)). Short abstinence periods have been linked to more negative mood and loneliness ([PMC10631628](https://pmc.ncbi.nlm.nih.gov/articles/PMC10631628/)).
- **Limits help only if they're kept.** Limiting use to ~10 min per app per day cut loneliness and depression in [Hunt et al. 2018](https://techcrunch.com/2018/11/09/limiting-social-media-use-reduced-loneliness-and-depression-in-new-experiment/). A [2026 replication](https://www.psychologicalscience.org/news/2026-aug-young-adults-social-media-well-being.html) found no effect, mostly because people didn't stick to the limit. So here the limit is enforced, not left to willpower.
- **A short pause before opening works.** A 10-second delay with the option to back out cut attempts to open target apps by 37% over 6 weeks ([one sec study, PNAS 2023](https://pmc.ncbi.nlm.nih.gov/articles/PMC9974409/)).
- **12 weeks** covers the ~66 days a new habit takes on average ([Lally et al. 2010](https://www.ucl.ac.uk/news/2009/aug/how-long-does-it-take-form-habit)). That figure ranged from 18 to 254 days between people. Missing a single day doesn't break it.

Change the plan per app in its rules file: `"taper": { "startMinutes": 120, "weeks": 12 }`. Remove it to block with no allowance.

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

## Research

The taper and the pause screen are based on these studies and articles:

| Study | What it found | Used for |
|---|---|---|
| Hunt, Marx, Lipson & Young (2018), *Journal of Social and Clinical Psychology*. [Coverage](https://techcrunch.com/2018/11/09/limiting-social-media-use-reduced-loneliness-and-depression-in-new-experiment/) | 143 students limited to ~10 min per app per day for 3 weeks had less loneliness and depression than the control group. | The idea of a daily limit |
| Bradley, Howard et al. (2026), replication of Hunt 2018. [APS summary](https://www.psychologicalscience.org/news/2026-aug-young-adults-social-media-well-being.html) | No wellbeing benefit, but most participants never kept to the limit, so the effect couldn't be tested properly. | Enforcing the limit instead of trusting willpower |
| Grüning, Riedel & Lorenz-Spreen (2023), "Directing smartphone use through the self-nudge app one sec", *PNAS*. [PMC9974409](https://pmc.ncbi.nlm.nih.gov/articles/PMC9974409/) | A 10 s delay with the option to back out reduced consumption. Users backed out in 36% of attempts, and attempts to open target apps fell 37% over 6 weeks. The back-out option had the strongest effect. | The 10 s pause with *Close* / *Continue* |
| Haliburton, Grüning et al. (2024), "A Longitudinal In-the-Wild Investigation of Design Frictions to Prevent Smartphone Overuse", *CHI*. [PDF](https://www.medien.ifi.lmu.de/pubdb/publications/pub/haliburton2024chi/haliburton2024chi.pdf) | Across 1,039 real users, short frictions reduced app-opening attempts and made openings more intentional over time. | Showing the pause on every new session |
| Reduction vs. abstinence experiment (2023, n=619). [Summary](https://www.nirandfar.com/digital-detox) | Both groups improved, but reduction gave larger, more stable gains and the lowest dropout. Complete abstinence wasn't necessary. | Tapering instead of an instant ban |
| One-week social networking site restriction, EMA study. [PMC10631628](https://pmc.ncbi.nlm.nih.gov/articles/PMC10631628/) | Restriction had mixed effects on mood and didn't increase desire to use. Other work links abstinence to negative affect and loneliness. | Avoiding a cold-turkey start |
| Lally, van Jaarsveld, Potts & Wardle (2010), "How are habits formed", *European Journal of Social Psychology*. [UCL](https://www.ucl.ac.uk/news/2009/aug/how-long-does-it-take-form-habit) | Reaching automaticity took 66 days on average (18–254), and a single missed day didn't matter. | The 12-week length; a used-up day isn't punished |
| Harvard Health, "Dopamine fasting: misunderstanding science spawns a maladaptive fad" (2020). [Article](https://www.health.harvard.edu/blog/dopamine-fasting-misunderstanding-science-spawns-a-maladaptive-fad-2020022618917) | You can't "reset" dopamine. Methods with evidence come from CBT: cutting down step by step and changing cues. | Building on habit change, not a "dopamine reset" |

This app is a self-help tool, not treatment. If scrolling is seriously hurting your life, talk to a professional; cognitive behavioral therapy (CBT) has the strongest evidence.

## License

[MIT](LICENSE)
