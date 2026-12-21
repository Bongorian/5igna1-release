# Distribution status and owner checklist

Updated **2026-12-21** (Japan time). Each row gives the date of the last verification for that channel. This is the current distribution record. Dated reports preserve earlier evidence.

| Stage | Verified state | Evidence / next step |
|---|---|---|
| GitHub / Obtainium | 2.0.0 / code 29 published December 21 at 14:08 JST. Latest stable release. Public downloads matched the tested draft. | [Release](https://github.com/Bongorian/5igna1-release/releases/tag/v2.0.0) · APK SHA-256 `69c3b39eaed753fbdee93f481a5ddc4816542348124e84f9e4d2e15f8357335c` |
| Source | v2.0.0 at `17814cf` integrated into main December 21. Both Ubuntu and macOS passed for main and the tag. | [Main](https://github.com/Bongorian/5igna1-release/actions/runs/50732145509) · [Tag](https://github.com/Bongorian/5igna1-release/actions/runs/50732145529) · [Signed build](https://github.com/Bongorian/5igna1-release/actions/runs/50732145543) · [Validation](VALIDATION.md) |
| Automatic Play upload | Skipped for v2.0.0 because Play production had already shipped code 29. | [Skipped upload](https://github.com/Bongorian/5igna1-release/actions/runs/50732996395) |
| Google Play Alpha | 1.7.6 / code 25 saved as an Alpha draft on December 18 via manual dispatch. English and Japanese notes included. No review submission or rollout requested. | [Successful upload](https://github.com/Bongorian/5igna1-release/actions/runs/50097434818) · AAB SHA-256 `25b00b2c22365f4020a43e89cfc6b37b3ddfed17ff81bd2fe8cfa76b13a0c0b3` |
| Play 2.0.0 / 29 | December 21. Signed production bundle and six localized listing updates submitted together. Google approved the release and published the full rollout on December 21 at 13:56 JST. | [Source](https://github.com/Bongorian/5igna1-release/commit/e316bce3f1d74702a26adf4d331deb1ca7dc25d3) · [Ubuntu and macOS CI](https://github.com/Bongorian/5igna1-release/actions/runs/50728821803) · AAB SHA-256 `e64106b2297ae362f8441e473fdcf27bfc3c24ed66b4ccc06dea1bd9bb593d5e` |
| Google Play production | 2.0.0 / 29 live across four territories. Japanese and US listings each showed six screenshots on December 21. | [Google Play](https://play.google.com/store/apps/details?id=com.bongorian.signa1); selected regions: Japan, Taiwan, United States and Canada |
| Google Play tester delivery | Current served version not verified; historical confirmation is 1.3.0 / code 11 on September 9 | [Historical record](PLAY_1_3_0.md); do not treat this as the current version |
| F-Droid | MR updated to 1.7.5 / code 24 on October 6; all 9 CI jobs passed and review replied; maintainer testing/merge pending | [Review and validation](FDROID_READINESS.md); [MR !48124](https://gitlab.com/fdroid/fdroiddata/-/merge_requests/48124) |
| Public website | December 21. Verified [2.0.0 deployment](https://github.com/Bongorian/5igna1-release/actions/runs/50732999868), tagged guides and GitHub download link, six STUDIO captures and all three privacy pages. The controls section retains labeled 1.8.0 examples. | [Website](https://bongorian.github.io/5igna1-release/) · [Controls](https://bongorian.github.io/5igna1-release/#preview) · [Deployment](https://github.com/Bongorian/5igna1-release/actions/runs/50692731412) |

For each release, update the source, GitHub publication and website rows after verifying them. Update the Play upload row only from a successful upload result. Review and tester-delivery rows require separate Console evidence. Record the checked date and link; use “not verified” when no current evidence exists.

## Remaining owner work

- [x] Complete initial Play production publication (public listing verified October 3).
- [x] Update the F-Droid candidate and respond to review with successful server-side build/scanner results (October 6).
- [ ] Await F-Droid maintainer testing, merge and public delivery.
- [ ] Confirm an Obtainium import/install on a device.
- [ ] Keep a verified signing-key backup on separate offline media. The known Documents backup is on the same computer.
- [ ] Confirm signature compatibility before claiming cross-store in-place updates. The Play upload key is not the installed APK signing key.
- [x] Verify 2.0.0 / code 29, bilingual release materials and public store availability.
- [x] Verify the signed GitHub 1.7.6 → 2.0.0 upgrade on Android 15, archive both R8 mappings and synchronize Pages.
- [ ] Physical hardware validation deferred for 1.7.6 at the owner's request. See [emulator coverage](VALIDATION.md).

GitHub-triggered Play draft uploads are configured. This is separate from the optional GitHub APK signing workflow’s `release` environment. A local signed APK release does not require that optional workflow. Never place keys, passwords or recovery files in source, issues or release assets.

## Canonical links

- [Repository / Obtainium source](https://github.com/Bongorian/5igna1-release)
- [Latest APK release](https://github.com/Bongorian/5igna1-release/releases/latest)
- [Project website](https://bongorian.github.io/5igna1-release/)
- [Privacy policy](https://bongorian.github.io/5igna1-release/privacy/)
- [Distribution certificate](DISTRIBUTION_CERTIFICATE.md)

Do not invent public store listing links. Initial launch preparation and download checks are in [the 1.0.0 report](https://github.com/Bongorian/5igna1-release/blob/87d36c4acf2f4079c1d84562485d9a4fc2a8894b/docs/DISTRIBUTION_REPORT.md); earlier Play submission steps are in [1.1.0](PLAY_1_1_0.md) and [1.3.0](PLAY_1_3_0.md). Those dated records are retained as evidence, not as the current task list.
