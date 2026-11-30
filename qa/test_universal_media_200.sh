#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
work=$(mktemp -d); trap 'rm -rf "$work"' EXIT
javac -encoding UTF-8 -d "$work" app/src/main/java/ru/reader/rsvp/UniversalMediaKind.java qa/TestUniversalMediaKind200.java
java -cp "$work" ru.reader.rsvp.TestUniversalMediaKind200
