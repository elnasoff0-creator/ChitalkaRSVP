"""Exercise the actual release workflow tag guards without signing secrets."""
from pathlib import Path
import subprocess, re
root=Path(__file__).resolve().parents[1]
version=(root/'app/build.gradle').read_text()
name=re.search(r"versionName '([^']+)'",version).group(1)
code=int(re.search(r'versionCode (\d+)',version).group(1))
assert (name,code)==('1.11.244-beta',24400)
workflow=(root/'.github/workflows/release.yml').read_text()
# Run the actual shell checks from both stages, not a separately implemented predicate.
signing=workflow.split('          base_version="${app_version%%-*}"',1)[1].split('          release_apk=',1)[0]
signing='base_version="${app_version%%-*}"\n'+signing
publishing=workflow.split('          apk_version="${RELEASE_APK#ChitalkaRSVP-v}"',1)[1].split('          if gh release view',1)[0]
publishing='apk_version="${RELEASE_APK#ChitalkaRSVP-v}"\n'+publishing
for tag,expected in [('v1.11.244-beta',True),('v1.11.244',True),('v1.11.243-beta',False),('v1.11.243',False),('v1.11.242-beta',False),('v1.11.242',False),('v1.11.241-beta',False),('v1.11.241',False),('v1.11.240-beta',False),('v1.11.240',False),('v1.11.239-beta',False),('v1.11.239',False),('v1.11.238-beta',False),('v1.11.238',False),('v1.11.237-beta',False),('v1.11.237',False),('v1.11.236-beta',False),('v1.11.236',False),('v1.11.235-beta',False),('v1.11.235',False),('v1.11.234-beta',False),('v1.11.234',False),('v1.11.229-beta',False),('v1.11.229',False),('v1.11.228-beta',False),('v1.11.228',False),('v1.11.227-beta',False),('v1.11.227',False),('v1.11.226-beta',False),('v1.11.226',False),('v1.11.225-beta',False),('v1.11.225',False),('v1.11.224-beta',False),('v1.11.223-beta',False),('v1.11.234-beta\u2060',False),('v1.11.222-beta',False),('v1.11.221-beta',False),('v1.11.204-beta-hotfix',False),('v1.11.233-beta-hotfix',False),('v1.11.2340-beta',False)]:
 for script,setup in [(signing,f'app_version={name}; GITHUB_REF=refs/tags/{tag}; GITHUB_REF_NAME={tag}\n'),(publishing,f'RELEASE_APK=ChitalkaRSVP-v{name}.apk; tag={tag}\n')]:
  p=subprocess.run(['bash','-euo','pipefail','-c',setup+script],capture_output=True,text=True)
  assert (p.returncode==0)==expected,(tag,p.returncode,p.stdout,p.stderr)
 print('PASS:',tag,'accepted' if expected else 'rejected','in both stages')
assert '1.11.244-beta' in (root/'README.md').read_text()
log=(root/'app/src/main/java/ru/reader/rsvp/ReaderDiagnosticLog.java').read_text()
assert '1.11.244-beta' in log and 'PROChitalka-v1.11.244-log-' in log
assert 'v204|' in (root/'app/src/main/java/ru/reader/rsvp/EdgeSpeechTextTransform.java').read_text(), 'cache mapping version must not change'
print('PASS: manifest, README, log version and unchanged timing map format')
