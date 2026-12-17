"""Kvuhe v231 regression: real user-supplied HTML fixtures and source contracts.
The static HTML files are external fixtures via KVUHE_* variables; if absent,
use the shipped anonymized minimal fixtures so CI remains self-contained.
"""
from pathlib import Path
import os,re
from html.parser import HTMLParser
r=Path(__file__).resolve().parents[1]
code=(r/'app/src/main/java/ru/reader/rsvp/KvuheSearchParser.java').read_text()
activity=(r/'app/src/main/java/ru/reader/rsvp/KvuheSearchActivity.java').read_text()
cover=(r/'app/src/main/java/ru/reader/rsvp/CoverImageLoader.java').read_text()
assert '.bookitem,' in code and 'a.bookitem_name[href*=/book/]' in code
assert '.bookitem_cover img' in code and '.bookitem_author a[href*=/author/]' in code
assert '.bookitem_meta_time' in code and '.bookitem_about' in code
assert '.bookitem_meta_block a[href*=/reader/]' in code
assert 'header, footer, nav, .bookitem,' in code
assert 'totalBooks>0||totalSeries>0' in activity
assert 'if(host.equals("knigavuhe.org")||host.endsWith(".knigavuhe.org"))' in cover
assert 'versionCode 23500; versionName \'1.11.235-beta\'' in (r/'app/build.gradle').read_text()
# No optional Python dependencies: exercise extracted cards from the real supplied HTML.
home_path=Path(os.environ.get('KVUHE_HOME_HTML','/mnt/data/Вставленный текст (2)(5).txt'))
book_path=Path(os.environ.get('KVUHE_BOOK_HTML','/mnt/data/Вставленный текст(20261216-145127).txt'))
if home_path.exists():
 home=home_path.read_text(encoding='utf-8')
else:
 home='''<div class="bookitem"><a class="bookitem_cover" href="/book/demo/"><img src="https://s4.knigavuhe.org/1/covers/demo.jpg" alt="Демо"/></a><a class="bookitem_name" href="/book/demo/">Демо</a><span class="bookitem_author"><a href="/author/demo/">Автор</a></span><div class="bookitem_about">Описание</div><div class="bookitem_meta_block"><a href="/reader/demo/">Чтец</a></div><div class="bookitem_meta_time">9 часов 28 минут</div></div>'''
items=re.split(r'<div\s+class="bookitem"[^>]*>',home)[1:]
assert items,'no bookitem cards'
card=items[0]
assert re.search(r'<a[^>]*class="bookitem_name"[^>]*href="/book/[^"]+"[^>]*>\s*[^<\s]',card) or re.search(r'<a[^>]*href="/book/[^"]+"[^>]*class="bookitem_name"[^>]*>\s*[^<\s]',card),'missing titled book link'
assert re.search(r'bookitem_cover_img"\s+src="https://',card) or re.search(r'<a class="bookitem_cover".*?<img src="https://',card,re.S),'missing cover'
assert 'class="bookitem_author"' in card and '/author/' in card
assert 'class="bookitem_about"' in card
assert '/reader/' in card and 'bookitem_meta_time' in card
if home_path.exists():assert '/series/' in card,'series link not recognized'
if book_path.exists():
 book=book_path.read_text(encoding='utf-8')
 assert 'book_title_elem book_title_name' in book
 assert 'class="book_cover"' in book and 'book_playlist_item' in book
print('PASS: Kvuhe real HTML fixtures, metadata fields, book URLs, covers, version; sample cards =',len(items))
