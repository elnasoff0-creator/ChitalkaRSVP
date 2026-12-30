#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
p=app/src/main/java/ru/reader/rsvp
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
mkdir -p "$out/stubs/ru/reader/rsvp" "$out/stubs/android/content" "$out/classes"
printf 'package ru.reader.rsvp; final class EdgeSpeechQueue {static final int PLAY=0;}' > "$out/stubs/ru/reader/rsvp/EdgeSpeechQueue.java"
printf 'package android.content; public class Context {public SharedPreferences getSharedPreferences(String n,int m){return null;}}' > "$out/stubs/android/content/Context.java"
printf 'package android.content; public interface SharedPreferences {String getString(String n,String d);Editor edit();interface Editor{Editor putString(String k,String v);void apply();}}' > "$out/stubs/android/content/SharedPreferences.java"
printf 'package ru.reader.rsvp; final class R {static class drawable {static int ic_reader_selection_color,ic_reader_selection_copy,ic_reader_selection_note,ic_reader_selection_dictionary,ic_bookmark,ic_reader_quote,ic_translate,ic_reader_selection_speak;}}' > "$out/stubs/ru/reader/rsvp/R.java"
javac -encoding UTF-8 -d "$out/classes" $(find "$out/stubs" -name '*.java') "$p"/{BookChapterIndex,SentenceChunks,SentenceIndex,EdgeSentenceBoundary,EdgeSpeechSize,EdgeAdaptiveBlocks,EdgeSpeechLayout,EdgeSpeechSegments,EdgePrefetchPlanner,TranslationProtocol,TranslationGlossary,SelectionMenuStore}.java qa/TestTranslationAndAdaptive213.java
java -cp "$out/classes" ru.reader.rsvp.TestTranslationAndAdaptive213
