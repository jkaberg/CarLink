# Releasing CarLink

CarLink releases are built, signed and uploaded by GitHub Actions when a `vX.Y.Z` tag is pushed
(`.github/workflows/release.yml`). The workflow runs `scripts/release.sh X.Y.Z --tagged --publish`,
the same script and checks as on a release computer. The release signing key and the CarPlay
accessory identity (`offline-mfi/`) are secrets of the repository's `release` environment, which
only `main` and `v*` tags may use, so pull requests and forks never reach them. Pull requests run
no CI: tests run locally (`dev.sh test`), and the release runs them again.

Installed copies of CarLink find new versions through GitHub's "latest release" API and install
them only after checking them (see "What the app checks" below). A release is therefore
published exactly as `scripts/release.sh` produces it.

## Versions

- `versionName` in `app/build.gradle.kts` is `major.minor.patch` (for example `1.2.3`). It is the
  only number you change.
- `versionCode` is computed from it: `major * 10000 + minor * 100 + patch` (1.0.0 → 10000,
  1.2.3 → 10203). Minor and patch must stay below 100; the build fails otherwise.
- The Git tag and GitHub release are `vX.Y.Z`; the only asset is the universal
  `CarLink-X.Y.Z.apk` (all ABIs) with its `.sha256`, the name every copy's updater looks for.
  The app ignores releases with other tags or asset names and drafts, and offers pre-releases only
  to copies with "Get test versions" on (see "Test versions"). Releases up to 1.5.0 also carried
  per-ABI APKs; the updater still takes one when a release has it, else the universal one
  (`ReleaseParser`).
- Native libraries are stored compressed (`useLegacyPackaging`), so Android extracts them at
  install: smaller download, slower install, and the installed app takes the extracted libraries'
  space in addition to the APK.

## The release page

Only the compare link to the previous tag (`scripts/release-notes-footer.md`), for example
`**Full Changelog**: https://github.com/jkaberg/CarLink/compare/v1.4.0...v1.5.0`. What changed is
the commits it links (there is no changelog file); install steps and the certificate are in the README. The in-app update popup
shows the release text, so it shows that link.

## The signing key

| File | Holds |
|---|---|
| `~/.carlink-private/release/carlink-release.jks` | the release keystore |
| `~/.carlink-private/release/signing.env` | `ANDROID_KEYSTORE_PATH`, `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD` (read by `app/build.gradle.kts`) |
| `~/.carlink-private/offline-mfi/` | the CarPlay accessory identity (`identity.pk8`, `certificate.p7b`) |

The certificate's SHA-256 is
`42:E4:BF:51:95:21:B3:7B:EE:35:BD:D2:35:C7:E6:9B:B7:D7:E4:A6:75:96:E3:B3:54:49:3F:1A:0E:26:E0:2C`.
It is pinned in `app/src/main/java/com/carlink/app/update/UpdateVerifier.kt` (`ReleaseKey`), and
`scripts/release.sh` reads it from there.

**Back the key up.** Copy `~/.carlink-private/` (keystore, `signing.env` and `offline-mfi/`) to
at least two places you control and that are not this computer, for example an encrypted USB
stick and an encrypted password-manager attachment. Keep the passwords with it.

**If the key is lost, nobody can update CarLink any more.** Android installs an update only when
it is signed with the same key as the installed app, and the in-app updater refuses any other
key. A new key would mean a new app: every user would have to uninstall CarLink (losing its
settings and phone pairings) and install it again by hand. If the key leaks, anyone can sign an
"update" that installed copies would accept; treat it like a password.

Never commit any of these files. `.gitignore` blocks `*.jks`, `*.keystore`, `*.pk8`, `*.p7b`,
`*.apk` and `dist/`, but check `git status` anyway.

## Release steps

1. On `main`, with everything committed and pushed: set `versionName` in
   `app/build.gradle.kts`. Commit and push.
