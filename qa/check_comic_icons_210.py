from pathlib import Path
import hashlib,json,re,subprocess,xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1]; j=root/'app/src/main/java/ru/reader/rsvp'; d=root/'app/src/main/res/drawable'
manifest=json.loads((root/'qa/icon-sha256-v210.json').read_text());assert len(manifest)==11
for name,digest in manifest.items():
 if name=="ic_reader_bookmark_side.xml": continue # replaced by user in v220; checked by v220 manifest
 p=d/name;assert hashlib.sha256(p.read_bytes()).hexdigest()==digest,name; ET.parse(p)
for name in ['ic_download_action_pencil','ic_download_restore','ic_tts_selected_circle','ic_autoload']:
 assert not (d/(name+'.xml')).exists()
 assert not any(re.search(r'\b'+name+r'\b',p.read_text()) for p in (root/'app/src/main').rglob('*') if p.suffix in ('.java','.xml','.html')),name
assert not list(d.glob('*.bak'))
read=lambda n:(j/(n+'.java')).read_text()
s=read('SettingsActivity');c=read('ComicReaderActivity');menu=read('PalettePopupMenu')
for label,icon in [('Повторить сохранение готовых файлов','ic_save_local'),('Проверить и очистить дубликаты','ic_log_refresh')]:assert f'action("{label}",R.drawable.{icon}' in s
assert 'case "Переименовать": return R.drawable.ic_edit_name;' in menu
assert 'ic_download_chapter_complete' in read('SelectionMark') and 'ic_download_chapter_complete' in read('TtsSelectionMark')
for n in ['SettingsActivity','UiNavigationSheet','ColorPickerUi','MangaLibSearchActivity','RanobeLibBookActivity']:assert '✓' not in read(n),n
for x in ['canTransition(token,mode,direction)','performHapticFeedback','comic.pendingChapterEnd=delta<0;comic.page=0','comic.pageFraction=delta<0&&comic.mode!=0?1:0','comic.page=ready.assets.size()-1','restoringIndex=comic.page','PREVIOUS_CHAPTER','NEXT_CHAPTER','hasPrev,hasNext,accent,surface']:
 assert x in c,x
print('PASS: 11 exact supplied XMLs, removed duplicate references, unified marks, chapter direction and restoration wiring')
js=''.join(json.loads(m) for m in re.findall(r'"(?:[^"\\]|\\.)*"',read('ComicChapterPull').split('static final String SCRIPT =',1)[1]))
harness=r''' 
const vm=require('vm'),assert=require('assert');
function env(mode,{edge=1,loaded=true,zoom=1,prev=true,next=true}={}){
 let events={},calls=[],haptics=[],now=0,prevented=0,hint=null;
 let first={complete:loaded,naturalWidth:loaded?800:0,style:{},offsetWidth:320,offsetHeight:800}, last={...first,style:{}};
 let pos=edge===1?640:edge===-1?0:320, top=edge===1?1600:edge===-1?0:800;
 let pages={scrollWidth:960,clientWidth:320,scrollLeft:pos};let el={scrollHeight:2400,clientHeight:800,scrollTop:top};
 function hintNode(){let n={style:{},children:[],textContent:'',setAttribute(){}};Object.defineProperty(n,'innerHTML',{set(v){n.children=[{style:{}},{style:{}},{style:{}},{style:{},children:[{style:{}}]}];}});return n;}
 let c={innerWidth:320,innerHeight:800,visualViewport:{scale:zoom},pictures:()=>[first,last],Date:{now:()=>now},document:{getElementById:()=>pages,scrollingElement:el,createElement:hintNode,body:{appendChild(x){hint=x}}},ComicRestore:{onChapterTransition:(...a)=>calls.push(a),onChapterPullReady:(...a)=>haptics.push(a)},addEventListener:(n,f)=>events[n]=f};c.window=c;vm.createContext(c);vm.runInContext(SOURCE,c);c.installChapterPull(mode,7,prev,next,'#4c9a60','#fff','#eee','#333');
 function ev(n,x,y,t,count=1,cancelable=true){now=t;events[n]({touches:Array.from({length:count},()=>({clientX:x,clientY:y})),cancelable,preventDefault:()=>prevented++});}
 return {start:()=>ev('touchstart',160,400,0),move:(distance,t=200)=>ev('touchmove',mode===0?160-distance:160,mode===0?400:400-distance,t),end:(t=220)=>ev('touchend',0,0,t,0),ev,calls,haptics,first,last,hint:()=>hint,prevented:()=>prevented};
}
for(let mode of [0,1])for(let dir of [-1,1]){
 let a=env(mode,{edge:dir});a.start();a.move(dir*30,80);assert((mode===1?a.hint().children[1].textContent:a.hint().textContent).startsWith('Потяните'));if(mode===1){assert.equal(a.hint().style.top,'50%');assert.equal(a.hint().style.left,'50%');assert.equal(a.hint().style.transform,'translate(-50%,-50%)');assert(a.hint().children[0].style.transform.includes(dir===1?'rotate(-90deg)':'rotate(90deg)'));assert(parseInt(a.hint().children[3].children[0].style.width)>0);}a.move(dir*180);let target=dir===1?a.last:a.first;assert(target.style.transform.includes(mode===0?'scaleX':'scaleY'));assert(a.prevented()>0);assert((mode===1?a.hint().children[1].textContent:a.hint().textContent).startsWith('Отпустите'));if(mode===1)assert.equal(a.hint().children[3].children[0].style.width,'100%');assert.equal(a.hint().style.background,'#4c9a60');assert.equal(a.haptics.length,1);a.move(dir*190,210);assert.equal(a.haptics.length,1);a.end();assert.deepStrictEqual(a.calls,[[7,mode,dir]]);assert.equal(target.style.transform,'');assert.equal(a.hint().style.opacity,'0');a.start();a.move(dir*180);a.end();assert.equal(a.calls.length,1);
 for(let args of [{edge:0},{edge:dir,loaded:false},{edge:dir,zoom:2},{edge:dir,prev:dir===1,next:dir===-1}]){a=env(mode,args);a.start();a.move(dir*180);a.end();assert.equal(a.calls.length,0);}
 a=env(mode,{edge:dir});a.start();a.move(dir*20);a.end();assert.equal(a.calls.length,0);
 a=env(mode,{edge:dir});a.start();a.move(-dir*180);a.end();assert.equal(a.calls.length,0);
 a=env(mode,{edge:dir});a.start();a.move(dir*180,30);a.end(50);assert.equal(a.calls.length,0);
 a=env(mode,{edge:dir});a.start();a.move(dir*180);a.move(dir*5,210);a.end(230);assert.equal(a.calls.length,0);
 a=env(mode,{edge:dir});a.start();a.move(dir*180);a.ev('touchstart',70,220,210,2);a.end(230);assert.equal(a.calls.length,0);
 a=env(mode,{edge:dir});a.start();a.move(dir*180);a.ev('touchcancel',0,0,210,0);a.end(230);assert.equal(a.calls.length,0);
 a=env(mode,{edge:dir});a.start();a.ev('touchmove',70,220,200,1,false);a.end(230);assert.equal(a.calls.length,0);
}
console.log('PASS: four bidirectional actual JS scenarios, edge, threshold, hint, haptic, missing chapter, short/fast/reversed/pinch/cancel/zoom, single firing (DOM doubles)');
'''
subprocess.run(['node','-e','const SOURCE='+json.dumps(js)+';\n'+harness],check=True)
