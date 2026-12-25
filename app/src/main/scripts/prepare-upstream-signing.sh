#!/usr/bin/env bash
# One private signing identity for the new upstream update line. Never publish this asset publicly.
set -euo pipefail
umask 077
sign_dir="${RUNNER_TEMP:?}/upstream-signing"
mkdir -p "$sign_dir"
if [ -n "${LUDASHI_KEYSTORE_B64:-}" ]; then
    printf '%s' "$LUDASHI_KEYSTORE_B64" | base64 -d > "$sign_dir/upstream.p12"
    : "${LUDASHI_STORE_PASSWORD:?Set the signing password secret}"
else
    test "$(gh api "repos/$GITHUB_REPOSITORY" --jq .private)" = true || {
        echo 'Public source repositories must provide private signing secrets.' >&2; exit 1;
    }
    # Listing succeeds before deciding the identity does not exist. A network/permission failure
    # must never be mistaken for a missing key and silently generate a replacement.
    tag=$(gh api --paginate "repos/$GITHUB_REPOSITORY/releases?per_page=100" --jq '.[] | select(.tag_name=="upstream-signing") | .tag_name')
    if [ -z "$tag" ]; then
        echo 'Existing upstream signing identity is missing. Restore it or configure the signing secrets.' >&2
        exit 1
    fi
    gh release download upstream-signing --repo "$GITHUB_REPOSITORY" --dir "$sign_dir" \
        --pattern upstream.p12 --pattern password.txt
    LUDASHI_STORE_PASSWORD=$(cat "$sign_dir/password.txt")
fi
echo "::add-mask::$LUDASHI_STORE_PASSWORD"
# Check the certificate before compiling or publishing an APK. Passing the
# password through the environment also keeps it out of process arguments.
export LUDASHI_STORE_PASSWORD
certificate="$sign_dir/certificate.der"
keytool -exportcert -keystore "$sign_dir/upstream.p12" \
    -storepass:env LUDASHI_STORE_PASSWORD -alias upstream -file "$certificate" >/dev/null
actual=$(sha256sum "$certificate" | cut -d' ' -f1)
expected=e870d1c67cd197d13c52bc187632b9bbeff233d5abe0fb81a2833bf8f74a55ef
if [ "$actual" != "$expected" ]; then
    echo 'Upstream signing certificate does not match the established update identity.' >&2
    exit 1
fi
{
    echo "LUDASHI_KEYSTORE_PATH=$sign_dir/upstream.p12"
    echo "LUDASHI_STORE_PASSWORD=$LUDASHI_STORE_PASSWORD"
} >> "${GITHUB_ENV:?}"
