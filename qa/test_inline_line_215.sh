#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
D=$(mktemp -d); trap 'rm -rf "$D"' EXIT
P=app/src/main/java/ru/reader/rsvp
javac -encoding UTF-8 -d "$D" "$P/InlineLineGeometry.java" "$P/ArchiveSwipeMath.java" qa/TestInlineLine215.java
java -cp "$D" ru.reader.rsvp.TestInlineLine215
