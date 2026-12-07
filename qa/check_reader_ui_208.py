#!/usr/bin/env python3
"""Exercise actual 208 paint/typography code with minimal Android geometry doubles.
Not a substitute for real Android Layout, native popup, font or Canvas rendering.
"""
from pathlib import Path
import subprocess,tempfile,xml.etree.ElementTree as ET
root=Path(__file__).resolve().parents[1]
j=root/'app/src/main/java/ru/reader/rsvp'
read=lambda n:(j/(n+'.java')).read_text()
s=read('SettingsActivity');r=read('ReaderActivity');c=read('ColorPickerUi');folder=read('DownloadFolderPicker')
reading=s.split('void drawRsvpSettings(){',1)[1].split('private void renderModeSelector',1)[0]
assert 'Общие настройки чтения' not in reading and 'Режимы чтения' not in reading
assert reading.index('drawTypographySettings();')<reading.index('drawAnnotationSettings();')<reading.index('readingSectionDivider();')<reading.index('modeSelector=col()')
assert 'Предпросмотр текста\\nМежстрочный интервал' in s
assert 'ReaderTypography.apply(preview,size,' in s and 'ReaderTypography.apply(item,size,lineSpacingPercent)' in r
assert 'spacing.setMax(150)' in s and 'int value=50+' in s and 'dp(36),dp(36),Gravity.CENTER' in s
fonts=s.split('private void fontDialog(View anchor)',1)[1].split('private void drawSelectedTab',1)[0]
for x in ['ListPopupWindow','Добавить шрифт TTF / OTF','isEnabled(int i){return i!=1;}','position==0','pickFont()','setOnItemLongClickListener','ReaderFontLibrary.preview','Удалить шрифт?']:assert x in fonts,x
assert 'options.add(0,new Choice("Пользовательский цвет…"' in c and 'options.add(1,new Choice("",0,0,false,false,null))' in c and 'isEnabled(int i){return options.get(i).action!=null;}' in c
assert 'drawAppearancePreview' not in s
for x in ['headerWithHelp("Цвет выделения")','headerWithHelp("Цвет обычных кнопок")','headerWithHelp("Цвет акцентных кнопок · Play, режимы"','Подсветка текста (Highlight)','Непрозрачность']:assert x not in s,x
assert 'addSampleWithHelp(selected,"Цвет выделения")' in s and 'addSampleWithHelp(sample,primary?' in s
for x in ['DrawerMenuStore.name(this,menuId)','DrawerMenuStore.icon(menuId,this)','DownloadFolderPicker.granted(this,key)','DownloadFolderPicker.displayTreePath(this,key)','DownloadFolderPicker.resolveDisplayTreePath(this,key','row.setOnClickListener(v->DownloadFolderPicker.choose(this,request,key))','addDownloadFolder("reading"','addDownloadFolder("comic"','addDownloadFolder("audio"']:assert x in s,x
assert 'VERIFY.execute(()->{String name=null;'  in folder and 'expected.equals(selected(activity,key))' in folder
assert 'put(key,ReaderTypography.complement(value))' in s
for key in ['sentence_highlight_opacity','tts_word_highlight_opacity','annotation_opacity','RsvpAppearance.PAUSE_OPACITY']:
 assert any('transparencySlider(' in line and key in line for line in s.splitlines()),key
assert 'Math.max(0,Math.min(100,prefs.getInt("annotation_opacity",38)))' in r
assert 'Math.max(0,Math.min(100,prefs.getInt("tts_word_highlight_opacity",100)))' in r
assert 'new BackgroundColorSpan(' not in r and 'word.useCanvas();span(word,from,to)' in r
assert 'extends ReaderHighlightTextView' in read('ReaderMarginMarksTextView') and 'wordView=new ReaderHighlightTextView(this)' in r
for icon in ['ic_reading_font_size','ic_reading_font','ic_reading_line_spacing']:
 x=ET.parse(root/'app/src/main/res/drawable'/f'{icon}.xml').getroot();assert x.attrib['{http://schemas.android.com/apk/res/android}width']=='24dp'
