# Validation and limits

[Guides](README.md) · [日本語](VALIDATION.ja.md) · [Run checks](DEVELOPMENT.md)

## 2.0.0 · 2026-12-21

- On the API 35 emulator, STUDIO loaded a picture through the system picker contract and from the in-app viewer. An upright red/blue fixture retained its orientation. Saving created a distinct JPEG, preserved the input bytes and omitted GPS even when the input carried coordinates.
- Preview, compare, cancel, apply, undo and redo kept camera edits separate. A stationary photo with LIVE off rendered twice during a 1.3-second sample. The moving look resumed continuous rendering. This is a workload check, not a battery-life measurement.
- The emulator passed three-orientation layout checks and external photo/video capture contracts. The K80 Ultra DEV upgrade passed the offscreen transport, temporal effects and readback checks. All 110 unit tests passed in each of four variants.
- On an Android 15 emulator, the signed GitHub APK upgraded 1.7.6 to 2.0.0 without losing camera permission. An external image capture produced a JPEG and an enabled Use button.

## 1.9.0 development · 2026-12-21

- A REDMI K80 Ultra running 1.9.0 DEV and an API 35 emulator passed the same offscreen tests. Each digital trail produced a distinct result across a red-to-green transition. Reseeding, switching sources, disabling the effect, rewinding and pausing cleared old pixels. A fixed tape seed reproduced the same damage after a reset.
- Both GPUs passed 637 byte comparisons with the reference renderer using the same shader source, plus 48 overlay checks. A separate SurfaceTexture test checked FEEDBACK with external input and discarded draft history.
- The emulator captured a JPEG with all four controls enabled. Decoded pixels matched a JPEG encoded from the pinned preview frame. The shutter timestamp and effect values survived in the metadata. Sustained frame rate, heat and battery use with the new effects have not been measured.

## 1.8.0 development · 2026-12-21

### K80 Ultra timings

[Samples](audit/k80-pipeline-1.8.0.json) from short development-build runs on one phone. Times are medians.

| Work | Baseline | Optimized |
|---|---:|---:|
| Six effects on synthetic 4096 × 3072 RAW | 1,884 ms | 481 ms |
| GL thread occupied by 1920 × 1080 readback | 9.16 ms | 4.34 ms |
| Same readback through bitmap completion | 9.16 ms | 11.60 ms |

- Two serial/parallel/parallel/serial runs used the same kernels alongside a live 13-effect camera preview. The serial arm allocated fresh scratch space and the parallel arm reused it. All eight results matched the 1.7.7 reference hash. Camera and renderer counts differed by at most one frame per interval. DNG writing was excluded.
- The GL fixture compared synchronous 32-row conversion against a single transfer with worker conversion, four samples each on an already rendered synthetic image. The GL thread became available sooner while the bitmap took longer to finish. The measurements exclude JPEG compression and compositor presentation.
- On Mali-G925, combining motion blur or thermal noise with hot/dead site replacement without additive sensor noise preserved every byte at both 1088 × 1440 and 1920 × 1080. Software and unidentified GPUs retain the two passes.
- Effect weights use only the stages measured within the cold calibration budget. Remaining stages use static costs. Sustained temperature and power savings have not been measured.

### Rendering and controls

- The editor labels fit the available width on a 327 dp phone in portrait and both landscape orientations. A locally test-signed copy of the R8 build restored a named four-effect preset with LEVEL and its lock after process restart.
- On the API 35 emulator, the creative controls test covered duplicate-name rejection, saving, renaming, replacing, applying and deleting a preset, undoing a preset load, grouped slider gestures, independent draft history, locks and release/cancel of the comparison gesture. The editor transition suite exercised 80 model selections across orientations and editing modes.
- A synthetic GL test displayed the green source while the processed output and NETWORK hold retained their blue pixels. All 621 renderer comparisons matched byte for byte. Normal and ADVANCED capture checks passed, including the displayed timestamp, JPEG pixels and effect metadata.
- The same 105 unit tests passed in each of the four build variants. They cover odd-size parallel processing, scratch reuse and eviction, interruption, white-level clamping on inactive stages and bounded calibration weights. LibRaw opened, unpacked and developed a six-effect 1856 × 1392 DNG captured on the emulator. A seeded fixture compared batched randomization with the previous per-control algorithm.
- On a REDMI K80 Ultra upgraded from 1.7.7 DEV, the creative controls and settings restoration checks passed. All 621 renderer comparisons on the Mali-G925 matched, as did the DNG buffer adapters using synthetic 4096 × 3072 data. The timings below were measured on 1.7.7.

