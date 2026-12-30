#!/usr/bin/env python3
"""Regression: archive snapshot and partial Edge range cache cannot share local name.

This source-level guard supplements (but does not replace) Android javac.
"""
from pathlib import Path
import re
root = Path(__file__).resolve().parents[1]
service = (root / 'app/src/main/java/ru/reader/rsvp/EdgeStreamingService.java').read_text(encoding='utf-8')
assert re.search(r'java\.util\.Map<Integer,EdgeArchiveLayoutIndex\.Entry>\s+saved\s*=', service), 'local archive layout index missing'
assert re.search(r'ArrayList<SentenceChunks\.Chunk>\s+savedRange\s*=\s*EdgeGroupIndexCache\.read\(', service), 'range-cache local must be uniquely named'
assert 'if(savedRange!=null)' in service and 'prefix=savedRange;' in service
assert not re.search(r'ArrayList<SentenceChunks\.Chunk>\s+saved\s*=', service), 'shadowing archive snapshot variable saved'
print('PASS: Edge openBook archive snapshot and range-cache locals are distinct')
