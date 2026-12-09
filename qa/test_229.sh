#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
T=$(mktemp -d)
trap 'rm -rf "$T"' EXIT
javac -encoding UTF-8 -d "$T" app/src/main/java/ru/reader/rsvp/ReaderPositionController.java qa/Test229.java
java -cp "$T" ru.reader.rsvp.Test229
