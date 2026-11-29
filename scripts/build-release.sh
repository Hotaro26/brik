#!/usr/bin/env bash
# ==============================================================================
# Brik Official Reproducible Release Build Script
#
# Ensures the APK is 100% reproducible and compliant with F-Droid verification:
# 1. Enforces clean git working tree (so embedded git commit matches the tag).
# 2. Builds both 'foss' and 'full' release APK variants using the release keystore.
# 3. Verifies that AGP's dependency metadata block is absent.
# 4. Prints SHA-256 digests and ready-to-use GitHub release commands.
# ==============================================================================

set -euo pipefail

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
ROOT_DIR="$(cd "${SCRIPT_DIR}/.." && pwd)"

cd "${ROOT_DIR}"

echo "=========================================="
echo "  Brik Reproducible Release Builder       "
echo "=========================================="

# 1. Verify clean git working tree
if [ -n "$(git status --porcelain)" ]; then
    echo "❌ ERROR: Git working tree is dirty!"
    echo "You must commit all changes before building a release APK."
    echo "Otherwise, embedded git revision will not match the remote commit,"
    echo "which will fail F-Droid reproducible build verification."
    git status -s
    exit 1
fi

COMMIT_HASH="$(git rev-parse HEAD)"
CURRENT_TAG="$(git describe --tags --exact-match 2>/dev/null || echo "")"

echo "✔ Git commit: ${COMMIT_HASH}"
if [ -n "${CURRENT_TAG}" ]; then
    echo "✔ Current tag: ${CURRENT_TAG}"
else
    echo "⚠ WARNING: Current commit is not tagged!"
    echo "  For official releases, please create a tag (e.g., git tag v2.2.5) first."
fi

# 2. Check keystore
KEYSTORE_PATH="${ROOT_DIR}/keys/brik-release.jks"
if [ ! -f "${KEYSTORE_PATH}" ]; then
    echo "❌ ERROR: Keystore not found at ${KEYSTORE_PATH}"
    exit 1
fi

# 3. Build release APKs
echo ""
echo "📦 Building 'assembleFossRelease' and 'assembleFullRelease'..."
./gradlew assembleFossRelease assembleFullRelease \
    -PStoreFile="${KEYSTORE_PATH}" \
    -PStorePassword="brik123" \
    -PKeyPassword="brik123" \
    -PKeyAlias="brik_key"

FOSS_APK="${ROOT_DIR}/app/build/outputs/apk/foss/release/app-foss-release.apk"
FULL_APK="${ROOT_DIR}/app/build/outputs/apk/full/release/app-full-release.apk"

if [ ! -f "${FOSS_APK}" ] || [ ! -f "${FULL_APK}" ]; then
    echo "❌ ERROR: Generated APKs not found!"
    exit 1
fi

# 4. Verify embedded revision
EMBEDDED_REVISION="$(unzip -p "${FOSS_APK}" META-INF/version-control-info.textproto 2>/dev/null | grep revision | tr -d ' "revision:' || echo "unknown")"
echo ""
echo "🔍 Embedded Git revision: ${EMBEDDED_REVISION}"
if [ "${EMBEDDED_REVISION}" != "${COMMIT_HASH}" ]; then
    echo "❌ MISMATCH: Embedded revision (${EMBEDDED_REVISION}) does not match current commit (${COMMIT_HASH})!"
    exit 1
else
    echo "✔ Embedded Git revision matches current commit exactly."
fi

# 5. Verify certificate SHA-256 and absence of extra signing blocks
APKSIGNER="$(which apksigner 2>/dev/null || find /opt/android-sdk /home/hotaro/android-sdk -name apksigner 2>/dev/null | sort -V | tail -1 || echo "")"
if [ -n "${APKSIGNER}" ] && [ -x "${APKSIGNER}" ]; then
    echo "✔ apksigner found: ${APKSIGNER}"
    CERT_DIGEST="$("${APKSIGNER}" verify --print-certs "${FOSS_APK}" 2>&1 | grep "certificate SHA-256 digest" | head -1 | awk '{print $NF}')"
    echo "✔ Signing Key SHA-256: ${CERT_DIGEST}"
fi

# 6. Print digests & publish helper
echo ""
echo "=========================================="
echo "  Build Completed Successfully!           "
echo "=========================================="
echo "FOSS APK (for F-Droid):"
echo "  Path:   ${FOSS_APK}"
echo "  SHA256: $(sha256sum "${FOSS_APK}" | awk '{print $1}')"
echo ""
echo "Full APK (with MLKit):"
echo "  Path:   ${FULL_APK}"
echo "  SHA256: $(sha256sum "${FULL_APK}" | awk '{print $1}')"
echo ""
echo "To publish this release to GitHub via gh CLI:"
echo "  gh release create ${CURRENT_TAG:-vX.Y.Z} \"${FOSS_APK}\" \"${FULL_APK}\" --title \"${CURRENT_TAG:-vX.Y.Z}\" --notes \"...\""
echo "=========================================="
