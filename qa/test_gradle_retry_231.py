#!/usr/bin/env python3
"""Offline behavior tests for Gradle network retry workflow."""
from pathlib import Path
import os
import subprocess
import tempfile

SCRIPT = Path(__file__).with_name('build_release_with_retry.sh')
WORKFLOW = Path(__file__).resolve().parents[1] / '.github/workflows/release.yml'


def run_case(outputs, expected_code, expected_calls):
    with tempfile.TemporaryDirectory() as td:
        d = Path(td)
        (d / 'gradle').write_text('''#!/usr/bin/env python3
import os, sys
from pathlib import Path
p = Path(os.environ['FAKE_GRADLE_CALLS'])
n = int(p.read_text() or '0') if p.exists() else 0
p.write_text(str(n+1))
responses = os.environ['FAKE_GRADLE_RESPONSES'].split('@@@')
response = responses[min(n, len(responses)-1)]
print(response, flush=True)
sys.exit(0 if response == 'BUILD SUCCESSFUL' else 1)
''')
        (d / 'gradle').chmod(0o755)
        env = dict(os.environ, PATH=f'{td}:{os.environ["PATH"]}',
                   FAKE_GRADLE_CALLS=str(d/'count'),
                   FAKE_GRADLE_RESPONSES='@@@'.join(outputs),
                   GRADLE_BUILD_RETRY_DELAYS='0 0 0 0 0 0 0',
                   GRADLE_BUILD_MAX_ATTEMPTS='4')
        result = subprocess.run(['bash', str(SCRIPT)], env=env, capture_output=True, text=True, timeout=20)
        count = int((d/'count').read_text())
        assert (result.returncode == 0) == (expected_code == 0), (result.stdout, result.stderr)
        assert count == expected_calls, (count, expected_calls, result.stdout)


def main():
    assert 'run: bash qa/build_release_with_retry.sh' in WORKFLOW.read_text()
    run_case(['BUILD SUCCESSFUL'], 0, 1)
    run_case(['Received status code 429 from server: Too Many Requests', 'BUILD SUCCESSFUL'], 0, 2)
    run_case(['Received status code 503 from server', 'Connection reset', 'BUILD SUCCESSFUL'], 0, 3)
    run_case(['error: cannot find symbol'], 1, 1)
    run_case(['Could not find com.example:unknown:0.0.0'], 1, 1)
    run_case(['Received status code 429 from server: Too Many Requests']*4, 1, 4)
    print('PASS: Gradle CI retry only for transient failures; fast fail for compiler/missing dependency')


if __name__ == '__main__':
    main()
