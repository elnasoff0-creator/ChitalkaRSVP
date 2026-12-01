#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
w=$(mktemp -d); trap 'rm -rf "$w"' EXIT
src=app/src/main/java/ru/reader/rsvp
javac -encoding UTF-8 -d "$w" "$src/TextDocumentReader.java" "$src/BookChapterIndex.java" qa/TestTextDocuments212.java
java -cp "$w" ru.reader.rsvp.TestTextDocuments212
