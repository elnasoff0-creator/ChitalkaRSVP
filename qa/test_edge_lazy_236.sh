#!/bin/bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
SRC="$ROOT/app/src/main/java/ru/reader/rsvp"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
javac -encoding UTF-8 -d "$TMP" "$SRC/SentenceChunks.java" "$SRC/EdgeSentenceBoundary.java" "$SRC/SentenceIndex.java" "$SRC/TtsSentenceHistory.java" "$ROOT/qa/TestLazyEdge236.java"
java -cp "$TMP" ru.reader.rsvp.TestLazyEdge236
python3 "$ROOT/qa/test_edge_lazy_236.py"
