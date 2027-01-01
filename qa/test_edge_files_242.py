"""Pure filter/sort JVM test, and Android source/resource integration contracts."""
from pathlib import Path
import subprocess,tempfile,xml.etree.ElementTree as ET,re
root=Path(__file__).resolve().parents[1]
j=root/'app/src/main/java/ru/reader/rsvp'
read=lambda name:(j/(name+'.java')).read_text()
with tempfile.TemporaryDirectory() as t:
    runner=Path(t)/'EdgeFiles242.java'
    runner.write_text("""package ru.reader.rsvp;
import java.util.*;
public class EdgeFiles242 {
 static void check(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args){
  int A=EdgeFileListPolicy.AUDIO,B=EdgeFileListPolicy.ALL,C=EdgeFileListPolicy.JSON;
  for(int mode:new int[]{A,B,C}){
   check(EdgeFileListPolicy.visible(true,false,false,false,true,mode));
   check(!EdgeFileListPolicy.visible(true,false,false,true,false,mode));
   check(!EdgeFileListPolicy.visible(false,true,false,false,true,mode));
   check(!EdgeFileListPolicy.visible(false,false,false,true,false,mode));
   check(EdgeFileListPolicy.visible(false,true,false,true,false,mode)==(mode!=C));
   check(EdgeFileListPolicy.visible(false,false,true,true,false,mode)==(mode!=A));
  }
  List<String> names=new ArrayList<>(Arrays.asList("Глава 10","Глава 2","Глава 101","Глава 1","Глава 99999999999999999999999999"));
  names.sort(EdgeFileListPolicy::compareNames);
  check(names.equals(Arrays.asList("Глава 1","Глава 2","Глава 10","Глава 101","Глава 99999999999999999999999999")));
  check(EdgeFileListPolicy.compareNames("001.mp3","010.mp3")<0);
  check(EdgeFileListPolicy.compareNames("2.mp3","10.mp3")<0);
  check(EdgeFileListPolicy.compareNames("same","same")==0);
 }
}""")
    subprocess.run(['javac','--release','17','-d',t,str(j/'EdgeFileListPolicy.java'),str(runner)],check=True)
    subprocess.run(['java','-cp',t,'ru.reader.rsvp.EdgeFiles242'],check=True)
b=read('EdgeSavedFilesBrowser');tabs=read('BrowserTabs');popup=read('PalettePopupMenu')
assert 'BrowserTabs.strip(host' in b and 'R.drawable.ic_save_local,R.drawable.ic_edge_cache' in b
assert 'tabs.addView' in b and 'root.addView(content' in b and 'BrowserTabs.panel(host)' in b
strip=tabs.split('private static HorizontalScrollView build(Context context,String[] names,int[] icons,boolean inline,',1)[1].split('static void fixedViewport',1)[0]
assert 'inline?inlineHeight(context):icons==null?52:56' in strip and 'line.addView(image' in strip and 'line.addView(label' in strip
assert 'chosen?activeTab(context,panel,accent):top(context,passive,14)' in strip and 'underline' not in strip
assert 'action("Назад"' not in b and 'JSON: скрыты' not in b and 'JSON: видны' not in b
assert 'AppToolbar.add(host,root' in b and 'toolbar.addView(manageIcon' in b and 'iconAction("Управление загрузками",R.drawable.ic_downloads,this::manage)' in b
assert 'private void manage(){if(!mutating)host.startActivity' in b and 'clearButton.setVisibility(cache?View.VISIBLE:View.GONE)' in b
assert 'textSelector("Фильтр файлов"' in b and 'Только аудиофайлы","Все файлы","Только JSON-файлы' in b
assert 'EdgeFileListPolicy.visible' in b and 'EdgeFileListPolicy.compareNames' in b
assert 'if(closed||request!=generation)return' in b and 'boolean back(){if(trail.isEmpty())return false;' in b
assert 'edgeBrowser.back()' in read('EdgeFileExplorerActivity')
assert 'dialogIcons' in b and 'R.drawable.ic_edge_file_audio' in b and 'R.drawable.ic_edge_file_json' in b
assert 'MediaPlayer' in b and 'ACTION_CREATE_DOCUMENT' in b and 'sameDocument' in b
clear=b.split('private void clearCache(){',1)[1].split('private void toast',1)[0]
assert 'DownloadOperationCoordinator.run' in clear and 'EdgeTTS' in clear and 'deleteSavedBook' not in clear and 'deleteChapter' not in clear
for label in ['Главы и загрузка','Подробнее / главы','Управление главами','Тома и главы','Управление загрузками','Список файлов','Мета, файлы и обложка']:
    switch=popup.split('case "'+label+'":',1)[1].split('return ',1)[1].split(';',1)[0]
    assert switch=='R.drawable.ic_downloads',label
res=root/'app/src/main/res/drawable'
ns='{http://schemas.android.com/apk/res/android}'
for name in ['ic_edge_cache','ic_edge_file_audio','ic_edge_file_json']:
    v=ET.parse(res/(name+'.xml')).getroot()
    assert v.tag=='vector' and v.get(ns+'viewportWidth')=='24' and v.get(ns+'viewportHeight')=='24'
    for icon in v.findall('path'):assert icon.get(ns+'pathData') and icon.get(ns+'strokeWidth')=='1.5'
for r in re.findall(r'R\.drawable\.(\w+)',b):assert (res/(r+'.xml')).is_file(),r
assert "versionCode 24400; versionName '1.11.244-beta'" in (root/'app/build.gradle').read_text()
print('PASS: natural ordering, filter scope and navigation; shared inline tabs, toolbar menu, cache guard and XML vectors (JVM and source contracts)')
