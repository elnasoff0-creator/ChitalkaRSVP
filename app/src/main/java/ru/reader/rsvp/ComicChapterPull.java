package ru.reader.rsvp;

/** Edge-only gesture for both chapter display modes; injected into the local reader HTML. */
final class ComicChapterPull {
    private ComicChapterPull(){}
    static final String SCRIPT =
        "function installChapterPull(mode,token){\n" +
        "  var pages=document.getElementById('pages'), armed=false, locked=false, fired=false, startX=0,startY=0,started=0,pull=0,swiped=false,last=null,hint=null,lastExtent=1;\n" +
        "  if(!pages)return;\n" +
        "  function zoomed(){return window.visualViewport&&Math.abs(window.visualViewport.scale-1)>.02;}\n" +
        "  function atEnd(){\n" +
        "    var imgs=pictures();last=imgs.length?imgs[imgs.length-1]:null;\n" +
        "    if(!last||!last.complete||!last.naturalWidth||zoomed())return false;\n" +
        "    if(mode===0)return pages.scrollWidth-pages.clientWidth-pages.scrollLeft<=2;\n" +
        "    var el=document.scrollingElement||document.documentElement;\n" +
        "    return el.scrollHeight-el.clientHeight-el.scrollTop<=2;\n" +
        "  }\n" +
        "  function threshold(){return Math.max(72,Math.min(140,(mode===0?window.innerWidth:window.innerHeight)*.22));}\n" +
        "  function showHint(ready){\n" +
        "    if(!hint){hint=document.createElement('div');hint.setAttribute('aria-hidden','true');hint.style.cssText='position:fixed;left:50%;bottom:16px;transform:translateX(-50%);z-index:1000;pointer-events:none;padding:9px 14px;border-radius:20px;background:#233746;color:white;font:14px sans-serif;text-align:center;max-width:85vw;box-shadow:0 2px 6px #0003';document.body.appendChild(hint);}\n" +
        "    hint.textContent=ready?'Отпустите — следующая глава':'Потяните дальше — следующая глава';hint.style.display='block';\n" +
        "  }\n" +
        "  function reset(animate){\n" +
        "    if(last){last.style.transition=animate?'transform 160ms ease-out':'';last.style.transform='';last.style.transformOrigin='';}\n" +
        "    if(hint)hint.style.display='none';armed=false;locked=false;pull=0;\n" +
        "  }\n" +
        "  window.addEventListener('touchstart',function(e){\n" +
        "    if(e.touches.length!==1||fired){reset(false);return;}\n" +
        "    reset(false);swiped=false;armed=atEnd();\n" +
        "    if(armed){startX=e.touches[0].clientX;startY=e.touches[0].clientY;started=Date.now();lastExtent=Math.max(1,(mode===0?last.offsetWidth:last.offsetHeight)||(mode===0?window.innerWidth:window.innerHeight));}\n" +
        "  },{passive:true});\n" +
        "  window.addEventListener('touchmove',function(e){\n" +
        "    if(!armed||fired)return;\n" +
        "    if(e.touches.length!==1||zoomed()){reset(true);return;}\n" +
        "    var dx=startX-e.touches[0].clientX,dy=startY-e.touches[0].clientY,forward=mode===0?dx:dy,cross=Math.abs(mode===0?dy:dx);\n" +
        "    if(!locked){if(Math.abs(forward)<5&&cross<5)return;if(forward<=0||forward<cross*1.3){reset(true);return;}locked=true;swiped=true;}\n" +
        "    pull=Math.max(0,forward);\n" +
        "    if(!e.cancelable){reset(true);return;}e.preventDefault();\n" +
        "    var displacement=Math.min(40,pull*.25),stretch=1+Math.min(.035,pull*.00023,displacement*.8/lastExtent);\n" +
        "    last.style.transition='none';last.style.transformOrigin='left top';\n" +
        "    last.style.transform=mode===0?'translateX('+(-displacement)+'px) scaleX('+stretch+')':'translateY('+(-displacement)+'px) scaleY('+stretch+')';\n" +
        "    showHint(pull>=threshold());\n" +
        "  },{passive:false});\n" +
        "  window.addEventListener('touchend',function(e){\n" +
        "    var go=armed&&locked&&swiped&&!fired&&!zoomed()&&e.touches.length===0&&pull>=threshold()&&Date.now()-started>=160;\n" +
        "    reset(true);\n" +
        "    if(go&&window.ComicRestore){fired=true;ComicRestore.onNextChapter(token,mode);setTimeout(function(){fired=false},600);}\n" +
        "  },{passive:true});\n" +
        "  window.addEventListener('touchcancel',function(){reset(true);},{passive:true});\n" +
        "}\n";
}
