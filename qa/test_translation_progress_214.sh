#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
p=app/src/main/java/ru/reader/rsvp
out=$(mktemp -d);trap 'rm -rf "$out"' EXIT
javac --release 17 -encoding UTF-8 -d "$out" "$p"/{BookChapterIndex,ReadingWordMap,BookChunkIndex,TranslationBlockPlan}.java qa/TestTranslationProgress214.java
java -cp "$out" ru.reader.rsvp.TestTranslationProgress214
