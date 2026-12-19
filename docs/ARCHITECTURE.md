# Disc Den (working name) — architecture & phased plan

## Module / process layout

```
┌──────────────────────────── :app (Kotlin, GPL-3.0 app source) ────────────────────────────┐
│  UI (Compose M3)  ──intents──▶  ViewModel (StateFlow<UiState>)  ──▶  Repository / Room DB   │
│                                         │                                                  │
│                                EmulatorSession.kt (handle)                                 │
│                                         │ JNI                                              │
│  libps1bridge.so  (app/src/main/cpp, CMake)                                                │
│   ├─ jni_bridge.cpp      marshalling only                                                  │
│   ├─ EmuSession          owns the emulation thread (only thread touching core + GL)        │
│   │    ├─ GlRenderer     EGL/GLES3, texture upload, aspect-fit, (Phase 4: shaders)         │
│   │    ├─ AAudioOutput   low-latency, SPSC ring, linear resampler, device-change restart   │
│   │    └─ command queue  save/load state, disc swap, reset (run between frames)            │
│   └─ LibretroCore        platform-neutral libretro frontend (also used by desktop tests)   │
│                │ dlopen("libpcsx_rearmed_libretro.so") — no build-time linking             │
└────────────────┼───────────────────────────────────────────────────────────────────────────┘
┌────────────────▼──── :core-pcsx (native only, GPL-2.0-or-later) ───────────────────────────┐
│  libpcsx_rearmed_libretro.so  ← third_party/pcsx_rearmed (pinned commit), own CMakeLists     │
│  arm64: ari64 dynarec (threaded) + NEON GPU      x86_64: Lightrec + SIMD GPU (emulator)    │
└────────────────────────────────────────────────────────────────────────────────────────────┘
```

Threads: UI thread · emulation thread (core + GL) · AAudio callback thread · core's own
CD/GPU/SPU worker threads. Input reaches the core through a mutex-guarded snapshot taken
at `retro_input_poll`.

## Storage (SAF, no storage permissions)
* User picks folders with `OpenDocumentTree`; we keep a persistable URI grant.
* Scanner walks the tree (DocumentFile), feeds `DiscGrouping` → Room.
* Core needs file paths (`need_fullpath`). The bridge serves the **libretro VFS interface v4**
  (core/vfs.cpp). Paths `/saf/<folderId>/<relative path>` go to `SafVfs.kt` (JNI), which
  resolves them inside the granted tree (case-insensitive) and returns a detached fd; all
  other paths are POSIX. Verified for the pinned core: cdriso (.cue/.bin/.iso/.pbp), libchdr
  (coretypes.h redirects stdio), m3u parsing, memory cards and BIOS all go through VFS.
  native-tests/format_test proves it: discs that exist only behind the fake provider boot.
* Multi-disc: user .m3u is launched as-is; auto-grouped sets get an .m3u of absolute
  virtual paths written to app cache. Memory card 1 = libretro SAVE_RAM, persisted per game
  (`files/memcards/<groupKey>.srm`) on pause, every 5 s if changed, and on exit.

## Room schema (v2; v1→v2 auto-migration)
library_folders · games (one row per tile, multi-disc grouped) · discs (ordered, SAF URIs) ·
save_states (slot 0 = auto, ≥1 manual; thumbnail + core version) · game_settings
(per-game overrides) · bios_files (imported, MD5-verified). Schema JSON exported to app/schemas.

## Phases
1. **Core boots** — CMake core, JNI bridge, GL video, AAudio audio, HLE BIOS, self-test
   homebrew, Room schema, unit + device tests. ✓
2. **Library** — SAF folders, VFS bridge, scanner, disc grouping, grid UI, game launch,
   memory cards per game, BIOS import screen (MD5 check), Swap Disc menu. ✓
3. **Controls** — M3 touch overlay (DualShock analog/digital + ANALOG button, L2/R2, haptics,
   opacity/size, drag-to-move layout editor per orientation), plug-and-play Bluetooth/USB
   controllers (positional mapping, 2 players, hot-plug), DualShock rumble to controller or
   phone. ✓
4. **QoL** — save states with PNG thumbnails (slot 0 = auto-save on exit + "Continue?" prompt),
   fast-forward 3×, hold-to-rewind (XOR-delta history, 96 MB cap), 2× internal resolution
   (gpu_neon enhancement, live), Clean/Scanlines/CRT GLSL filters, smooth toggle; Pro gating
   centralised in billing/Entitlements. ✓
5. **Ship** — paid upfront (no billing SDK; Entitlements permanently unlocked), release signing
   via keystore.properties, native debug symbols, R8 enum rule, polish (keep-screen-on, audio
   focus + becoming-noisy pause, memory card export/import, controller hotkeys, aspect modes,
   recently played, custom covers, dual-motor rumble), store listing + privacy policy in store/.
   ← *this drop*

## Input path (Phase 3)
Touch overlay (one multi-pointer handler, ui/player/TouchController) and physical pads
(MainActivity.dispatch* -> GamepadRouter -> GamepadInput) feed InputMixer, which merges
port 1 and pushes only changes to the native session (mutex-guarded snapshot read at
retro_input_poll). Rumble: core -> EmuSession atomics -> polled every 40 ms -> RumbleOutput
(controller motors on Android 12+, else the phone). Pad type (DIGITAL / DUALSHOCK) is saved
per game in game_settings.controller_type; the ANALOG button pulses L1+R1+Select, the core's
pcsx_rearmed_analog_combo.

## Navigation / lifetimes
AppRoot keeps a saveable back stack of entries; each entry owns a ViewModelStore (held by an
activity-scoped EntryStores) that is cleared when the entry is popped, so every game launch
gets a fresh PlayerViewModel. Native opens/closes are serialised by EmulatorSession.lifecycle;
UI-thread exits only detach the surface (<= 1 frame) and tear down in the background.

## Rewind (Phase 4)
core/rewind.cpp keeps the newest state whole and each older step as an XOR delta against the
state after it, with runs of unchanged 8-byte words collapsed. Real PCSX states (4.4 MB)
compress to ~3% per step at a 3-frame interval (native-tests/phase4_test). Capture happens on
the emu thread after runFrame; while rewinding, each displayed frame = stepBack + unserialize +
runFrame with audio muted. History is cleared on state load, reset and disc swap.
