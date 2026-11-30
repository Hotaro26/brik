# Brik Release & Build Guide

This document is a comprehensive, step-by-step guide for anyone building, signing, and releasing **Brik**. 

Brik is distributed across two distinct flavors:
1. **FOSS Variant (`fossRelease`)**: 100% Free & Open-Source Software using the ZXing QR scanner. Strictly compliant with F-Droid requirements with zero proprietary dependencies.
2. **Full Variant (`fullRelease`)**: Includes Google ML Kit Barcode Scanning for high-framerate, accelerated camera recognition.

---

## Prerequisites

Before starting a release build, ensure you have the following installed:
* **JDK 17 or higher** (`java -version`)
* **Android SDK** with platform `android-35` (or latest `compileSdk`) and build-tools installed (`sdkmanager "build-tools;35.0.0"`)
* **Git** (`git --version`)
* **GitHub CLI (`gh`)** for publishing releases (`gh auth status`)
* **Release Keystore**: The official keystore should be located at `keys/brik-release.jks`.

---

## Why Git State Matters (F-Droid Reproducible Builds)

F-Droid verifies release APKs by building the exact source code in an isolated environment and comparing the resulting binary **byte-for-byte** with the upstream release.

Android Gradle Plugin (AGP) automatically embeds a file named `META-INF/version-control-info.textproto` inside the APK, which contains the Git commit hash of the current working copy. 

> **Crucial Rule:**
> **Never build release APKs with uncommitted changes in your working tree.**
> If an APK is built before committing or before creating the Git tag, the embedded commit hash will not match F-Droid's build, breaking reproducibility and causing F-Droid CI to reject the update.

---

## Step-by-Step Release Walkthrough

### Step 1: Bump Version Code and Name
Open `app/build.gradle.kts` and increment `versionCode` and update `versionName`:

```kotlin
defaultConfig {
    applicationId = "com.hotaro.brik"
    minSdk = 26
    targetSdk = 37
    versionCode = 45          // Increment by 1
    versionName = "2.2.6"     // Set semver string
    ...
}
```

### Step 2: Add Changelog for Fastlane
Create a new changelog file named `<versionCode>.txt` under `fastlane/metadata/android/en-US/changelogs/`:

For example: `fastlane/metadata/android/en-US/changelogs/45.txt`
```text
- Automated Routine Auto-Start on Screen Lock
- Fixed settings unhide re-hiding behavior
- Bag name auto-population from single app
- QR scanner layout refinement
```

### Step 3: Commit and Create Git Tag
Commit all your changes and tag the release **before building**:

```bash
# 1. Stage and commit all version bumps and changelogs
git add app/build.gradle.kts fastlane/ metadata/
git commit -m "chore: bump version to 2.2.6 (code 45)"

# 2. Tag the commit with the version string
git tag v2.2.6

# 3. Push commit and tag to remote
git push origin main
git push origin v2.2.6
```

### Step 4: Run the Official Release Script
Run the automated build script from the repository root:

```bash
bash scripts/build-release.sh
```

**What this script does automatically:**
1. Validates that the git working tree is 100% clean.
2. Compiles both `assembleFossRelease` and `assembleFullRelease`.
3. Signs both binaries with `keys/brik-release.jks`.
4. Inspects the embedded `META-INF/version-control-info.textproto` inside both APKs to verify that the Git commit SHA matches `HEAD` exactly.
5. Verifies APK signatures with `apksigner`.
6. Prints the SHA-256 checksums of both generated APKs:
   * FOSS APK: `app/build/outputs/apk/foss/release/app-foss-release.apk`
   * Full APK: `app/build/outputs/apk/full/release/app-full-release.apk`

### Step 5: Publish Release to GitHub
Use the GitHub CLI (`gh`) to create the release, attach the APKs, and provide the changelog:

```bash
gh release create v2.2.6 \
  "app/build/outputs/apk/foss/release/app-foss-release.apk" \
  "app/build/outputs/apk/full/release/app-full-release.apk" \
  --title "v2.2.6" \
  --notes "### What's Changed
• Summary of changes...

### Verification Hashes
• FOSS APK (for F-Droid):
  <foss-sha256>
• Full APK (with MLKit):
  <full-sha256>
• Signing Key SHA-256:
  9946cb57222e6217b02b1ef1f8218af4a7e01f173e3592416eaefca22c4cecd0
• Commit: $(git rev-parse HEAD)"
```

> **Note:** Do not use emojis in release titles or release notes.

---

## F-Droid Metadata Guide (`com.hotaro.brik.yml`)

When updating the F-Droid metadata entry for Brik:

1. **Commit Hash**: Always use the full 40-character Git SHA (never tags or branch names):
   ```yaml
   - versionName: 2.2.6
     versionCode: 45
     commit: 393e4b1ca8f38c7e8dcd39de6d78c17718a5c8aa
     subdir: app
     gradle:
       - fossRelease
   ```
2. **Inline Values**: Keep `Binaries:` and `AllowedAPKSigningKeys:` on single inline values without trailing spaces.
3. **No Sudo**: F-Droid build runners operate in non-root environments; do not add commands requiring `sudo`.
4. **Fastlane Metadata**: All user-facing descriptions, graphics, and changelogs belong in `fastlane/metadata/android/en-US/`, which F-Droid automatically imports.

---

## Variant Comparison

| Feature | FOSS Release (`app-foss-release.apk`) | Full Release (`app-full-release.apk`) |
| :--- | :--- | :--- |
| **Target Audience** | F-Droid users, pure open-source purists | General users, GitHub releases |
| **QR Engine** | ZXing (Embedded Java library) | Google ML Kit Barcode Scanning |
| **Dependencies** | 100% Free & Open-Source (Apache/MIT) | Includes Google Play Services MLKit binary |
| **Package Size** | ~2.9 MB | ~9.2 MB |
| **Device Policy Features** | Complete (DPM, Shizuku, Root) | Complete (DPM, Shizuku, Root) |

---

## Common Troubleshooting & FAQ

### "Build script says Working tree is dirty"
* **Cause**: You have untracked or uncommitted changes.
* **Fix**: Run `git status`. Either commit your changes (`git commit`) or stash them (`git stash`) before running `build-release.sh`.

### "Embedded git revision mismatch"
* **Cause**: The APK was built before the commit or tag was made, or Gradle cached an earlier compilation.
* **Fix**: Clean your build (`./gradlew clean`), ensure `git status` is clean, and re-run `./scripts/build-release.sh`.

### "F-Droid suss scanner rejects APK due to dependency metadata"
* **Cause**: AGP's default dependency metadata block is blocked by F-Droid.
* **Fix**: Ensure `app/build.gradle.kts` retains:
  ```kotlin
  dependenciesInfo {
      includeInApk = false
      includeInBundle = false
  }
  ```

---

## Quick Reference Commands

* Run Unit Tests: `./gradlew test`
* Build Debug APK: `./gradlew assembleDebug`
* Build Reproducible Release: `bash scripts/build-release.sh`
* Verify APK Signatures:
  ```bash
  apksigner verify --verbose --print-certs app/build/outputs/apk/foss/release/app-foss-release.apk
  ```