2. Build and check, without publishing:

   ```sh
   scripts/release.sh 1.0.0
   ```

   It stops with `release: ERROR: …` at the first problem. In order it checks that:
   1. the tree is clean, the branch is `main`, and `versionName` is `1.0.0`;
   2. `~/.carlink-private/release/signing.env` exists and sets all four signing variables (it is
      sourced, never printed);
   3. `~/.carlink-private/offline-mfi/identity.pk8` exists (`DIPLAY_AUTH_ASSETS_DIR` is set to
      `~/.carlink-private`, so the APK carries CarPlay's identity);
   4. `dev.sh test` passes (resource collisions and all unit-test suites);
   5. `:app:assembleRelease` builds (R8 and lint vital) the universal APK;
   6. `apksigner verify --print-certs` shows exactly one signer, the pinned
      certificate; the APK contains `assets/offline-mfi/`; it is not debuggable; its package,
      versionCode and versionName are right; and it carries native libraries for all three ABIs;
   7. it copies the APK to `dist/CarLink-1.0.0.apk` and writes a `.sha256` next to it.
3. Install `dist/CarLink-1.0.0.apk` on the test tablet and check CarPlay and Android Auto over
   USB and wirelessly (the `carlink-device` skill). The release package `com.carlink.app` installs
   next to the debug build; stop or uninstall one of them for a clean test.
4. Publish:

   ```sh
   scripts/release.sh 1.0.0 --publish
   ```

   This repeats every check and the build, then also requires that `main` equals `origin/main`
   (the release's source must be public under the AGPL), that the tag does not exist yet, and
   that `gh` is logged in. It then creates the annotated tag `v1.0.0`, pushes it, and runs
   `gh release create v1.0.0 <the APK and its .sha256> --title
   1.0.0 --notes-file … --latest` (a full release, not a pre-release, marked latest),
   with the compare link as its text (see "The release page").
   Installed copies see it within six hours.

   **The usual way is the tag, not step 4:** with `versionName`
   committed and pushed on `main`, push the tag and GitHub does step 2 and step 4:

   ```sh
   git tag -a v1.0.0 -m "CarLink 1.0.0" && git push origin v1.0.0
   ```

   The workflow checks that the tag is on `main` and matches `versionName`, runs every check and
   the build, and publishes the release on that tag. **Run workflow** (Actions › Release, on
   `main`) builds and checks the signed APKs without publishing. Test versions are still published
   from a release computer (below); a tag pushed by it starts the workflow too, which then stops
   because the release already exists.

   The secrets (`release` environment): `CARLINK_KEYSTORE_B64` (the keystore, base64),
   `ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS`, `ANDROID_KEY_PASSWORD`,
   `CARLINK_MFI_IDENTITY_B64` and `CARLINK_MFI_CERTIFICATE_B64` (`offline-mfi/`, base64). Change
   them with `gh secret set NAME --env release` from a computer that holds `~/.carlink-private/`.

## Test versions (pre-releases)

A test version is an ordinary release (same `vX.Y.Z` tag, same assets, same key and checks)
that GitHub marks as a pre-release. Only copies with Settings › About › **Get test versions** on
see it: they read `GET /repos/jkaberg/CarLink/releases?per_page=20` instead of
`releases/latest` and take the highest usable version, pre-release or not
(`ReleaseParser.newest`). Every other copy keeps reading `releases/latest`, which GitHub never
points at a pre-release. The download is verified exactly as for a release.

```sh
scripts/release.sh 1.0.16                          # build and check, as for a release
scripts/release.sh 1.0.16 --prerelease --publish   # tag v1.0.16, titled 1.0.16
```

`--prerelease` changes only the last step: `gh release create … --prerelease --latest=false`.
All checks (branch `main` equal to `origin/main`, the changelog section, tests, signer) still run.

- The version number is used up: the next build, test or release, needs a higher version.
- To make a tested pre-release the release for everyone, without rebuilding:
  `gh release edit v1.0.16 --prerelease=false --latest` (and edit the title).
- A driver who turns test versions off keeps the installed test version until a higher release
  appears; Android cannot install a lower versionCode over it.

A rehearsal on another branch: `CARLINK_RELEASE_ALLOW_BRANCH=1 scripts/release.sh 1.0.0`. It runs
every check except the branch and refuses `--publish`.

If publishing fails after the tag was pushed, finish the release in GitHub's web page with the eight
files from `dist/`, or delete the tag (`git push origin :refs/tags/v1.0.0` and `git tag -d v1.0.0`)
and run the script again. Never replace the assets of a published release: copies that already
downloaded it would see a checksum mismatch. Publish a new patch version instead.

## What the app checks

The updater lives in `app/src/main/java/com/carlink/app/update/` (logic, no UI) and
`ui/update/UpdateDialog.kt` (the popup).

- Only the release package `com.carlink.app`, signed with the pinned key, checks for updates.
  Debug builds (`com.carlink.app.hudtest`) and builds signed with any other key never do.
- `GET https://api.github.com/repos/jkaberg/CarLink/releases/latest` (with "Get test versions"
  on, `releases?per_page=20`, pre-releases included; turning it on makes a check due), at most every 6 hours
  (Home in front, setup finished, "Automatically check for updates" on, and no projection
  session starting, running or asking to switch), or when the driver taps Check for updates.
  GitHub's rate limits (403/429) are handled quietly.
- A release is offered when its tag `vX.Y.Z` is newer than the installed version and the driver
  has not chosen "Ignore this version" for that tag.
- The APK is downloaded into the app's cache. Before installing, all three must pass, or the file
  is deleted and the popup says why: its SHA-256 equals the `.sha256` asset; PackageManager reads
  it as `com.carlink.app` with a higher versionCode; its only signer is the pinned certificate.
- It is installed with a PackageInstaller session. When Android does not yet allow CarLink to
  install apps, the popup explains it and opens "Install unknown apps" for CarLink; the install
  continues when CarLink comes back to the front.
