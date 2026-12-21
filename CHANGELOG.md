# Changelog

## [2.0.0] - Play release candidate

- Open a selected image from STUDIO or the viewer, edit it locally and save a separate JPEG without GPS. Camera settings, locks and undo history stay independent.
- Try eight built-in looks and compatible personal presets before committing. Compare the original, tune LEVEL and apply as one edit.
- Slow down idle rendering for stationary photos while preserving motion, NETWORK delivery and interactive adjustments. Respect the GPU texture limit when decoding panoramas.

### Included from 1.9.0 development

- Add DATAMOSH, FEEDBACK and LINE DECAY to digital STREAM ERROR. They reuse one downsampled stream image on the GPU, before media and display processing.
- Add seeded TAPE DAMAGE to VHS. All four controls start at zero, including when loading earlier settings, presets and photo descriptions.
- Keep processed history at the selected capture resolution for LIGHT photos with temporal effects. Clear stream trails on source changes, reseeding and draft cancellation.

### Included from 1.8.0 development

- Save local effect presets, rename, replace and delete them. Recall a preset without changing the camera, capture format or LIVE settings.
- Undo and redo up to 50 edits per session. Each slider gesture is one edit. Applying a draft adds a single step to camera history.
- Lock individual controls, seeds, whole effects or LEVEL during randomization. Build each shuffled stage in one pass.
- Hold the viewfinder to compare against the source before capture. The comparison leaves processed images and NETWORK holds intact.

- Process independent RAW rows in parallel on capable devices. Reuse bounded still buffers and avoid inactive pixel calculations.
- Move eligible JPEG readback conversion off the preview thread. Preserve the original capture timestamp and processed frame.
- Combine compatible sensor stages on hardware GPUs. Keep separate passes when additive sensor noise requires intermediate quantization.
- Use per-effect measurements from the existing GPU calibration window to refine the preview load limit.

### Included from 1.7.7 development

- Reduce RAW photo processing time for motion blur, thermal noise and smear. Reuse private buffers and skip unchanged spans in multi-effect RAW edits.
- Batch ZIP output for RAW video while preserving the original DNG sequence and metadata.

## [1.7.6] - 2026-12-17

- Prevent late camera configuration from overwriting saved output settings. Request location access only when enabling it or explicitly retrying.
- Open effects directly from the camera, filter the catalog to selected effects, and use matching confirm and cancel buttons in both editors.
- Group Settings into Modes, Photo, Video and App. Move media navigation below the image and ignore multi-finger or vertical gestures when switching capture modes.
- Use AndroidX for EXIF metadata and a shared Camera2 session configuration. Keep update messages in the Play edition.
- Highlight the selected capture mode and LIVE page, improve contrast in the editors and viewer, and add a section picker to Settings.
- Keep the active chain in place while dragging LEVEL. Share immutable controls across edits and avoid writing every intermediate slider value.
- Skip upstream GPU passes during Network frame holds and transfer pixel rows in batches for image export.
- Keep Network display freezes and delivery timing intact when TIME ECHO samples the incoming image.
- Reuse GPU scratch textures and RAW video buffers. Copy packed RAW rows in bulk and release completed still captures promptly.
- Decode photo reviews off the UI thread when another app requests a picture. Bound thumbnail decoding for odd image dimensions.
- Confirm that Android made each saved item visible before reporting success. Distinguish a successful silent fallback from a failed video save.
- Reduce repeated camera layout work. Enable R8 and resource shrinking for release builds.

## [1.7.5] - 2026-09-20

- Open received photos from the saved-media viewer and explicitly reuse their embedded signal settings without modifying the source. The entry is available before the first capture.
- Add reviewed, opt-in diagnostic copying in Feedback, separate from photo metadata and email drafts.
- Separate viewer navigation from photo actions and refine the twelve-step tutorial for randomization, LIVE, capture and photo viewing in all three languages.
- Restore digital STREAM photo metadata with omitted default FPV controls.

- Disable confirmation haptics throughout video mode, including silent/RAW video, fault triggers and recording start/stop. Preserve photo-mode feedback.

## [1.7.4] - 2026-09-15

- Fix the ADVANCED editor crash when switching STREAM ERROR between Digital stream and Analog FPV while a previous-model frame is still displayed.

- Reject stale editor values after seed, macro and camera-session changes; keep Network display summaries consistent with the current draft.
- Add model-picker transition checks across normal/ADVANCED and portrait/landscape, plus Apply/Cancel and background/resume coverage.
- Consolidate current distribution status, separating GitHub publication, Play upload and confirmed tester delivery.

## [1.7.3] - 2026-09-15

