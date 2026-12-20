#!/usr/bin/env bash
# Pass the UDID of a booted simulator. Run after xcodegen generate.
set -euo pipefail
device=${1:?Pass a booted simulator UDID}
cd -- "$(dirname -- "$0")/.."
case "$(xcrun simctl ui "$device" appearance)" in
    *light*) original=light ;;
    *dark*) original=dark ;;
    *) echo "Could not read the simulator appearance." >&2; exit 1 ;;
esac
trap 'xcrun simctl ui "$device" appearance "$original"' EXIT
TEST_RUNNER_RECI_LIVE_APPEARANCE=1 NSUnbufferedIO=YES xcodebuild test \
    -scheme Reci -destination "platform=iOS Simulator,id=$device" \
    -parallel-testing-enabled NO \
    -only-testing:ReciUITests/ShareAppUITests/testAutoPreviewMatchesItsAppliedSurfaceUnderAnOppositeOverride |
(
    count=0
    while IFS= read -r line; do
        printf '%s\n' "$line"
        case "$line" in
            *"Switch simulator appearance to light") style=light ;;
            *"Switch simulator appearance to dark") style=dark ;;
            *) continue ;;
        esac
        xcrun simctl ui "$device" appearance "$style"
        count=$((count + 1))
    done
    [[ $count -eq 2 ]]
)
