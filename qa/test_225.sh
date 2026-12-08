#!/bin/sh
set -eu
ROOT=$(cd "$(dirname "$0")/.." && pwd)
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT
javac --release 17 -encoding UTF-8 -d "$WORK" "$ROOT/app/src/main/java/ru/reader/rsvp/ReaderFullscreen.java" "$ROOT/app/src/main/java/ru/reader/rsvp/ReaderPageMath.java" "$ROOT/qa/Test225.java"
java -cp "$WORK" ru.reader.rsvp.Test225
