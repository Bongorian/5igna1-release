# Releasing 5igna1

Canonical source: **https://github.com/Bongorian/5igna1-release**. Version 1.0.0 / code 8 is the first public release. Version 1.7.6 / code 25 used a separate manual workflow for the Play Alpha draft. GitHub 1.1.0 / code 9 retains its original tagged source. Existing 1.0.0 submissions, artifacts and tags remain unchanged. [Launch checklist](LAUNCH_TASKS.md)

## Distribution and identity

| Source | Build | Signing |
|---|---|---|
| GitHub Releases / Obtainium | fdroidRelease APK | Long-term distribution key |
| F-Droid | fdroidRelease from source | Normally built and signed by F-Droid |
| Google Play | playRelease AAB | AAB uses upload key; installed APKs use the Play app signing key |

All release flavors use `com.bongorian.signa1`. Core functions remain shared. Matching package IDs do not make different signing certificates interchangeable. Decide Play app signing before enrollment if cross-source updates are wanted. F-Droid signature copying additionally requires an accepted reproducible-build setup, which is not verified here.

Release builds after 1.7.5 enable R8 code optimization and resource shrinking. Keep
`app/build/outputs/mapping/<variant>/mapping.txt` with the exact APK/AAB that generated
it for crash retracing; never use another build's mapping. Play AABs include the
mapping under `BUNDLE-METADATA/com.android.tools.build.obfuscation/proguard.map`.
Verify optimized builds before publishing, including external camera capture, whose
ViewModel constructor is called reflectively. Debug builds remain unoptimized.

[Android signing](https://developer.android.com/studio/publish/app-signing) · [F-Droid reproducible builds](https://f-droid.org/en/docs/Reproducible_Builds/)

## Version rules

Keep literal `versionName 'X.Y.Z'` and an increasing `versionCode` in app/build.gradle. Tags are `vX.Y.Z`. Update CHANGELOG and both fastlane `changelogs/<versionCode>.txt` files. Published tags and APKs are immutable: a fix gets a new version/code.

```sh
python3 tools/release.py check
```

## Local FOSS signing

Without an opt-in, `assembleFdroidRelease` needs no credentials and produces an unsigned APK for F-Droid builds.

For GitHub, use the existing dedicated distribution key and an ignored `fdroid-signing.properties`, following `fdroid-signing.properties.example`. Do not generate a new key for each release. The Play upload configuration is not reused implicitly.

```sh
./tools/build.sh assembleFdroidRelease -PsignFdroidRelease=true
python3 tools/release.py package --certificate-sha256 YOUR_CONFIRMED_CERTIFICATE_SHA256
```

Replace the fingerprint with the adopted release certificate, recorded in [DISTRIBUTION_CERTIFICATE.md](DISTRIBUTION_CERTIFICATE.md). The packager verifies the signature, certificate, ID, version, non-debug mode, and fdroidRelease metadata. It rejects an unsigned/debug/unexpected certificate or an attempt to replace a different file under an existing name.

For each new version, attach these files after signing and verification (replace X.Y.Z):

```text
5igna1-vX.Y.Z.apk
5igna1-vX.Y.Z.apk.sha256
```

## GitHub Pages — required for every release

Update the existing `codex/privacy-pages` branch alongside every application release. Compare the released source, changelog, user guide and bundled privacy policies with the landing page and all policy languages. Update version labels, feature/operation descriptions, versioned guide links and relevant disclosures; review screenshot captions and preserve historical version labels for unchanged images. Keep the public Play listing as the primary link and retain the historical tester-form privacy disclosures. Label development screenshots with the build and camera input. Verify Play availability separately from GitHub and Alpha drafts.

Validate local links and assets, publish the Pages branch, wait for deployment, and verify the public landing and policy pages. A release is complete only after its GitHub artifacts and current Pages content are publicly verified. Keep this website publication separate from immutable app release tags.

## Initial or manual release

Run the required checks and push the reviewed commit. Create a draft targeting its full commit SHA, attach the verified APK and checksum, and write user-facing release notes. Check the draft before publishing it. Publishing may create its missing tag; do not create a second conflicting tag or overwrite an existing public release.

Verify the public release API, APK/checksum downloads, and tagged source without authentication. Obtainium's source is the repository URL, and the stable APK filter is `^5igna1-v[0-9]+\.[0-9]+\.[0-9]+\.apk$`.

## Optional GitHub signing automation

The tag workflow prepares a draft after validating source, both flavors, dependencies, and version consistency. It needs a `release` environment with:

| Name | Kind |
|---|---|
| FDROID_KEYSTORE_BASE64 | Secret: the adopted keystore, Base64 encoded |
| FDROID_STORE_PASSWORD | Secret |
| FDROID_KEY_ALIAS | Secret |
| FDROID_KEY_PASSWORD | Secret |
| FDROID_CERTIFICATE_SHA256 | Variable: public certificate fingerprint |

Secrets are not configured automatically. Configure them before pushing a `v*` tag to use this workflow. It restores the key only in the runner's temporary directory and removes it on exit. Do not upload keys or passwords as artifacts or paste them into logs/issues.

The normal push/PR workflow runs without release credentials on Ubuntu and macOS. A local signed/manual release does not require GitHub signing Secrets.

## F-Droid

The [metadata candidate](fdroid/com.bongorian.signa1.yml) uses this repository, the fdroid flavor, and the pinned v1.7.5 commit. Leave that review intact until a newer release is published. Run `fdroid lint` and `fdroid build --test com.bongorian.signa1` in the F-Droid setup, then follow [the official submission procedure](https://f-droid.org/en/docs/Inclusion_How-To/). Do not submit private signing keys. [Readiness](FDROID_READINESS.md)

## Google Play

Except for `v1.7.6` and `v2.0.0`, publishing a stable GitHub release triggers a signed AAB build and upload to an Alpha draft. See [automatic Play uploads](PLAY_AUTOMATION.md) ([日本語](PLAY_AUTOMATION.ja.md)) for setup, verification and retries. Review submission and publication remain owner actions in Play Console.

Current upload, review and tester-delivery status is maintained in [Distribution status](LAUNCH_TASKS.md). The existing ignored `signing.properties` applies only to Play upload signing. Build with `./tools/build.sh bundlePlayRelease`; see [Play submission materials](../store/google-play/README.md). Billing/Supporter Pack is not implemented, so no product creation is needed for launch.

## Owner checklist

The up-to-date owner checklist is [LAUNCH_TASKS.md](LAUNCH_TASKS.md): offline backup, signing-service setup if adopted, Play registration/testing, F-Droid submission, and actual listing URLs.
