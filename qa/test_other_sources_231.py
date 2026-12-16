"""Regressions for RanobeLIB, Ranobes and MangaLib source integration (offline)."""
from pathlib import Path
r=Path(__file__).resolve().parents[1]
src=r/'app/src/main/java/ru/reader/rsvp'
def source(name):return (src/(name+'.java')).read_text(encoding='utf-8')
m=source('MangaLibApi');ui=source('MangaLibSearchActivity');rnb=source('RanobesApi');lib=source('RanobeLibApi')
checks={
 'MangaLib trusted image URLs': 'static String coverForTitle(JSONObject obj,String slug)' in m and 'RanobeLibCoverUrls.normalize(value)' in m,
 'MangaLib search cover populated': 'new Title(slug,title,coverForTitle(o,slug))' in m,
 'MangaLib detail cover populated': 'new Title(slug,name,coverForTitle(meta,slug))' in m,
 'MangaLib image shown in search UI': 'for(MangaLibApi.Title t:found)addTitleCard(t)' in ui and 'CoverImageLoader.show(cover,title.cover,false)' in ui,
 'MangaLib card opens chapter list': 'card.setOnClickListener(v->loadChapters(title))' in ui,
 'Ranobes alternate HTML selectors': '.shortstory__title a[href]' in rnb and '#dle-content .shortstory' in rnb,
 'Ranobes image preference': '.cover img[data-src]' in rnb,
 'Ranobes named title fallback': 'if(name.isEmpty()){' in rnb,
 'RanobeLIB correct site and anti-WAF headers': '.header("Site-Id","3")' in lib and '.header("Referer","https://ranobelib.me/")' in lib,
 'MangaLib correct site and anti-WAF headers': '.header("Site-Id","1")' in m and '.header("Referer","https://mangalib.me/")' in m,
 'MangaLib invalid image origins blocked': 'RanobeLibCoverUrls.normalize' in m,
 'MangaLib chapter image origins allowlisted': 'if(!allowedImage(original.toString()))' in m,
}
for label,ok in checks.items():
 if not ok: raise AssertionError(label)
print(f'PASS: {len(checks)} offline source-integrity checks for Ranobes, RanobeLIB and MangaLib')
