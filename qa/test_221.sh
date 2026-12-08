#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
D=$(mktemp -d);trap 'rm -rf "$D"' EXIT
J=app/src/main/java/ru/reader/rsvp
mkdir -p "$D/src/android/app" "$D/src/android/view" "$D/src/ru/reader/rsvp"
printf '%s\n' 'package android.app;public class Activity{}' > "$D/src/android/app/Activity.java"
printf '%s\n' 'package android.view;public class View{}' > "$D/src/android/view/View.java"
printf '%s\n' 'package ru.reader.rsvp;import android.app.Activity;import android.view.View;class UiNavigationSheet {interface IndexChoice{void onSelect(int i);}static void showModes(Activity a,int m,IndexChoice c){}static void showActions(Activity a,View v,String t,String[] s,int[] x,IndexChoice c){}static void showActions(Activity a,View v,String t,String[] s,int[] x,java.util.function.IntSupplier[] counts,IndexChoice c){}}' > "$D/src/ru/reader/rsvp/UiNavigationSheet.java"
python3 - "$D/src/ru/reader/rsvp/R.java" <<'PY'
from pathlib import Path
import re,sys
names=sorted(set(re.findall(r'R.drawable.(\w+)',Path('app/src/main/java/ru/reader/rsvp/ReaderSheets.java').read_text())))
Path(sys.argv[1]).write_text('package ru.reader.rsvp;class R{static class drawable{'+''.join('static final int '+n+'='+str(i+1)+';' for i,n in enumerate(names))+'}}')
PY
javac --release 17 -encoding UTF-8 -d "$D" $(find "$D/src" -name '*.java') "$J/ReaderFontWeight.java" "$J/NumericSettingMath.java" "$J/ReaderSheets.java" qa/Test221.java
java -cp "$D" ru.reader.rsvp.Test221
