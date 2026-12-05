# AnyArena: Master Build Prompt

*Research-backed spec for a Game Turbo style game hub. Section 0 is research notes only. Everything under "THE PROMPT" is meant to be pasted into your coding AI: shared brief first, then one part at a time.*

---

## 0. Research notes (not part of the prompt)

### What the big suites offer

**Xiaomi Game Turbo:** home screen with game cards (or a list view), edge sidebar in game, performance mode switch (Balanced / Performance), Wi-Fi and touch optimisation, enhanced visuals, notification filter, anti-mistouch for buttons and gestures, auto-off for eye comfort / auto-brightness / three-finger screenshot while gaming, memory exceptions, screen recorder and toolbox.

**Red Magic Game Space:** game library with per-game settings, wallpapers and themes, opening animation, Energy Cube HUD (Eco / Balance / Rise / Diablo modes, touch sampling, filtering, frame interpolation), display-ratio switch, rotation lock, no-calls, gesture and status-bar blocking, stopwatch, game notes, playtime stats, capture watermark.

### What a normal app can really do

| Feature | Method | Verdict |
|---|---|---|
| Game library, per-game profiles | PackageManager + Room | Full |
| Resolution and density per game | `wm size` / `wm density` through Shizuku (your module's logic) | Full, needs crash-safe restore |
| Game Mode (standard / performance / battery) and downscale | `cmd game mode`, `device_config game_overlay` | Android 12+ on select devices, 13+ broadly; game restart needed |
| FPS cap | Game Mode FPS throttling | Android 13+ |
| Refresh-rate lock | system settings keys | OEM dependent, probe at runtime |
| Floating windows | freeform windowing via `am start --windowingMode 5`, task resize | Works if freeform is enabled; behaviour varies by version |
| Edge sidebar | overlay window (Display over other apps) | Full |
| Live HUD | APIs + shell | RAM, storage, battery, temp, Wi-Fi full; CPU, GPU, FPS partial |
| DND, rotation lock, brightness lock, heads-up suppression | settings / cmd | Full |
| Screenshot and recording | shell `screencap` / `screenrecord` or MediaProjection | Full |
| Free memory | force-stop a whitelist-protected list | Works, modest benefit |
| Playtime stats | UsageStats + own session log | Full |
| Game notes, stopwatch | floating window | Full |
| Network boost | latency monitor, Wi-Fi low-latency lock, background restrictions | Partial, no real QoS |
| Touch sampling, vendor perf modes, fan, RGB, shoulder triggers | vendor firmware | Not possible |
| Aim assist, AI trigger, scout / hunt filters, frame interpolation, key remap | reads or injects into the game | Dropped (ban risk) |

### Platform notes that shaped the prompt

- **Shizuku:** apps can run code as the shell identity through UserService. The older newProcess route is being phased out, so the prompt requires UserService.
- **Android Game Mode:** per-game mode and downscale factor are set with `cmd game mode` and a `game_overlay` device config. A game restart is needed after each change. FPS throttling needs Android 13+.
- **Freeform windows:** needs freeform support enabled in settings. The settings key location changed between versions (global on older builds, secure on newer AOSP), so the app must detect and read back.
- **Taskbar (farmerbb):** start menu, recent tray, freeform windows without an external display on Android 7+. Android 8 to 9 needed an adb command. A reported bug on AOSP 16 produces freeform windows with no decorations, so AnyArena draws its own window chrome.

---

# THE PROMPT

## Shared brief (paste first)

You are a senior Android engineer and product designer. Build **AnyArena**: a landscape-only game hub with an in-game edge sidebar and Taskbar-style floating windows, in the spirit of Xiaomi Game Turbo and Red Magic Game Space, for phones that have no such suite.

**Hard rules**

1. Kotlin, Jetpack Compose, Material 3. minSdk 30, target latest stable. Gate every feature by API level and degrade gracefully.
2. Privileged work goes through a `PrivilegedBackend` interface. Ship one implementation: Shizuku via **UserService** (AIDL), shell identity. No root required. Do not use `Shizuku.newProcess`.
3. Every system change (wm size, density, settings, Game Mode, DND, refresh rate) must be **recorded before change and reversible**. A crash, kill, reboot or lost Shizuku binder must never leave the display altered.
4. **Never touch the game**: no memory reads, hooks, input injection, screen reading for gameplay, aim help, crosshairs or colour filters. Overlays must never intercept game input except the sidebar handle.
5. No fake numbers. If a metric or tweak is unavailable on this device, show it as unavailable with the reason.
6. No ads, no analytics, no accounts. Works offline. The only network use is an optional latency probe to an endpoint the user types.
7. No hardcoded colours, dimensions or strings in composables. Everything comes from theme tokens, dimension tokens and string resources.
8. Reimplement Taskbar-style behaviour yourself. If you copy any Taskbar code (Apache-2.0), keep its licence and NOTICE.

Ask me nothing until Part 4. State assumptions in one line each, then build.

---

## PART 1: Main app, functions and tools

**1.1 Structure.** Single `MainActivity` (sensorLandscape, both landscape directions), Compose navigation with no bottom or side nav bar. Layers: `data` (Room for games, profiles, sessions; DataStore for settings), `domain` (use cases), `system` (backend, probes, tweaks), `ui`. Services: `ArenaService` (foreground, special-use type, alive only while needed), `OverlayController`, `PrivilegedService` (Shizuku UserService), `SessionWatcher`, `SafetyNet`.

**1.2 Startup permission flow (PermissionBootstrap).** Runs on every cold start, right after the launch animation, and decides the route:

- **Shizuku running and permission granted:** show a "Setting up permissions" loading screen, auto-grant everything in the list below through the backend, read each one back to verify, then go Home.
- **Shizuku running, permission not yet granted:** trigger the Shizuku permission request. If approved, continue as above. If denied, go to the Permissions page.
- **Shizuku not running or not installed (including the very first boot of the app):** skip the loading screen and go straight to the **Permissions page** for manual granting.

**Auto-grant list** (verify each command per Android version and OEM; any item that fails its read-back becomes a manual row with a deep link to the right system screen):

- Notifications (`pm grant ... POST_NOTIFICATIONS`).
- Display over other apps (`appops set <pkg> SYSTEM_ALERT_WINDOW allow`).
- Usage access (`appops set <pkg> GET_USAGE_STATS allow`).
- Modify system settings (`WRITE_SETTINGS` via appops) and `WRITE_SECURE_SETTINGS` (`pm grant`).
- Do Not Disturb access (`cmd notification allow_dnd <pkg>`).
- **Battery:** unrestricted background use (`cmd deviceidle whitelist +<pkg>`, `appops set <pkg> RUN_IN_BACKGROUND allow`, standby bucket to active) so the service, overlay and session watcher are never killed.
- Shizuku permission itself can only be approved by the user. Never claim it was auto-granted.

**Behaviour rules**

- **Fast path:** if everything is already granted and verified, skip the loading screen entirely (target under 300 ms).
- **Loading screen:** glass panel on theme tokens, logo mark, step list where each step animates to a check as it passes ("Notifications", "Overlay", "Usage access", "Battery", ...). Hard timeout of 10 s, then fall through to the Permissions page with the failed items highlighted. No skip button while it runs, but never block longer than the timeout.
- **Permissions page:** one row per permission with live status (granted / needed), a Grant button that deep-links to the correct settings screen, auto-refresh when the user returns, required items marked, optional items skippable. Continue unlocks when all required items are granted.
- **Re-run silently** when the Shizuku binder is received, on app update, and on device boot (`BOOT_COMPLETED` re-applies the battery exemptions if Shizuku is up). If Shizuku is not running after a reboot, post one notification: "Start Shizuku to finish AnyArena setup".
- Without Shizuku the app stays useful in read-only mode (library, stats, HUD basics).

**Shizuku start help** lives on the Permissions page: states (missing / installed but not running / running but not approved), and wireless debugging as the no-PC way to start Shizuku on Android 11+, plus a note that non-root devices must restart it after each reboot.

**1.3 Capability check.** On first run and from Settings, probe each tweak (read the current value, then write and read back where safe) and store a device capability map. Features that fail are greyed with a one-line reason. This map drives which toggles appear everywhere.

**1.4 Game library.**

- Auto-detect installed games (app category = game) and let me add or hide any app with the + button.
- Sort: recent, playtime, A to Z, manual order. Views: carousel (default), grid, list.
- Cover: user-picked image (cropped 16:10) with a generated fallback (Part 3). Never download or bundle publisher artwork.
- **Play** button on the focused game: apply the game's profile, wait for confirmation (target under 400 ms), then launch. If the game is already running, apply the profile and bring it to front.

**1.4.1 Profiles.** Global defaults plus per-game overrides:

- Display: resolution and density (like your current module, 1440x3200 at 280 as the sample default), or off.
- Performance mode: Standard / Performance / Battery (Android Game Mode), downscale factor, FPS cap (13+), refresh-rate lock.
- Focus: DND level, heads-up suppression, rotation lock, brightness lock, auto-brightness off.
- Memory: free-up on launch with a protected apps list.
- Network: Wi-Fi low-latency lock, background restriction for chosen apps.
- Sidebar: on/off, side, handle position.
- HUD: on/off, layout, position.
- Capture defaults.

**1.5 Session engine (port the logic of the current shell module).**

- Detect the foreground game event-driven through the UserService where possible, fall back to UsageStats polling at 1 s.
- Start: snapshot original values, apply profile, show a short "Game mode on" confirmation in the overlay.
- End: restore after a 4 s grace period outside the game. Ignore System UI and AnyArena's own overlay when deciding if the user left. Also end on process death and on screen-off timeout.
- Restore triggers: session end, service stop, app crash or task removal, boot completed, app updated, Shizuku binder received, notification action, Quick Settings tile "Restore display", and a Restore now button on Home.
- The snapshot lives in DataStore, so a restore works after a crash. Restore to the recorded override, or reset only if there was none.

**1.6 In-game sidebar.** A thin edge handle (side, height, vertical position, opacity, auto-hide all configurable) opened by a swipe, so accidental touches do nothing. It opens a glass panel with dropdown groups:

- Performance: mode, refresh rate, FPS cap.
- Focus: DND, notifications, rotation, brightness, touch guard.
- Tools: screenshot, record, HUD, notes, stopwatch, session timer.
- Windows: Taskbar-style launcher (1.7).
- Safety: Restore display now.

Use cross-window blur (`setBlurBehindRadius`) when `isCrossWindowBlurEnabled` is true, otherwise a tinted scrim.

**1.7 Floating windows (Taskbar-style).**

- Launcher tray: searchable start menu (grid or list), pinned apps, recent apps. Opens from the sidebar and from a dropdown on Home. Not a permanent bar.
- One-time freeform setup through the backend. Detect the version, set the needed keys (global or secure variants), read back to verify, and tell me if a reboot or recents clear is needed.
- Open an app in a freeform window with saved bounds per app, using `am start --windowingMode 5` and task resize through the backend. Verify the resulting windowing mode.
- **Own window chrome:** a small overlay strip per window with drag, resize handle, minimise, close, opacity and pin-on-top. Do not rely on system decorations.
- Snap presets: left half, right half, corners, centre. Limit open windows (default 3) and warn on heavy apps.
- Close or restore windows when the game session ends (configurable).
- Fall back to split-screen when freeform is unavailable, and say so in the UI.

**1.8 HUD and gauges.** One shared sampler feeds both Home gauges and the in-game HUD. Metrics: CPU %, GPU %, RAM used, storage free, temperature, battery time left, Wi-Fi strength, FPS, latency. Use public APIs first, shell second, vendor paths only if the capability probe proves they work. Sample every 1 to 2 s, under 1 percent CPU. Layouts: single compact line, or a small card. Draggable, scalable, opacity setting.

**1.9 Focus control.** DND level, suppress heads-up notifications, rotation lock, brightness lock, turn off auto-brightness, best-effort touch guard for screen edges (clearly marked experimental). All restored on session end.

**1.10 Capture.** Screenshot through shell `screencap` (no prompt) and screen recording (shell `screenrecord`, chaining segments past the time limit, or MediaProjection when audio is needed). Save to a chosen folder. Optional watermark text.

**1.11 Stats.** Session log (start, end, game, profile). Today, 7 days and per-game playtime with a simple chart. No leaderboard fluff.

**1.12 Small tools.** Game notes (floating), stopwatch and countdown, memory free-up with protected list and a before/after result, latency probe.

**1.13 Settings sub-pages** (list on the root, each topic on its own page): Appearance, Library, Performance and Display, Sidebar, Floating windows, HUD, Focus, Capture, Privileged access, Safety and restore, Backup (export and import profiles as JSON), About and licences.

---

## PART 2: UI and theming

**2.1 Principles.** Calm, professional, dense where it helps, empty where it doesn't. No navbar, no bloat, no decorative clutter. Landscape only. Respect cutouts and system bar insets in both landscape directions.

**2.2 Home layout** (modelled on the reference screenshot, restyled):

- **Top strip (one glass surface):** left, compact ring gauges for CPU, GPU, RAM, storage. Centre, temperature, battery time, Wi-Fi as plain text with small icons. Right, Windows dropdown, Add (+), Settings.
- **Centre:** a perspective carousel. The focused card is large and slightly tilted (`graphicsLayer` rotation and camera distance), neighbours recessed and dimmed. The focused card shows the cover, game name, today's playtime, up to two profile tags and an overflow count, and a **Play** button (replaces Download).
- **Stage:** a subtle ambient glow under the focused card, tinted from its cover. No pedestal, no neon rings.
- Long-press or the card's profile icon opens the per-game profile as a right-side glass sheet.

**2.3 Shape language.** Not everything is a pill. Use a shape scale from tokens: cards and sheets use a medium rounded rectangle, buttons use a small rounded rectangle, list rows are flat with dividers, icon actions are plain icon buttons with a ripple. Pills only for switches, sliders and progress. Chips only for the profile tags on cards.

**2.4 Glass system.**

- Panels: translucent tint, backdrop blur, 1 dp hairline border, soft shadow. Blur is a **setting** (off, low, medium, high) with automatic fallback to an opaque tinted surface on devices without blur or in battery saver.
- In-app blur: backdrop approach (for example the Haze library or a custom RenderEffect layer), not blurring the content itself.
- Keep text contrast at or above 4.5:1 on glass over any backdrop. Add an automatic extra tint when contrast would drop.

**2.5 Theming (no hardcoded colours).**

- Define semantic tokens in one `ArenaTheme`: background, surface, surfaceGlass, glassBorder, accent, onAccent, textPrimary, textSecondary, success, warning, danger, gaugeTrack, gaugeFill, scrim.
- Mode: **Light / Dark / System**, plus an AMOLED black option. Switching animates (colour crossfade, no flash).
- Accent source: Material You dynamic colour, custom seed colour (generate the full scheme from the seed), or **ambient from the focused game's cover**.
- Add a lint or detekt rule that fails the build on literal `Color(0x...)`, hex strings or fixed colour resources in UI code. The only allowed exceptions are the launcher icon background and the system splash.
- Sizes, radii, blur levels and durations are tokens too.

**2.6 Motion.** Fluid and physical. Springs for movement, short eased fades for opacity, a 150 to 350 ms range for most transitions. Carousel snaps with a spring. Shared-element transition from the card cover into the profile sheet and into the game launch. Staggered entrance for lists. Respect system animation scale and a Reduce motion setting. Everything must hold 60 fps on a mid-range device. Test with blur on.

**2.7 Dropdown menus.** One reusable glass dropdown component: anchored to its trigger, expands from the anchor point (scale plus fade with spring), items stagger in, closes on outside tap, back or selection, supports sections, toggles, sliders and a nested sub-dropdown. Used for the Windows tray, performance mode, sort, and profile groups.

**2.8 Settings design.** Root page is a clean grouped list: icon, title, one-line summary. Each topic opens a sub-page with a shared-axis slide transition and a back arrow in a slim top bar. No page is longer than about two screens in landscape. Advanced options sit behind an Advanced dropdown on that page.

**2.9 Customisation.** Theme mode, accent source, glass blur and tint strength, corner roundness (three steps), animation speed (off / normal / relaxed), UI scale, Home background (game art blur / solid / gradient / own image), carousel or grid or list, gauge style (rings or bars), sidebar side and size, HUD layout and opacity, launch animation on or off.

**2.10 Quality bar.** Touch targets at least 48 dp, TalkBack labels on all controls, text scaling to 130 percent without clipping, no hardcoded landscape pixel assumptions, empty states for no games, no Shizuku, no permission.

---

## PART 3: Assets and launch animation

**3.1 Generate all assets as code**, no raster stock and no third-party or publisher artwork: SVG converted to VectorDrawable, animated vector drawables, or Compose Canvas drawing. Vectors are tinted from theme attributes so they follow dark, light and dynamic colour.

**3.2 Brand.** Name: AnyArena. Mark: an open ring (the arena) with a sharp chevron cutting through it, reading as an A. Simple, works at 24 dp and as a monochrome glyph.

**3.3 Asset list**

| Asset | Format | Notes |
|---|---|---|
| Adaptive launcher icon | foreground vector, background colour resource, **monochrome layer** | themed icon support |
| Splash icon | animated vector drawable | for the Android 12+ SplashScreen API |
| Logo mark and wordmark | vector | used in intro, About, empty states |
| Generated game cover | runtime Compose drawing | gradient from the game icon's dominant colour, large initial letter, faint pattern |
| Empty-state art (no games, no Shizuku, no permission) | vector, 3 pieces | line style, tinted by theme |
| Onboarding art (3 steps) | vector | Shizuku start, permissions, ready |
| Icon set | vector, 24 dp, one stroke weight | custom or Material Symbols, consistent |
| Notification small icon | monochrome vector | status bar safe |
| Quick Settings tile icon | monochrome vector | Restore display |
| Gauge and glow primitives | Compose Canvas | ring, bar, ambient glow |

**3.4 Launch animation (required).** Plays on cold start only, under 1.8 s total, tap to skip, never waits on I/O.

1. **0 to 500 ms, system splash:** animated vector of the arena ring drawing itself on the theme background.
2. **500 to 1100 ms, in-app intro:** the chevron cuts through the ring, the mark settles to its final size.
3. **900 to 1300 ms:** wordmark fades in with letter-spacing easing from wide to normal.
4. **1100 to 1700 ms:** glass backdrop blur resolves from heavy to the chosen level while the top strip slides down and the carousel cards stagger in from the sides.

Reduce motion or animation off: a 250 ms crossfade. Setting to disable the intro. Resource loading and the first game query run in parallel so the home screen is ready when the animation ends.

Secondary motion: a 400 ms "Game mode on" confirmation in the overlay when a profile is applied, and the cover-to-game shared-element launch transition.

---

## PART 4: Build order and acceptance

**Build order**

1. Theme tokens, glass components, dropdown component, lint rule.
2. Shell: launch animation, Home layout with mock data, settings skeleton.
3. Data layer, library, add and hide, covers.
4. Backend: Shizuku UserService, PermissionBootstrap (loading screen and Permissions page), capability check.
5. Profiles, session engine, SafetyNet, restore paths.
6. Sidebar overlay and focus tools.
7. Floating windows and window chrome.
8. HUD, capture, stats, tools, backup.
9. Polish, accessibility, performance pass.

**Acceptance checklist**

- With Shizuku running, cold start shows "Setting up permissions", grants and verifies everything, then opens Home. Without it, the Permissions page opens instead.
- Killing the app, clearing it from recents, rebooting and losing Shizuku all end with the original display restored.
- No colour literals in UI code. Light, dark, AMOLED and dynamic colour all render correctly.
- Home runs at the device refresh rate with blur on, and falls back cleanly with blur off.
- Every unavailable feature explains itself instead of failing silently.
- Sidebar never blocks game input outside its handle.
- Floating windows open, move, resize and close with own chrome, even when the system draws none.
- Settings has no page that needs more than about two screens of scrolling.

If anything here is impossible on the target device, say so and propose the closest alternative instead of faking it.
