#!/usr/bin/env python3
"""JVM tests for actual color/migration code, plus source wiring/layout assertions.
Native Android rendering, IME and dialogs require the Android build/device.
"""
from pathlib import Path
import subprocess,tempfile,re
root=Path(__file__).resolve().parents[1]
j=root/'app/src/main/java/ru/reader/rsvp'
source=lambda n:(j/(n+'.java')).read_text()
s=source('SettingsActivity');r=source('ReaderActivity');c=source('ColorPickerUi');ui=source('UiColorScheme')
reading=s.split('void drawRsvpSettings(){',1)[1].split('private void renderModeSelector',1)[0]
assert reading.index('drawTypographySettings();')<reading.index('drawAnnotationSettings();')<reading.index('readingSectionDivider();')<reading.index('modeSelector=col()')
assert 'Общие настройки чтения' not in reading and 'Режимы чтения' not in reading
mode=s.split('private void renderModeSettings(',1)[1].split('void drawHighlightSettings()',1)[0]
assert 'if(current==3){drawHighlightSettings();return;}' in mode and 'drawAnnotationSettings' not in mode
assert 'list=modeSettings;list.removeAllViews()' in mode and 'finally{list=outer;}' in mode
selector=s.split('private void renderModeSelector(',1)[1].split('private void renderModeSettings(',1)[0]
assert 'renderModeSelector(mode);renderModeSettings(mode);' in selector and 'draw();' not in selector
assert 'screenWidthDp<340' in s and 'fontScale>1.3f?2:4' in s
assert 'for(int start=0;start<4;start+=columns)' in s and 'new LinearLayout.LayoutParams(0,-2,1)' in s
assert 'annotation_color_'+ '"+i' in s and 'annotation_opacity' in s
assert 'ColorValue.hex(color)' in r and 'String[] names={"Жёлтый","Зелёный","Голубой","Розовый"' not in r
assert 'saveSelectionAnnotation(0x00000000,old.note)' in r and 'annotationStore.delete(old.id,bookAnnotationId())' in r
assert 'span(new BackgroundColorSpan(0x66ffc94e)' not in r
paused=r.split('}else if(mode==RSVP){',1)[1].split('}else if(mode==NORMAL',1)[0]
for key in ('rsvpAppearance.pauseBg','rsvpAppearance.pauseText','rsvpAppearance.pauseScale','rsvpAppearance.pauseOpacity'):assert key in paused,key
assert 'normalSelectText' not in paused and 'normalSelectScale' not in paused
assert 'rsvpAppearance.wordText==NO_COLOR?fg:rsvpAppearance.wordText' in r
assert 'rsvpAppearance.wordBg!=NO_COLOR' in r
assert 'ttsWordHighlightEnabled&&ttsWordHighlightColor!=NO_COLOR' in r and 'sentenceTo>sentenceFrom&&sentenceHighlightColor!=NO_COLOR' in r
assert '||!rsvpAppearance.equals(oldRsvpAppearance)' in r
for title in ['Цвет фона','Цвет текста','Цвет фоновых подложек','Цвет обычных кнопок','Цвет акцентных кнопок','Цвет выделения']:assert title in s
assert 'drawThemePicker();' in s and 'ReadingThemeCycle.apply(prefs,theme)' in s
for removed in ['void colorDialog(','void panelColorDialog(','void customFocusColor(','void uiCustomColorDialog(','void buttonColorDialog(']:assert removed not in s
for phrase in ['ListPopupWindow','setModal(true)','getWindowVisibleDisplayFrame','setHorizontalOffset','WRAP_CONTENT','setOnDismissListener','Пользовательский цвет…','Код цвета (HEX)','Красный (R)','Зелёный (G)','Синий (B)','bar.setMax(255)','setProgressTintList(tint)','setThumbTintList(tint)','ColorValue.parse','ColorValue.replaceChannel','syncing[0]','setEnabled(ok)','ScrollView','setNegativeButton("Отмена",null)']:assert phrase in c,phrase
assert 'RGB_CHANNEL_TAG.equals(v.getTag())' in ui and 'bar.setTag(UiColorScheme.RGB_CHANNEL_TAG)' in c
assert 'headerWithHelp("Wi-Fi облако")' in s and 'Передача книг через браузер компьютера' not in s and 'Подключение по постоянному паролю ·' not in s
assert 'постоянный пароль' in source('ActivityInfo') and 'двух передач файлов' in source('ActivityInfo')
assert 'dp(48),dp(48)' in s and 'setContentDescription("Справка: "+section)' in s
assert 'settingsScroll==restoredScroll' in s
print('PASS: common/mode layout, native dropdowns, four slots, independent RSVP/TTS, RGB callbacks/tint protection and Wi-Fi help wiring (source)')
# Compile the original core classes, using only small Android preference/color stand-ins.
# For UiColorScheme, extract its real color functions (the view APIs are not used in this JVM test).
block=ui[ui.index('    public static SharedPreferences prefs('):ui.index('    /** Outline-only selected state')]
# paletteSignature and tintProgress require Android UI classes; omit these two functions only.
block=block[:block.index('    /** Recreate a screen')]+block[block.index('    public static int success('):]
shared='''package android.content; public interface SharedPreferences {int getInt(String k,int d);String getString(String k,String d);boolean getBoolean(String k,boolean d);boolean contains(String k);Editor edit();interface Editor{Editor putInt(String k,int v);Editor putBoolean(String k,boolean v);Editor putString(String k,String v);void apply();}}'''
context='''package android.content; public class Context {public static final int MODE_PRIVATE=0;private final SharedPreferences p;public Context(SharedPreferences p){this.p=p;}public SharedPreferences getSharedPreferences(String name,int mode){return p;}}'''
color='''package android.graphics;public class Color {public static final int WHITE=0xffffffff,BLACK=0xff000000;public static int red(int c){return (c>>>16)&255;}public static int green(int c){return (c>>>8)&255;}public static int blue(int c){return c&255;}public static int rgb(int r,int g,int b){return 0xff000000|(r<<16)|(g<<8)|b;}}'''
harness='''package ru.reader.rsvp;
import android.content.*;import java.util.*;
public class ReaderSettings207Test {
 static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
 static class Prefs implements SharedPreferences {Map<String,Object> vals=new HashMap<>();public int getInt(String k,int d){return (Integer)vals.getOrDefault(k,d);}public String getString(String k,String d){return (String)vals.getOrDefault(k,d);}public boolean getBoolean(String k,boolean d){return (Boolean)vals.getOrDefault(k,d);}public boolean contains(String k){return vals.containsKey(k);}public Editor edit(){return new Editor(){Map<String,Object> delta=new HashMap<>();public Editor putInt(String k,int v){delta.put(k,v);return this;}public Editor putBoolean(String k,boolean v){delta.put(k,v);return this;}public Editor putString(String k,String v){delta.put(k,v);return this;}public void apply(){vals.putAll(delta);}};}}
 public static void main(String[] args){
  int count=0;
  for(int n=0;n<256;n++)for(int ch=0;ch<3;ch++){
   int col=ColorValue.rgb(15,77,182),changed=ColorValue.replaceChannel(col,ch,n);
   for(int k=0;k<3;k++)check(ColorValue.channel(changed,k)==(k==ch?n:ColorValue.channel(col,k)),"channel update");
   check(ColorValue.parse(ColorValue.hex(changed))==changed,"HEX roundtrip");count++;
  }
  Random random=new Random(207);for(int i=0;i<4096;i++){int v=0xff000000|random.nextInt(1<<24);check(ColorValue.parse(ColorValue.hex(v))==v,"random roundtrip");}
  check(ColorValue.parse("#000000")==0xff000000&&ColorValue.parse("FFFFFF")==0xffffffff,"black not none");
  check(ColorValue.parse("#e53935")==ColorValue.rgb(229,57,53),"red reference");
  check(ColorValue.parse("#1e88e5")==ColorValue.rgb(30,136,229),"blue reference");
  for(String bad:new String[]{"", "#FF", "#GG0000", "#12345678", "#00000-", "##000000"})check(ColorValue.parse(bad)==null,"bad hex accepted");
  check(ColorValue.rgb(-5,300,9)==0xff00ff09,"bounds");check(ColorValue.opacity(0xffffc94e,40)==0x66ffc94e,"old alpha preserved");check(ColorValue.opacity(0,100)==0,"none remains none");
  System.out.println("PASS: "+count+" channel edits, 4096 HEX round trips, black/none distinction, validation and opacity");
  Prefs p=new Prefs();p.edit().putInt("normal_select_text",0).putInt("normal_select_scale",143).apply();
  RsvpAppearance first=new RsvpAppearance(p);check(first.pauseText==0&&first.pauseScale==143&&first.pauseBg==0xffffc94e&&first.pauseOpacity==40,"migration");check(first.wordText==0&&first.wordBg==0,"default play appearance");
  p.edit().putInt("normal_select_text",0xff123456).putInt("normal_select_scale",175).apply();check(first.equals(new RsvpAppearance(p)),"normal preferences leaked into RSVP");
  p.edit().putInt(RsvpAppearance.WORD_TEXT,0xff000000).putInt(RsvpAppearance.PAUSE_BG,0).putInt(RsvpAppearance.PAUSE_SCALE,500).putInt(RsvpAppearance.PAUSE_OPACITY,-1).apply();RsvpAppearance next=new RsvpAppearance(p);
  check(next.wordText==0xff000000&&next.pauseBg==0&&next.pauseScale==180&&next.pauseOpacity==0&&!first.equals(next),"explicit values/reload");
  Prefs preset=new Prefs();preset.edit().putInt(RsvpAppearance.PAUSE_TEXT,0xff008800).apply();check(new RsvpAppearance(preset).pauseText==0xff008800,"preexisting value overwritten");
  System.out.println("PASS: actual RSVP migration, independence, preference reload, no-color and scale bounds (JVM preferences double)");
  Prefs q=new Prefs();Context ctx=new Context(q);q.edit().putInt("panel_color",0xff111111).putInt("button_color",0xff222222).putInt("button_accent_color",0xff333333).putString("ui_color_scheme","custom").putInt("ui_custom_accent",0xff444444).apply();
  check(UiColorScheme.neutral(ctx)==0xff111111,"button overrides panel");check(ReaderButtonColors.neutral(ctx,0)==0xff222222,"ordinary button");check(ReaderButtonColors.accent(ctx,0)==0xff333333,"accent button");check(UiColorScheme.accent(ctx)==0xff444444,"selection overrides");
  q.edit().putString("ui_color_scheme","theme").apply();check(UiColorScheme.accent(ctx)==0xff333333,"theme mode must follow accent button");
  q.edit().putInt("button_accent_color",0).putString("ui_color_scheme","warm").apply();check(ReaderButtonColors.accent(ctx,0)==UiColorScheme.accent(ctx),"default button follows scheme");
  System.out.println("PASS: independent explicit panel/ordinary/primary/selection colors and standard inheritance (actual palette functions)");
 }
}'''
with tempfile.TemporaryDirectory() as d:
 base=Path(d);files={ 'android/content/SharedPreferences.java':shared,'android/content/Context.java':context,'android/graphics/Color.java':color,'ru/reader/rsvp/UiColorScheme.java':'package ru.reader.rsvp;import android.content.*;import android.graphics.Color;public final class UiColorScheme {public static final String KEY_MODE="ui_color_scheme", KEY_CUSTOM="ui_custom_accent";'+block+'}', 'ru/reader/rsvp/ReaderSettings207Test.java':harness}
 paths=[]
 for name,body in files.items():
  p=base/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(body);paths.append(str(p))
 subprocess.run(['javac','--release','17','-encoding','UTF-8','-d',str(base),*paths,str(j/'ColorValue.java'),str(j/'RsvpAppearance.java'),str(j/'ReaderButtonColors.java')],check=True)
 subprocess.run(['java','-cp',str(base),'ru.reader.rsvp.ReaderSettings207Test'],check=True)
