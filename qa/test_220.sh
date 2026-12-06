#!/bin/sh
set -eu
ROOT=$(cd "$(dirname "$0")/.." && pwd)
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
javac -encoding UTF-8 -d "$T" "$ROOT/app/src/main/java/ru/reader/rsvp/EdgeVoiceList.java" "$ROOT/qa/Test220.java"
java -cp "$T" ru.reader.rsvp.Test220
