#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
D=$(mktemp -d); trap 'rm -rf "$D"' EXIT
P=app/src/main/java/ru/reader/rsvp
javac -encoding UTF-8 -d "$D" "$P/InlineLineGeometry.java" "$P/AnchoredMenuGeometry.java" qa/TestUi216.java
java -cp "$D" ru.reader.rsvp.TestUi216
