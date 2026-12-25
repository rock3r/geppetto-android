# Releasing Geppetto

A release starts when someone pushes a tag such as `v1.2.3`. The workflow
`.github/workflows/release.yml` then builds these files and publishes them on the GitHub releases
page:

| File | What it is |
|---|---|
| `geppetto-1.2.3.apk` | The Android app, signed with the release keystore |
| `Geppetto-Helper-1.2.3.zip` | Geppetto Helper for Mac, signed with Developer ID, notarized and stapled |
| `SHA256SUMS` | The SHA-256 checksums of the two files above |

The release needs eleven repository secrets. Set them once, before the first release (see
[Secrets](#secrets)).

## Cut a release

1. Pick the version number. Use the form `MAJOR.MINOR.PATCH`. Minor and patch must be 99 or less,
   because the workflow computes the Android `versionCode` as
   `major * 10000 + minor * 100 + patch`. For example, `1.2.3` gives `10203`.
2. In `CHANGELOG.md`, rename `## [Unreleased]` to the version and today's date, for example
   `## [1.2.3] - 2026-12-15`. Add a new, empty `## [Unreleased]` section above it.
3. Commit this change and push it to `main`.
4. Tag that commit and push the tag:

   ```bash
   git tag -a v1.2.3 -m "Geppetto 1.2.3"
   git push origin v1.2.3
   ```

5. Watch the run on the Actions tab, or with `gh run watch`. When it ends, the release is on the
   releases page.

The release notes are the `CHANGELOG.md` section for the version, followed by a closed list with
the subjects of the commits since the previous `v*` tag. The first release has no previous tag, so its notes contain
only the `CHANGELOG.md` section. The workflow stops with an error if the notes would be empty.

If a job fails, fix the cause, delete the tag, and push it again:

```bash
git push --delete origin v1.2.3
git tag -d v1.2.3
```

Do this only if the workflow did not create the release. If it did, make a new patch version
instead, because people may already have the files.

### Make a test build

To try a build on a phone and a Mac before a release, start the workflow by hand:

```bash
gh workflow run release.yml -R rock3r/geppetto-android -f version=0.1.1
```

It signs and notarizes the same files as a release does, and keeps them as artifacts of the run for
7 days. It creates no tag and no release. Its versionCode is one below that of the release, so it
installs over older releases, and the release installs over it. Settings in the app shows which test build
it is, for example "0.1.1 test 12 (c45b3e3)".

The helper in a test build has a fourth number, for example 0.1.1.12, so that Geppetto offers each new
test build as an update. The release has no fourth number, so Macs with a test build see the release as
older and keep the test build. Install the released helper by hand on those Macs.

Anyone with a GitHub account can download the artifacts, because the repository is public.

### Version numbers in local builds

Local builds use `versionName` "development build" and `versionCode` 1. To build with other values, pass Gradle
properties:

```bash
./gradlew :app:assembleRelease -PgeppettoVersionName=1.2.3 -PgeppettoVersionCode=10203
```

The release APK is signed only when all four `ANDROID_*` environment variables in
[Android signing](#android-signing) are set. Without them, Gradle builds
`app-release-unsigned.apk`, so local builds and pull request builds still work.

## Secrets

The commands below use the GitHub CLI (`gh`). Run them from the repository folder, or add
`--repo rock3r/geppetto-android`. When a command has no `--body`, `gh` asks you to type or paste the
value. That keeps passwords out of your shell history.

### Android signing

The Android app is signed with a keystore that only this project uses. Keep the keystore file
and its password in a password manager. If you lose them, you cannot publish updates that install
over the old app.

1. Create the keystore. `keytool` asks for a password and for your name. Do not put the password
   on the command line.

   ```bash
   keytool -genkeypair -v \
     -keystore geppetto-release.jks \
     -alias geppetto \
     -keyalg RSA -keysize 4096 \
     -validity 10000
   ```

   `keytool` makes a PKCS12 keystore. In a PKCS12 keystore the key has the same password as the
   keystore.

2. Add the four secrets:

   ```bash
   base64 -i geppetto-release.jks | gh secret set ANDROID_KEYSTORE_BASE64
   gh secret set ANDROID_KEYSTORE_PASSWORD
   gh secret set ANDROID_KEY_ALIAS --body geppetto
   gh secret set ANDROID_KEY_PASSWORD
   ```

   For `ANDROID_KEYSTORE_PASSWORD` and `ANDROID_KEY_PASSWORD`, type the keystore password from
   step 1.

3. Store `geppetto-release.jks` in a safe place outside the repository. Never commit it.

| Secret | Value |
|---|---|
| `ANDROID_KEYSTORE_BASE64` | The keystore file, encoded with base64 |
| `ANDROID_KEYSTORE_PASSWORD` | The keystore password |
| `ANDROID_KEY_ALIAS` | The key alias, `geppetto` in the example above |
| `ANDROID_KEY_PASSWORD` | The key password (the same as the keystore password) |

The release workflow decodes the keystore to a temporary file and passes its path to Gradle in
`ANDROID_KEYSTORE_FILE`. `app/build.gradle.kts` reads `ANDROID_KEYSTORE_FILE`,
`ANDROID_KEYSTORE_PASSWORD`, `ANDROID_KEY_ALIAS` and `ANDROID_KEY_PASSWORD`. To sign a release
build on your own machine, set those four variables yourself.

### Apple signing and notarization

Geppetto Helper uses the same Developer ID certificate and the same App Store Connect API key as
Spectre. The seven Apple secrets must have exactly the same names and values as the secrets in
the `rock3r/spectre` repository.

GitHub never shows the value of a secret again after you save it. So you cannot copy the values
from Spectre's settings page. Use the same source files and passwords that you used for Spectre.
Spectre's `docs/NOTARIZATION.md` explains how each value was made.

```bash
base64 -i DeveloperID.p12 | gh secret set APPLE_DEVELOPER_ID_P12
gh secret set APPLE_DEVELOPER_ID_P12_PASSWORD
gh secret set APPLE_SIGNING_KEYCHAIN_PASSWORD
gh secret set APPLE_DEVELOPER_IDENTITY
base64 -i AuthKey_KEYID.p8 | gh secret set APPLE_NOTARY_API_KEY
gh secret set APPLE_NOTARY_API_KEY_ID
gh secret set APPLE_NOTARY_API_ISSUER
```

| Secret | Value |
|---|---|
| `APPLE_DEVELOPER_ID_P12` | The Developer ID Application certificate and key, exported as `.p12` and encoded with base64 |
| `APPLE_DEVELOPER_ID_P12_PASSWORD` | The password of that `.p12` export |
| `APPLE_SIGNING_KEYCHAIN_PASSWORD` | The password for the temporary keychain on the runner. Any long random value works |
| `APPLE_DEVELOPER_IDENTITY` | The exact `codesign` identity, in the form `Developer ID Application: Name (TEAMID)` |
| `APPLE_NOTARY_API_KEY` | The App Store Connect API `.p8` key, encoded with base64 |
| `APPLE_NOTARY_API_KEY_ID` | The ID of that API key |
| `APPLE_NOTARY_API_ISSUER` | The issuer ID (a UUID) of that API key |

Keep the same Developer ID identity for every release. macOS ties the Accessibility permission to
the bundle ID and the signature. A new identity makes every user grant the permission again.

### Check the secrets

```bash
gh secret list
```

The list must show all eleven names. If one is missing, the release workflow stops in its first
step and names the missing secret.

## What the workflow does

| Job | Runner | Steps |
|---|---|---|
| `version` | Linux | Checks that the tag has the form `vMAJOR.MINOR.PATCH` and computes `versionCode` |
| `android` | Linux | Installs Android SDK platform 37 and build tools 37.0.0, downloads the helper zip that `mac-helper` made, builds `:app:assembleRelease` with that zip inside and the version from the tag, checks the zip in the APK, checks the signature with `apksigner`, and renames the APK |
| `mac-helper` | macOS | Imports the certificate into a temporary keychain, builds the helper for arm64 and x86_64 with `mac-helper/build.sh --universal`, writes the version into `Info.plist` with `plutil`, signs with `mac-helper/sign.sh`, notarizes with `notarytool`, staples the ticket, and zips the app. It always deletes the keychain and the key files at the end |
| `release` | Linux | Writes the release notes and `SHA256SUMS`, and creates the release with `gh release create` |

The helper's `CFBundleShortVersionString` is the version, for example `1.2.3`. Its
`CFBundleVersion` is the same number as the Android `versionCode`, for example `10203`.

The CI workflow, `.github/workflows/ci.yml`, is separate. It runs on every push to `main` and on
every pull request. It runs the unit tests of `:ard`, `:ard-session` and `:app`,
`:app:lintDebug`, `:app:assembleDebug`, and `swift test` for the helper. It uses no secrets.