print('PASS: layout, menu-derived folders, help samples, font popup, first RGB option, transparency and highlight wiring (source)')
files={
'android/content/Context.java':'package android.content; public class Context {}',
'android/util/DisplayMetrics.java':'package android.util; public class DisplayMetrics {public float density=1f;}',
'android/content/res/Resources.java':'package android.content.res; public class Resources {public android.util.DisplayMetrics getDisplayMetrics(){return new android.util.DisplayMetrics();}}',
'android/graphics/Paint.java':'''package android.graphics;public class Paint { public int color; public static class FontMetrics {public float ascent=-12,descent=4;} public void setColor(int c){color=c;} public FontMetrics getFontMetrics(){return new FontMetrics();} public float getFontMetrics(FontMetrics f){f.ascent=-12;f.descent=4;return 16;} }''',
'android/graphics/Path.java':'package android.graphics; public class Path {public void reset(){}}',
'android/graphics/Rect.java':'package android.graphics; public class Rect {public int top=0,bottom=150;}',
'android/graphics/Canvas.java':'''package android.graphics;import java.util.*;public class Canvas {public final List<float[]> boxes=new ArrayList<>();public final List<Integer> colors=new ArrayList<>();public int save(){return 1;}public void restoreToCount(int n){}public void translate(float x,float y){}public boolean clipRect(float a,float b,float c,float d){return true;}public boolean getClipBounds(Rect r){return true;}public boolean clipPath(Path p){return true;}public void drawRect(float a,float b,float c,float d,Paint p){boxes.add(new float[]{a,b,c,d});colors.add(p.color);} }''',
'android/text/TextPaint.java':'package android.text;public class TextPaint extends android.graphics.Paint {public int bgColor;public void set(TextPaint p){bgColor=p.bgColor;}}',
'android/text/style/CharacterStyle.java':'package android.text.style;public abstract class CharacterStyle {public abstract void updateDrawState(android.text.TextPaint p);}',
'android/text/style/UpdateAppearance.java':'package android.text.style;public interface UpdateAppearance {}',
'android/text/style/MetricAffectingSpan.java':'package android.text.style;public abstract class MetricAffectingSpan extends CharacterStyle {public abstract void updateMeasureState(android.text.TextPaint p);}',
'android/text/Spanned.java':'package android.text;public interface Spanned extends CharSequence {<T>T[] getSpans(int a,int b,Class<T> cls);int getSpanStart(Object o);int getSpanEnd(Object o);int nextSpanTransition(int a,int b,Class cls);}',
'android/text/Layout.java':'''package android.text;import android.graphics.Path;public class Layout {public int getLineForVertical(int y){return Math.max(0,Math.min(2,y/50));}public int getLineStart(int l){return l*5;}public int getLineEnd(int l){return l*5+5;}public int getLineForOffset(int x){return Math.max(0,Math.min(2,x/5));}public int getLineVisibleEnd(int l){return l==2?15:l*5+4;}public int getLineBaseline(int l){return l*50+20;}public float getLineLeft(int l){return 0;}public float getLineRight(int l){return 100;}public void getSelectionPath(int a,int b,Path p){} }''',
'android/widget/TextView.java':'''package android.widget;import android.text.*;import android.graphics.*;import android.content.*;public class TextView {private CharSequence text="";public float extra,mult;public TextView(Context c){}public TextPaint getPaint(){return new TextPaint();}public android.content.res.Resources getResources(){return new android.content.res.Resources();}public void setLineSpacing(float e,float m){extra=e;mult=m;}public void setText(CharSequence t){text=t;}public CharSequence getText(){return text;}public Layout getLayout(){return new Layout();}public int getCompoundPaddingLeft(){return 0;}public int getCompoundPaddingRight(){return 0;}public int getTotalPaddingTop(){return 0;}public int getTotalPaddingBottom(){return 0;}public int getWidth(){return 150;}public int getHeight(){return 150;}public int getScrollX(){return 0;}public int getScrollY(){return 0;}protected void onDraw(Canvas c){} }''',
'ru/reader/rsvp/ReaderUi208Test.java':'''package ru.reader.rsvp;import android.content.*;import android.graphics.*;import android.text.*;import java.util.*;public class ReaderUi208Test {
static void check(boolean b,String m){if(!b)throw new AssertionError(m);}
static class Text implements Spanned {String s="aaaa\\nbbbb\\n     ";Map<Object,int[]> ranges=new LinkedHashMap<>();void add(Object o,int a,int b){ranges.put(o,new int[]{a,b});}public int length(){return s.length();}public char charAt(int i){return s.charAt(i);}public CharSequence subSequence(int a,int b){return s.substring(a,b);}public <T>T[] getSpans(int a,int b,Class<T> cl){ArrayList<T> out=new ArrayList<>();for(Object o:ranges.keySet()){int[] r=ranges.get(o);if(cl.isInstance(o)&&r[0]<b&&r[1]>a)out.add(cl.cast(o));}return out.toArray((T[])java.lang.reflect.Array.newInstance(cl,out.size()));}public int getSpanStart(Object o){return ranges.get(o)[0];}public int getSpanEnd(Object o){return ranges.get(o)[1];}public int nextSpanTransition(int a,int b,Class cl){return b;}}
public static void main(String[] args){
for(int p=0;p<=100;p++)check(ReaderTypography.complement(ReaderTypography.complement(p))==p,"opacity roundtrip");check(ReaderTypography.complement(38)==62&&ReaderTypography.complement(100)==0&&ReaderTypography.complement(0)==100,"old settings preserved");check(ReaderTypography.clampSpacing(1)==50&&ReaderTypography.clampSpacing(300)==200,"spacing bounds");for(int p=80;p<=200;p++)check(Math.abs(ReaderTypography.spacingMultiplier(p,50,12)-1.12f*p/100f)<.00001,"old layout formula");check(ReaderTypography.spacingMultiplier(50,80,8)*80+8>=79.99,"minimum font height");check(ReaderTypography.spacingMultiplier(50,16,12)==.56f,"small font may use full .50 setting");
ReaderHighlightTextView v=new ReaderHighlightTextView(new Context());ReaderTypography.apply(v,36,100);check(v.extra==12&&v.mult==1.12f,"shared typography");
Text t=new Text();ReaderBackgroundSpan sentence=new ReaderBackgroundSpan(0x80eac66b);t.add(sentence,0,15);ReaderWordHighlightSpan word=new ReaderWordHighlightSpan(0xffffdd00,100);word.useCanvas();t.add(word,0,4);t.add(new ReaderBackgroundSpan(0x00ffffff),0,4);v.setText(t);Canvas canvas=new Canvas();v.onDraw(canvas);check(canvas.boxes.size()==3,"two sentence rows plus word, no blank/transparent boxes");check(canvas.boxes.get(0)[1]==8&&canvas.boxes.get(0)[3]==24&&canvas.boxes.get(1)[1]==58&&canvas.boxes.get(1)[3]==74,"font bounds exclude 34px line gap");check(canvas.colors.get(2)==0xffffdd00,"word drawn on top");word.setOpacity(.5f);Canvas fading=new Canvas();v.onDraw(fading);check((fading.colors.get(2)>>>24)==128,"fade alpha");TextPaint paint=new TextPaint();sentence.updateDrawState(paint);word.updateDrawState(paint);check(paint.bgColor==0,"native full-line background disabled");ReaderWordHighlightSpan fallback=new ReaderWordHighlightSpan(0xffffdd00,50);fallback.updateDrawState(paint);check((paint.bgColor>>>24)==128,"legacy span fallback preserved");System.out.println("PASS: 101 opacity inversions, legacy spacing, safe minimum, simulated multiline baseline geometry, blank/transparent ranges and fade (Android doubles)");}}
'''}
with tempfile.TemporaryDirectory() as d:
 base=Path(d);paths=[]
 for name,body in files.items():
  p=base/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(body);paths.append(str(p))
 subprocess.run(['javac','--release','17','-encoding','UTF-8','-d',str(base),*paths,*[str(j/(n+'.java')) for n in ('ReaderTypography','ReaderHighlightTextView','ReaderBackgroundSpan','ReaderWordHighlightSpan')]],check=True)
 subprocess.run(['java','-cp',str(base),'ru.reader.rsvp.ReaderUi208Test'],check=True)
