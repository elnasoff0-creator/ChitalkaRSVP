#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
D=$(mktemp -d); trap 'rm -rf "$D"' EXIT
J=app/src/main/java/ru/reader/rsvp
javac --release 17 -encoding UTF-8 -d "$D" "$J/EdgeReadestPolicy.java" "$J/LibTitleSlug.java" "$J/RanobeLibCoverUrls.java" qa/TestReadest217.java qa/TestRanobeLibCoverUrls.java
java -cp "$D" ru.reader.rsvp.TestReadest217
java -cp "$D" ru.reader.rsvp.TestRanobeLibCoverUrls
