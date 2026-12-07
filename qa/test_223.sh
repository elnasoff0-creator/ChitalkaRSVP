#!/bin/sh
set -eu
ROOT=$(cd "$(dirname "$0")/.." && pwd)
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT
javac --release 17 -encoding UTF-8 -d "$WORK" \
  "$ROOT/app/src/main/java/ru/reader/rsvp/ReaderScrollControls.java" \
  "$ROOT/qa/Test223.java"
java -cp "$WORK" ru.reader.rsvp.Test223
