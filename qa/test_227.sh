#!/usr/bin/env bash
set -eu
cd "$(dirname "$0")/.."
w=$(mktemp -d); trap 'rm -rf "$w"' EXIT
src=app/src/main/java/ru/reader/rsvp
javac -encoding UTF-8 -d "$w" "$src/ReaderTextNormalization.java" "$src/ReaderTextReanchor.java" "$src/ReadingWordMap.java" "$src/BookChapterIndex.java" "$src/BookChunkIndex.java" qa/Test227.java
java -cp "$w" ru.reader.rsvp.Test227
