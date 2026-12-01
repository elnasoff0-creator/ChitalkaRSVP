"""Targeted Java type regression; uses small API doubles, not an Android build."""
from pathlib import Path
import re
import subprocess
import tempfile

root = Path(__file__).resolve().parents[1]
java = root / 'app/src/main/java/ru/reader/rsvp'
reader = (java / 'ReaderActivity.java').read_text(encoding='utf-8')
session = (java / 'TranslatedBookSession.java').read_text(encoding='utf-8')
imports = '\n'.join(re.findall(r'^import android\.(?:content|text)\.\*;', reader, re.M))
assert imports.count('import ') == 2, 'Expected both Android wildcard imports'
copy = re.search(r'(android\.content\.ClipboardManager cb=.*?setPrimaryClip\(ClipData\.newPlainText\(.*?\)\);)', reader).group(1).replace('item.value','value')
write = re.search(r'(?:private )?static void write\(File file,(\w+) value\)', session).group(1)
assert write == 'String'
call = re.search(r'write\(mapping,metadata[^;]*\);', session).group()
assert 'android.content.ClipboardManager cb=(android.content.ClipboardManager)' in copy
assert call == 'write(mapping,metadata.toString());'
with tempfile.TemporaryDirectory() as temp:
    p = Path(temp)
    files = {
        'android/content/ClipboardManager.java': 'package android.content; public class ClipboardManager { public void setPrimaryClip(ClipData d) {} }',
        'android/content/ClipData.java': 'package android.content; public class ClipData { public static ClipData newPlainText(CharSequence label, CharSequence text) { return new ClipData(); } }',
        'android/text/ClipboardManager.java': 'package android.text; public class ClipboardManager {}',
        'org/json/JSONObject.java': 'package org.json; public class JSONObject { @Override public String toString() { return "{}"; } }',
    }
    for path, content in files.items():
        f = p / path
        f.parent.mkdir(parents=True, exist_ok=True)
        f.write_text(content, encoding='utf-8')
    def compile_sample(statement, mapping):
        (p / 'Hotfix.java').write_text(imports + '\nimport java.io.File; import org.json.JSONObject;\nclass Hotfix {\n'
          'static final String CLIPBOARD_SERVICE="clipboard"; Object getSystemService(String key){return null;}\n'
          'void copy(String value){' + statement + '}\n'
          'static void write(File file,' + write + ' value) {}\n'
          'void persist(File mapping,JSONObject metadata){' + mapping + '}\n}', encoding='utf-8')
        return subprocess.run(['javac', '--release', '17', '-encoding', 'UTF-8', '-d', str(p / 'classes'), *[str(f) for f in p.rglob('*.java')]], capture_output=True, text=True)
    old = compile_sample(copy.replace('android.content.ClipboardManager', 'ClipboardManager'), 'write(mapping,metadata);')
    assert old.returncode != 0 and 'ambiguous' in old.stderr and 'incompatible types' in old.stderr, old.stderr
    print('PASS: negative control reproduces ambiguous ClipboardManager and JSONObject/String mismatch')
    fixed = compile_sample(copy, call)
    assert fixed.returncode == 0, fixed.stderr
    print('PASS: corrected expressions compile with Java 17 language/API target (isolated API doubles)')
