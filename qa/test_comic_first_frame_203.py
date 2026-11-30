from pathlib import Path
import re,json,subprocess
root=Path(__file__).resolve().parents[1]
s=(root/'app/src/main/java/ru/reader/rsvp/ComicReaderActivity.java').read_text()
part=s.split('html.append("function restoreWhenReady(',1)[1].split('// Native scrolls',1)[0]
part='html.append("function restoreWhenReady('+part
js=''.join(json.loads(m) for m in re.findall(r'html\.append\(("(?:[^"\\]|\\.)*")\);',part))
assert js.startswith('function restoreWhenReady') and 'img.decode()' in js
harness=r'''
const vm=require('vm'), assert=require('assert');
async function scenario(kind){
 let calls=[],events={},allow=true, frames=[],resolveDecode;
 let img={complete:kind!=='delayed',naturalWidth:kind==='broken'?0:800,naturalHeight:kind==='broken'?0:1200,loading:'lazy',decode:()=>new Promise(resolve=>resolveDecode=resolve),addEventListener:(name,fn)=>events[name]=fn};
 let c={pictures:()=>[img],restore:(...args)=>calls.push(['restore',...args]),requestAnimationFrame:fn=>frames.push(fn),ComicRestore:{canRestore:()=>allow,onImageReady:(...args)=>calls.push(['ready',...args]),onImageError:(...args)=>calls.push(['error',...args]),onPositionRestored:(...args)=>calls.push(['done',...args])}};c.window=c;
 vm.createContext(c);vm.runInContext(SOURCE,c);c.restoreWhenReady(11,0,0.2,7);c.restoreWhenReady(11,0,0.2,7);
 if(kind==='broken'){assert.deepStrictEqual(calls,[['error',7,0]]);return;}
 if(kind==='delayed'){assert.equal(calls.length,0);events.load();}
 assert.equal(img.loading,'eager');assert.equal(calls.length,0);assert(resolveDecode);
 if(kind==='cancelled')allow=false;
 resolveDecode();await Promise.resolve();while(frames.length)frames.shift()();
 if(kind==='cancelled')assert.equal(calls.length,0);
 else assert.deepStrictEqual(calls,[['ready',7,0,800,1200],['restore',11,0,0.2],['done',7]]);
}
(async()=>{for(const kind of ['ready','delayed','cancelled','broken'])await scenario(kind);console.log('PASS: actual restore JS waits for decode, acknowledges once, rejects cancelled or broken image (simulated DOM)')})().catch(e=>{console.error(e);process.exit(1)});
'''
subprocess.run(['node','-e','const SOURCE='+json.dumps(js)+';\n'+harness],check=True)
