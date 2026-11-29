# Brik — Agent Instructions & Release Guidelines

This file defines the mandatory protocol for AI agents and developers working on Brik, particularly for builds, releases, and F-Droid maintenance.

---

## 🛑 STRICT RELEASE PROTOCOL (F-Droid Reproducible Builds)

F-Droid verifies release binaries against what it builds from source byte-for-byte. Any deviation in signing blocks, metadata, or Git revisions will fail F-Droid CI.

### Mandatory Release Steps:
1. **Update Version**:
   - Bump `versionCode` and `versionName` in `app/build.gradle.kts`.
   - Add release notes in `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`.

2. **Commit Changes FIRST**:
   - **NEVER build release APKs with uncommitted changes in the working tree.**
   - AGP automatically injects `META-INF/version-control-info.textproto` containing the Git commit hash. If the APK is built from an uncommitted working tree or before the tag is created, the embedded commit hash will not match F-Droid's build, breaking reproducibility.
   ```bash
   git add .
   git commit -m "Release vX.Y.Z (versionCode N)"
   git tag vX.Y.Z
   git push origin main --tags
   ```

3. **Run the Official Release Script**:
   ```bash
   ./scripts/build-release.sh
   ```
   This script:
   - Verifies the git tree is 100% clean.
   - Builds both `assembleFossRelease` (for F-Droid) and `assembleFullRelease`.
   - Uses the release keystore `keys/brik-release.jks`.
   - Confirms that the embedded Git revision matches the tag commit.
   - Verifies that `includeInApk = false` prevents the AGP `Dependency metadata` signing block.

4. **Upload to GitHub Releases**:
   ```bash
   gh release create vX.Y.Z \
     app/build/outputs/apk/foss/release/app-foss-release.apk \
     app/build/outputs/apk/full/release/app-full-release.apk \
     --title "vX.Y.Z" \
     --notes "..."
   ```

---

## 📦 F-Droid Metadata Requirements (`metadata/com.hotaro.brik.yml`)

1. **Commit Hash**: Must be the full 40-character Git SHA (never tags or branch names).
2. **Inline Values**: Always keep `Binaries:` and `AllowedAPKSigningKeys:` on a single line (no block scalar or trailing spaces).
3. **No Sudo**: Do not use `sudo` commands in the build recipe.
4. **Fastlane Structure**: App description, summary, screenshots, and changelogs belong in `fastlane/metadata/android/en-US/`, not in the YAML.

---

## 🛠️ Build Commands Quick Reference
- Standard build: `./gradlew assembleDebug`
- Clean test: `./gradlew test`
- Release build: `./scripts/build-release.sh`