## 1.7.7 development · 2026-12-18

Short `fdroidDebug` runs on one REDMI K80 Ultra. See [samples and output digests](audit/k80-raw-1.7.7.json).

| Median elapsed time | 1.7.6 | 1.7.7 development |
|---|---:|---:|
| Six RAW effects, 4096 × 3072 | 3,223 ms | 2,443 ms |
| MOTION BLUR | 300 ms | 155 ms |
| THERMAL NOISE (grain 8) | 231 ms | 39 ms |
| SMEAR | 455 ms | 201 ms |
| One synthetic DNG in a ZIP | 165 ms | 65 ms |

- Two runs per build supplied four normally scheduled samples for the six-effect synthetic RAW chain alongside a live 13-effect preview. Individual stages used six samples each at 1920 × 1080. All nine stage digests and the full chain digest matched across builds.
- The development harness compared the default ZIP buffer and 64 KiB in six samples each. Timings include private cache output and close. Extracted DNG bytes matched. Sustained recording and shared storage publication were outside this test.
- The development build rendered 29.94–30.23 fps during normally scheduled passes. Camera and render counter deltas differed by at most one per interval. The counters do not measure compositor presentation. All 621 GPU comparisons and the DNG buffer equivalence check passed.
- Development process PSS sampled roughly every three seconds reached about 303 MiB. Across the session battery readings ranged from 29.7 to 31.8 °C and sampled Android thermal status stayed at 0. Sustained throughput, comparative power use and release-build timings remain unmeasured.

## 1.7.6 · 2026-12-17

- A clean source export built without release credentials on JDK 17. All four variants passed 92 JVM tests each (368 executions). Both debug flavors, the unsigned FOSS APK and the unsigned Play bundle built. All four variants passed Android lint with zero errors and zero warnings. Bundletool validated the Play bundle. The FOSS APK passed alignment checks and its language picker declares English, Japanese and Chinese. The FOSS dependency check and reviewed inventory passed.
- The unsigned FOSS APK measured 1,438,168 bytes with shrinking, compared with 7,444,386 bytes from the 1.7.5 code on the same machine. This measures APK size only.
- On an Android 15 emulator, 621 GPU cases matched the reference byte for byte. The frozen reference predates Analog FPV, so the test recreates only that reference after FPV and keeps the current renderer running across the switch to Digital. Network tests include a pre-effect source copy during a freeze. Normal and ADVANCED JPEG checks, the RAW sequence ZIP, camera result contracts and MP4 recording-start metadata reuse passed. LibRaw opened, unpacked and developed the original and processed DNG samples.
- A 960 × 720 check compared every exported pixel with the GL readback, including the final 16-row stripe. Tests verified that a held Network frame needs no new upstream textures and resumes processing on delivery. The editor checks covered 80 model selections, preview and commit, and snapshot isolation.
- UI checks covered direct access to effects, the Selected filter, apply and cancel in both editors, the four Settings tabs, cross-tab jumps, immediate persistence with location permission revoked, preservation of user output settings across external camera requests, Back during recording, LEVEL drags and keyboard changes, and all 12 tutorial pages in English, Japanese and Chinese.
- The same emulator exercised portrait, landscape, collapsed recording controls and the external photo review on an optimized APK copy signed with a debug key. Physical cameras, long recordings, temperature and power consumption remain unverified.
- The [official release](LAUNCH_TASKS.md) APK (1,446,428 bytes) passed signature, package, SDK and alignment checks. Its signing certificate matches 1.7.5. On Android 15 emulation, installing it over the public 1.7.5 APK retained camera permission. An external photo request reached the JPEG review screen with Use, Retake and Cancel. The public APK and checksum matched the tested files byte for byte. The matching R8 mapping was archived.

