#!/usr/bin/env bash
# Retry only transient upstream dependency/download errors. Never mask build failures.
set -euo pipefail

MAX_ATTEMPTS="${GRADLE_BUILD_MAX_ATTEMPTS:-4}"
case "$MAX_ATTEMPTS" in
  ''|*[!0-9]*) echo 'Invalid GRADLE_BUILD_MAX_ATTEMPTS' >&2; exit 2 ;;
esac
if (( MAX_ATTEMPTS < 1 || MAX_ATTEMPTS > 8 )); then
  echo 'GRADLE_BUILD_MAX_ATTEMPTS must be 1..8' >&2
  exit 2
fi

RETRY_DELAYS="${GRADLE_BUILD_RETRY_DELAYS:-25 60 120 180 240 300 360}"
read -r -a DELAYS <<< "$RETRY_DELAYS"
for delay in "${DELAYS[@]}"; do
  case "$delay" in ''|*[!0-9]*) echo 'Invalid retry delay' >&2; exit 2;; esac
done

for (( attempt=1; attempt<=MAX_ATTEMPTS; attempt++ )); do
  log_file="$(mktemp)"
  echo "::group::Gradle release build: attempt $attempt/$MAX_ATTEMPTS"
  set +e
  gradle --no-daemon --max-workers=2 --console=plain :app:assembleRelease 2>&1 | tee "$log_file"
  result="${PIPESTATUS[0]}"
  set -e
  echo '::endgroup::'
  if (( result == 0 )); then
    rm -f "$log_file"
    echo 'Gradle release APK build completed.'
    exit 0
  fi

  # Only retry temporary transport/server failures. Compilation or QA failures should fail fast.
  if ! grep -Eiq '(^|[^0-9])(HTTP[[:space:]]*)?(429|502|503|504)([^0-9]|$)|Too Many Requests|Connection reset|Connection timed out|Read timed out|Remote host terminated|No route to host|Temporary failure in name resolution|Received fatal alert: internal_error' "$log_file"; then
    echo "::error::Gradle failed with a non-transient error on attempt $attempt; no retry." >&2
    rm -f "$log_file"
    exit "$result"
  fi

  if (( attempt == MAX_ATTEMPTS )); then
    echo "::error::Gradle dependency repositories are still unavailable after $MAX_ATTEMPTS attempts." >&2
    rm -f "$log_file"
    exit "$result"
  fi

  delay_index=$((attempt - 1))
  delay="${DELAYS[$delay_index]:-360}"
  echo "::warning::Transient dependency repository error. Retry $((attempt + 1))/$MAX_ATTEMPTS in ${delay}s."
  rm -f "$log_file"
  sleep "$delay"
done