- Add an Analog FPV model inside STREAM ERROR, with reception quality, interference bands, colored noise, smoothly moving color patches and sync disturbance. Preserve digital transmission behavior and released effect IDs.
- Check for available Google Play updates from Settings in the Play edition without adding permissions; distinguish unavailable checks from no update. FOSS builds exclude the Play SDK.
- Consolidate current guides and remove superseded work reports and transient review captures.
- Center the saved-media viewer navigation icons and replace close/external-open text glyphs with consistent vectors.
- Replace the cramped text close button in PRO and shared sheets with a 20 dp vector in a separate 40 dp target; keep long headings clear of the close action.

## [1.7.2] - 2026-09-13

- Add capability-aware PRO shooting mode in Settings: shutter/ISO, EV/AE lock, white balance, manual focus and supported lens controls, with saved per-lens choices and automatic restoration when disabled.
- Separate front/rear switching from direct lens/focal-length selection while preserving optical-only framing.
- Reorganize the compact camera workspace with a single top toolbar, readiness outside the preview, text capture tabs and collapsible landscape controls retaining the same 80 dp shutter and recording timer.
- Refine chain selection, descriptions and selected/applied counts; unify card radii and replace cramped editor actions with icons.
- Show TAP only when experimental features are enabled and suppress confirmation vibration during audio-enabled recording.
- Add repeatable matched-density emulator reviews and original Japanese/English screenshots.

## [1.7.1] - 2026-09-12

- Handle standard photo/video camera launches and explicitly targeted external JPEG/MP4 capture requests.
- Review, retake or cancel before returning a capture; honor caller output URIs and video limits while preserving normal RAW settings.
- Replace Network display noise with source-frame delivery and resolution loss; separate freeze interval, duration and chance, with effective values shown in the editor.
- Align active model selection and advanced parameters; separate delivery, content and fault clocks, and make incident/noise seeds stable across sessions.
- Give Exposure and LED explicit time controls and retain held-frame provenance in captures. Saved settings remain readable, but older noise and incident sequences are not reproduced exactly.

## [1.7.0] - 2026-09-10

- Select exposed physical wide, ultra-wide, telephoto and front cameras; use sensor-specific resolution and RAW capabilities.
- Remove digital zoom. Offer only advertised optical focal lengths on compatible lenses; fixed-focal-length cameras use lens switching.
- Preserve TAP chain selections, support Google Photos-compatible media providers, and stop/save recording at source-video completion.
- Retain imported video audio; resolution-linked audio converts to the output quality tier, while OFF preserves supported compressed source audio.
- Store recording-start signal settings in MP4 and extend metadata inspection and Use these settings to videos. Later changes and LIVE timing are not replayed.

## [1.6.2] - 2026-09-10

- Show the displayed saved photo’s signal-chain metadata and reuse its recorded chain, LEVEL, seeds and parameters as current settings.
- Separate signal controls from media navigation and style metadata details with clear type hierarchy.
- Loop long signal-chain labels inside their button. Preserve original media and capture format/resolution.

## [1.6.1] - 2026-09-10

- Recommend photo/video resolution and preview fps using GPU identity, a cached short rendering measurement, screen size and existing memory/camera limits.
- Start fresh constrained devices in LIGHT MODE; preserve saved choices and selected output dimensions. LIGHT reduces preview processing while photos render at the chosen save size.
- Keep the TAP shutter centered. Start imported-video playback with recording by default and pause on stop; honor explicit transport choices.
- Place capture modes centrally and save-format selection outside.
- Include post-1.6.0 RAW compatibility, compact UI and verified GPU transfer improvements; preserve selected fault processing.

## [1.6.0] — 2026-09-10

Version name: 1.6.0. Version code: 16.

- Adapt capture and effect editors to rotation, narrow windows and resizable layouts; correct camera display rotation.
- Refine capture icons and button sizing, keep portrait LIVE on one line, and align landscape editors with the controls.
- Cycle JPG/RAW directly from the format button; allow MP4/RAW ZIP switching only when RAW video switching is enabled in Settings.
- Refresh all eight interactive guide pages in English, Japanese and Chinese, with isolated format practice and visible targets on small screens.
- Preserve the seed field and scroll position while reseeding.
- Refine NETWORK scanline noise and coherent square LED module faults.
- Add editable feedback drafts with optional device details, off by default.

## [1.5.1] — 2026-09-09

- Stop and save camera, TAP and RAW recording when the capture screen loses foreground activity, including Home, app switching and screen lock. Returning never restarts recording.
- Remove the recording foreground service, its camera/microphone/data-sync/media-processing permissions, wake lock and notification permission request.
- Preserve captures and settings; keep photo processing paused while hidden.
- Organize recording, permissions, privacy and current user guides around user actions; retain dated validation evidence separately.

## [1.5.0] — 2026-09-09

Version name: 1.5.0. Version code: 14.