## Prior releases

1.7.5 passed lint and 83 unit tests in each of four variants (332 total), unsigned FOSS release and both debug builds, locale/document checks and the reviewed dependency inventory check. Signed packaging and public APK/checksum downloads verified the existing certificate, application ID, version and exact bytes. CPH2437 has 1.7.5 DEV installed; photo import/diagnostics and the twelve-page tutorial in all three languages passed physical checks during development. [Release and upload status](LAUNCH_TASKS.md).

The 1.7.4 release passed lint, 82 unit tests in each of four variants (328 total), FOSS dependency checks, unsigned FOSS release assembly and both debug flavors. The new JVM tests check every selectable model's active inspection keys and stage-specific snapshot compatibility. Release packaging verifies the existing distribution certificate, application ID and version.

## State consistency audit

- Advanced editor values now require matching stage macros, identities, overrides, level, experimental mode and camera generation. All visible keys must exist in the evaluated node; missing values are not replaced with invented zeroes.
- STREAM/VHS/CRT model pickers rebuild the editor. Fixed model sliders now rebuild for both `streamKind` and `transportKind`. Network display summaries also reject snapshots from previous settings or camera generations.
- Camera open/configure callbacks already check the generation, capture results check the current session, and PRO sheets dismiss when their lens changes. The queued live-frame callback now checks camera generation as well as configuration revision.
- RAW/photo/video routes are filtered when snapshots are produced; generation/configuration checks protect camera restarts. This is a source audit, not a claim of support for every sensor/format combination.

The original ADVANCED Analog FPV crash was reproduced on the unpatched 1.7.3 DEV build with the actual model picker. The patched development build passed the original FPV GPU checks and three model round trips before this broader audit. The new `editor-transitions` device check exercises model pickers and fixed model sliders, normal/ADVANCED modes, portrait/landscape, all active groups, stale seeds, Apply/Cancel and background/resume. On the connected 25060RK16C, this check passed 80 model selections including fixed model sliders, all active groups, stale seed rejection, normal/ADVANCED, portrait/landscape, Apply/Cancel and background/resume.

The physical lens/format check passed on all three exposed cameras (rear wide, rear ultra-wide, front): matching sensor results and JPEG focal-length metadata, preserved settings, native uncropped framing, a physical-sensor DNG and MP4 recording with the lens-switch guard. The final 1.7.4-debug / code 23 build is installed on the device.

Play's actual update-available UI still requires an eligible Play-installed release and account and has not been verified end to end. [Distribution status](LAUNCH_TASKS.md) separately records upload, review and tester delivery.

Use [UI verification](UI_REVIEW.md) for current reproduction steps. The JVM suite retains independent RAW fixtures and pre-Kotlin golden hashes in the test sources. [Retained measurement data](audit/README.md) are historical comparisons with their original conditions, not current benchmark claims.

Emulator checks do not certify hardware RAW, microphone quality, sustained speed, heat or battery use. No broad device matrix or multi-hour recording/energy study is claimed. Include version, device/OS, format, resolution/fps, processing mode and reproduction steps with an issue.

[Earlier validation records](https://github.com/Bongorian/5igna1-release/blob/87d36c4acf2f4079c1d84562485d9a4fc2a8894b/docs/VALIDATION.md) remain available in Git history. Read them at their named source scope.

## Unreleased photo import and diagnostics

FOSS debug lint/build and 83 unit tests passed. A regression covers STREAM photo descriptions that omit default FPV macros. The `photo-import` instrumentation action supplies a selected content URI through the system-picker result contract, checks explicit apply/camera return and unchanged source/capture settings, and checks reviewed diagnostic clipboard content without automatic email insertion. Physical execution passed on the connected CPH2437: picker-result handling, imported photo metadata, explicit apply and camera return, unchanged source bytes and capture settings, and exact reviewed diagnostic clipboard content without automatic email insertion. The test supplies the picker result and does not certify every third-party provider UI.
