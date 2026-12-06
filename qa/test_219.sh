#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
T="$(mktemp -d)"; trap 'rm -rf "$T"' EXIT
mkdir -p "$T/src/android/content" "$T/src/org/json" "$T/src/ru/reader/rsvp" "$T/classes"
cat > "$T/src/android/content/SharedPreferences.java" <<'JAVA'
package android.content;
public interface SharedPreferences {String getString(String key,String def);}
JAVA
cat > "$T/src/org/json/JSONArray.java" <<'JAVA'
package org.json;
public class JSONArray { public int length(){return 0;} public JSONObject optJSONObject(int i){return null;} public JSONArray optJSONArray(int i){return null;} public long optLong(int i,long d){return d;} public int optInt(int i,int d){return d;} public JSONArray put(Object v){return this;} }
JAVA
cat > "$T/src/org/json/JSONObject.java" <<'JAVA'
package org.json;
public class JSONObject {public JSONObject(){} public JSONObject(String s){} public JSONObject optJSONObject(String k){return null;} public JSONArray optJSONArray(String k){return null;} public String optString(String k){return "";} public String optString(String k,String def){return def;} public long optLong(String k,long d){return d;} public int optInt(String k){return 0;} public JSONObject put(String k,Object v){return this;} }
JAVA
cat > "$T/src/ru/reader/rsvp/EdgeAudioManager.java" <<'JAVA'
package ru.reader.rsvp;
class EdgeAudioManager {static String key(String s,String voice,String rate){return s+voice+rate;}}
JAVA
javac -encoding UTF-8 -d "$T/classes" "$T/src/android/content/SharedPreferences.java" \
 "$T/src/org/json/JSONArray.java" "$T/src/org/json/JSONObject.java" \
 "$T/src/ru/reader/rsvp/EdgeAudioManager.java" \
 "$ROOT/app/src/main/java/ru/reader/rsvp/EdgeWordTimings.java" \
 "$ROOT/app/src/main/java/ru/reader/rsvp/EdgeSpeechTextTransform.java" \
 "$ROOT/app/src/main/java/ru/reader/rsvp/EdgeSpeechSize.java" \
 "$ROOT/app/src/main/java/ru/reader/rsvp/SentenceChunks.java" \
 "$ROOT/app/src/main/java/ru/reader/rsvp/EdgeSentenceBoundary.java" \
 "$ROOT/app/src/main/java/ru/reader/rsvp/EdgeReadestPolicy.java" \
 "$ROOT/app/src/main/java/ru/reader/rsvp/EdgePcmMemory.java" \
 "$ROOT/qa/Test219.java"
java -cp "$T/classes" ru.reader.rsvp.Test219