- Add consistent horizontal and vertical spacing between editor buttons.
- Correct SEED/RESEED field refresh, expose exact seed editing in both editor modes, preserve draft Apply/Cancel behavior and fixed values, and restrict reseeding to active supported stages outside recording.
- Add experimental image/video TAP injection after READOUT, with separate source playback and output recording.
- Randomize TIME ECHO from one probability control and reorganize LIVE pages and experimental settings.
- Expand MEDIA to VHS, DVD, Digital thru and composite/component Analog thru; add optional media-resolution reduction.
- Expand DISPLAY to CRT, Digital thru upconversion, Network stalls/loss and LED faults without black element gaps.
- Pause ordinary background work; allow active recording to continue through a foreground service.
- Preserve the selected chain when switching JPEG/RAW and organize current guides, seed behavior and dated validation evidence.

## [1.4.0] — 2026-09-09

Version name: 1.4.0. Version code: 13.

- Revise recommended photo/video sizes using RAM, available CPU cores and supported camera outputs. Preserve manual selections.
- Reuse one processed output with ADVANCED OFF, retaining all FAULT processing and immutable capture state. ADVANCED ON keeps precise displayed-frame capture.
- Add optional resolution-linked mono AAC audio for ordinary video, disabled by default. Device encoder limits can adjust actual audio parameters.
- Organize current guides, development procedures and dated validation records.
- Verify 100 JVM test executions, normal/strict capture and short encoded-audio clips on the emulator. Sustained physical-device heat and recording performance remain unmeasured.

## [1.3.1] — 2026-09-09

Version name: 1.3.1. Version code: 12.

- Add an interactive first-launch guide with practice controls and paused camera processing.
- Save Settings changes immediately and restore adaptive protection when choosing recommended settings.
- Add experimental per-stage device input sensitivity, motion blur, thermal noise and smear for RGB and processed RAW.
- Precompute RAW blur/smear sampling positions to reduce processing work. High-resolution processed RAW can still take several seconds.
- Default experimental features, ADVANCED MODE and video audio to OFF; LIVE audio input also defaults to OFF. Existing saved choices are retained.
- Verify physical-device JPEG, processed DNG and 30fps MP4, plus 22 behavior tests. Long-duration thermal behavior remains unverified.

## [1.3.0] — 2026-09-09

Version name: 1.3.0. Version code: 11.

- Rewrite the application and behavior checks in Kotlin, retaining the 1.2.0 tutorial.
- Optimize all six RAW faults with exact region caching and verified unchanged output.
- Reuse RAW chain buffers and GPU intermediate textures, and remove an extra DNG-save buffer copy.
- Verify RAW and GPU output equivalence and physical-device JPEG/DNG capture. GPU changes primarily reduce memory; measured offscreen GPU completion time did not improve.

## [1.2.0] — 2026-09-09

Version name: 1.2.0. Version code: 10.

- Add an offline five-page first-launch tutorial with Settings replay, skip/back navigation, activity-state restoration and English/Japanese/Simplified Chinese text.
- Includes the 1.1.0 fault-system redesign.

## [1.1.0] — 2026-09-09

Version name: 1.1.0. Version code: 9. GitHub release from main; the matching Play Alpha update was submitted on 2026-09-09.

- Rebuild the signal path around 13 causal faults, stable identities, named controls, and optional LIVE device inputs. The old 1.0.0 effect IDs/settings are reset during migration; saved captures remain intact.
- Add random chains and controls, a two-column fault catalog, and ADVANCED parameter editing with AUTO/fixed values.
- Preserve the selected chain across format changes; RAW applies its six supported faults.
- Save JPEG from the displayed signal, with conservative device recommendations, adaptive preview workload, and an optional EXPERT mode.
- Refine the capture layout, top light/GPS/audio controls, anchored format menu, and FAULT STATE meters.
- Browse photos and videos together inside the app, with photo zoom, video playback/seek, sideways browsing and downward dismissal. Improve camera recovery and viewer lifecycle cleanup.
- Store new photos and MP4 videos in DCIM/5igna1; existing files stay in place. RAW ZIP remains in Download/5igna1.
- Update English/Japanese guides, all three in-app privacy translations, and store preparation documents.

## [1.0.0] — 2026-09-08

The first public release of 5igna1.

- CLEAN and 16 imaging-fault effects, with a fixed-order chain and per-stage adjustments.
- LIVE FAULT for automatic changes over time.
- Processed JPEG, AVC/HEVC MP4, and original/processed DNG on supported cameras.
- Experimental, silent RAW video as DNG sequences in ZIP files.
- Japanese, English, and Simplified Chinese UI.
- Shared Play/F-Droid core features, with a signed FOSS APK for GitHub and Obtainium.
- On-device processing, optional GPS and audio, and no ads or tracking SDKs.

Version name: 1.0.0. Version code: 8. Earlier numbers were internal development versions, not releases from this repository.

[Release notes and downloads](https://github.com/Bongorian/5igna1-release/releases/tag/v1.0.0)
