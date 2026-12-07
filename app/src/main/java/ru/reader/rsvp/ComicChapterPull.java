package ru.reader.rsvp;

/** Bidirectional boundary pull, local reader HTML only. */
final class ComicChapterPull {
    private ComicChapterPull(){}
    static final String SCRIPT =
        "function installChapterPull(mode,token,hasPrev,hasNext,accent,ink,surface,surfaceInk){\n" +
        "  var pages=document.getElementById('pages'), armed=false, locked=false, fired=false, startX=0,startY=0,started=0,pull=0,dir=0,first=false,last=false,target=null,hint=null,parts=null,extent=1,readyBefore=false;\n" +
        "  if(!pages)return;\n" +
        "  function zoomed(){return window.visualViewport&&Math.abs(window.visualViewport.scale-1)>.02;}\n" +
        "  function edges(){\n" +
        "    var el=mode===0?pages:(document.scrollingElement||document.documentElement);\n" +
        "    var pos=mode===0?el.scrollLeft:el.scrollTop, max=mode===0?el.scrollWidth-el.clientWidth:el.scrollHeight-el.clientHeight;\n" +
        "    first=pos<=2;last=max-pos<=2;\n" +
        "  }\n" +
        "  function threshold(){return Math.max(72,Math.min(140,(mode===0?window.innerWidth:window.innerHeight)*.22));}\n" +
        "  function available(){return dir===1?hasNext:hasPrev;}\n" +
        "  function showHint(ready){\n" +
        "    if(!hint){hint=document.createElement('div');hint.setAttribute('aria-hidden','true');hint.style.cssText='position:fixed;z-index:1000;pointer-events:none;padding:9px 14px;border-radius:20px;font:14px sans-serif;text-align:center;max-width:85vw;box-shadow:0 2px 6px #0003;transition:opacity 160ms ease,background-color 120ms ease';document.body.appendChild(hint);}\n" +
        "    hint.style.left=mode===1?'50%':dir===1?'auto':'10px';hint.style.right=mode===0&&dir===1?'10px':'auto';\n" +
        "    hint.style.top='50%';hint.style.bottom='auto';\n" +
        "    hint.style.transform=mode===1?'translate(-50%,-50%)':'translateY(-50%)';\n" +
        "    hint.style.background=ready&&available()?accent:surface;hint.style.color=ready&&available()?ink:surfaceInk;\n" +
        "    var name=dir===1?'следующая глава':'предыдущая глава';\n" +
        "    if(mode===1&&available()){\n" +
        "      var ratio=Math.min(1,pull/threshold()),pct=Math.round(ratio*100);if(!ready)pct=Math.min(99,pct);\n" +
        "      hint.style.width='min(232px,85vw)';hint.style.boxSizing='border-box';hint.style.padding='14px 16px';hint.style.borderRadius='17px';\n" +
        "      if(!parts){hint.innerHTML='<div style=\"margin:auto;width:32px;height:32px;transition:transform 80ms ease-out\"><svg viewBox=\"0 0 24 24\" width=\"32\" height=\"32\" fill=\"none\" stroke=\"currentColor\" stroke-width=\"2.5\" stroke-linecap=\"round\" stroke-linejoin=\"round\"><path d=\"M4 5 L11 12 L4 19 M12 5 L19 12 L12 19\"/></svg></div><div style=\"font-weight:600;margin-top:8px\"></div><div style=\"margin-top:4px\"></div><div style=\"height:5px;border-radius:4px;margin:12px auto 0;background:rgba(127,127,127,.3);overflow:hidden\"><div style=\"height:100%;border-radius:4px\"></div></div>';parts=hint.children;}\n" +
        "      var rotation=dir===1?-90:90,shift=dir===1?-4*ratio:4*ratio;parts[0].style.color=ready?ink:accent;parts[0].style.transform='translateY('+shift+'px) rotate('+rotation+'deg)';\n" +
        "      parts[1].textContent=ready?'Отпустите':'Потяните дальше';parts[2].textContent=dir===1?'Следующая глава':'Предыдущая глава';\n" +
        "      parts[3].children[0].style.width=pct+'%';parts[3].children[0].style.background=ready?ink:accent;\n" +
        "    }else{parts=null;hint.textContent=!available()?(dir===1?'Последняя глава':'Первая глава'):(ready?'Отпустите — ':'Потяните дальше — ')+name;}\n" +
        "    hint.style.opacity=String(Math.min(1,pull/24));hint.style.display='block';\n" +
        "  }\n" +
        "  function reset(animate){\n" +
        "    if(target){target.style.transition=animate?'transform 160ms ease-out':'';target.style.transform='';target.style.transformOrigin='';}\n" +
        "    if(hint)hint.style.opacity='0';armed=false;locked=false;pull=0;dir=0;readyBefore=false;target=null;\n" +
        "  }\n" +
        "  window.addEventListener('touchstart',function(e){\n" +
        "    if(e.touches.length!==1||fired){reset(false);return;}\n" +
        "    reset(false);if(zoomed())return;edges();armed=first||last;\n" +
        "    if(armed){startX=e.touches[0].clientX;startY=e.touches[0].clientY;started=Date.now();}\n" +
        "  },{passive:true});\n" +
        "  window.addEventListener('touchmove',function(e){\n" +
        "    if(!armed||fired)return;\n" +
        "    if(e.touches.length!==1||zoomed()){reset(true);return;}\n" +
        "    var dx=startX-e.touches[0].clientX,dy=startY-e.touches[0].clientY,forward=mode===0?dx:dy,cross=Math.abs(mode===0?dy:dx);\n" +
        "    if(!locked){\n" +
        "      if(Math.abs(forward)<5&&cross<5)return;\n" +
        "      if(Math.abs(forward)<cross*1.3||forward===0){reset(true);return;}\n" +
        "      dir=forward>0?1:-1;if((dir===1&&!last)||(dir===-1&&!first)){reset(true);return;}\n" +
        "      var imgs=pictures();target=imgs.length?imgs[dir===1?imgs.length-1:0]:null;\n" +
        "      if(!target||!target.complete||!target.naturalWidth){reset(true);return;}\n" +
        "      extent=Math.max(1,(mode===0?target.offsetWidth:target.offsetHeight)||(mode===0?window.innerWidth:window.innerHeight));locked=true;\n" +
        "    }\n" +
        "    pull=Math.max(0,forward*dir);\n" +
        "    if(!e.cancelable){reset(true);return;}e.preventDefault();\n" +
        "    var displacement=40*(1-Math.exp(-pull/120)),stretch=1+Math.min(.035,pull*.00023,displacement*.8/extent),shift=-dir*displacement;\n" +
        "    target.style.transition='none';target.style.transformOrigin=dir===1?'left top':mode===0?'right top':'left bottom';\n" +
        "    target.style.transform=mode===0?'translateX('+shift+'px) scaleX('+stretch+')':'translateY('+shift+'px) scaleY('+stretch+')';\n" +
        "    var ready=pull>=threshold()&&Date.now()-started>=160;\n" +
        "    if(ready&&available()&&!readyBefore&&window.ComicRestore&&ComicRestore.onChapterPullReady){ComicRestore.onChapterPullReady(token,mode,dir);}\n" +
        "    readyBefore=ready&&available();showHint(ready);\n" +
        "  },{passive:false});\n" +
        "  window.addEventListener('touchend',function(e){\n" +
        "    var go=armed&&locked&&!fired&&!zoomed()&&e.touches.length===0&&pull>=threshold()&&Date.now()-started>=160&&available(),direction=dir;\n" +
        "    reset(true);\n" +
        "    if(go&&window.ComicRestore){fired=true;ComicRestore.onChapterTransition(token,mode,direction);}\n" +
        "  },{passive:true});\n" +
        "  window.addEventListener('touchcancel',function(){reset(true);},{passive:true});\n" +
        "}\n";
}
