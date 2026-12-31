#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
TMP="$(mktemp -d)"
trap 'rm -rf "$TMP"' EXIT
mkdir -p "$TMP/src/ru/reader/rsvp" "$TMP/classes"
python3 - "$ROOT/app/src/main/java/ru/reader/rsvp/EdgeStreamingService.java" "$TMP/src/ru/reader/rsvp/TestEdgeSaveContract.java" <<'PY'
import re, sys
from pathlib import Path
source = Path(sys.argv[1]).read_text(encoding="utf-8")
pattern = r'try\{saved=EdgeSpeechFiles\.saveMapped\(job\.folder,\s*job\.speech\.cacheKey\(voiceNameAtRequest,rateAtRequest\),clip\.text,\s*mp3,metadata,job\.timings,file->job\.speech\.storeTimings\(file,metadata\)\);.*?\}'
match = re.search(pattern, source, re.S)
if not match:
    raise SystemExit("FAIL: EdgeSpeechFiles.saveMapped completion handler not found")
statement = source[match.start():source.index("catch(Exception e){failed=e.getMessage();}",match.start())].strip()
code = '''package ru.reader.rsvp;
import java.io.File;
import java.util.List;
class TestEdgeSaveContract {
  static class Speech { String cacheKey(String voice,String rate){return "stable-key";} List<EdgeWordTimings.Word> aligned(List<EdgeWordTimings.Boundary> a){return java.util.Collections.emptyList();} void storeTimings(File file,List<EdgeWordTimings.Boundary> marks){} }
  static class Job { String bookId="book"; File folder; Speech speech=new Speech(); List<EdgeWordTimings.Word> timings=java.util.Collections.emptyList(); }
  static class Clip { String key, text; int start,end; }
  static class EdgeCommitJournal { static void record(File folder,int start,int end,String key){} }
  static class DownloadChangeBus { static void publish(String id){} }
  static class EdgeAutoArchive { static void changed(Object c,String bookId,File f,int start,String voice){} }
  static Object getApplicationContext(){return null;}
  static class DownloadsRepository {static void storeEdgeMeta(File f,String u,String t,int w){}}
  static String savedBookTitle="book";static int savedBookWords=10;
  static class EdgeAudioManager { static void invalidate(File folder) {} }
  static void save(Job job,Clip clip,byte[] mp3,List<EdgeWordTimings.Boundary> metadata){
    File saved=null;
    String failed=null;
    String voiceNameAtRequest="v",rateAtRequest="r";
    %s
    catch(Exception e){failed=e.getMessage();}
  }
}
''' % statement
Path(sys.argv[2]).write_text(code, encoding="utf-8")
PY
cat > "$TMP/src/ru/reader/rsvp/EdgeWordTimings.java" <<'JAVA'
package ru.reader.rsvp;
import java.io.File;
import java.util.List;
class EdgeWordTimings {
 static class Boundary {}
 static class Word {}
 static void store(File file,String text,List<Boundary> marks) {}
 static void storeAligned(File file,String text,List<Word> words) {}
}
JAVA
javac -encoding UTF-8 -d "$TMP/classes" \
  "$TMP/src/ru/reader/rsvp/EdgeWordTimings.java" \
  "$TMP/src/ru/reader/rsvp/TestEdgeSaveContract.java" \
  "$ROOT/app/src/main/java/ru/reader/rsvp/EdgeAudioFormat.java" \
  "$ROOT/app/src/main/java/ru/reader/rsvp/EdgeSpeechFiles.java"
echo "PASS: stable request identity used for EdgeStreamingService cache commit"
