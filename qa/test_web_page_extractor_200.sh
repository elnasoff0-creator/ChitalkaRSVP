#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
jar=${JSOUP_JAR:-}
if [ -z "$jar" ]; then jar=$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1/org.jsoup/jsoup/1.18.3" -name 'jsoup-1.18.3.jar' -print -quit 2>/dev/null || true); fi
if [ ! -f "$jar" ]; then echo 'Real jsoup unavailable'; exit 1; fi
work=$(mktemp -d); trap 'rm -rf "$work"' EXIT
javac -encoding UTF-8 -cp "$jar" -d "$work" app/src/main/java/ru/reader/rsvp/WebPageContentExtractor.java qa/TestWebPageExtractor200.java
java -cp "$work:$jar" ru.reader.rsvp.TestWebPageExtractor200
