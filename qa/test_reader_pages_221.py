"""Exercise production page math and RecyclerView subclass using Android doubles.
Not a substitute for Android compilation, native layout or instrumented UI tests.
"""
from pathlib import Path
import subprocess,tempfile
root=Path(__file__).resolve().parents[1];j=root/'app/src/main/java/ru/reader/rsvp'
files={
'android/content/Context.java':'package android.content; public class Context {public android.content.res.Resources getResources(){return new android.content.res.Resources();}}',
'android/content/res/Resources.java':'package android.content.res; public class Resources{public android.util.DisplayMetrics getDisplayMetrics(){return new android.util.DisplayMetrics();}}',
'android/util/DisplayMetrics.java':'package android.util; public class DisplayMetrics{public float density=1;public int heightPixels=600;}',
'android/os/Build.java':'package android.os; public class Build{public static class VERSION{public static final int SDK_INT=35;}}',
'android/os/Bundle.java':'package android.os; public class Bundle{}',
'android/graphics/Rect.java':'''package android.graphics;public class Rect{public int left,top,right,bottom;public Rect(){this(0,0,0,0);}public Rect(int a,int b,int c,int d){set(a,b,c,d);}public void set(int a,int b,int c,int d){left=a;top=b;right=c;bottom=d;}public boolean contains(int x,int y){return x>=left&&x<right&&y>=top&&y<bottom;}}''',
 'android/graphics/Bitmap.java':'package android.graphics;public class Bitmap{int w,h;public enum Config{ARGB_8888}public static Bitmap createBitmap(int w,int h,Config c){Bitmap b=new Bitmap();b.w=w;b.h=h;return b;}public int getWidth(){return w;}public int getHeight(){return h;}public boolean isRecycled(){return false;}}',
'android/graphics/RectF.java':'package android.graphics;public class RectF{public RectF(float a,float b,float c,float d){}}',
'android/graphics/Paint.java':'package android.graphics;public class Paint{public static final int ANTI_ALIAS_FLAG=1,FILTER_BITMAP_FLAG=2;public Paint(int f){}public void setShader(Shader s){}}',
'android/graphics/Shader.java':'package android.graphics;public class Shader{public enum TileMode{CLAMP}}',
'android/graphics/LinearGradient.java':'package android.graphics;public class LinearGradient extends Shader{public LinearGradient(float a,float b,float c,float d,int x,int y,TileMode t){}public LinearGradient(float a,float b,float c,float d,int[] x,float[] y,TileMode t){}}',
'android/graphics/Path.java':'package android.graphics;public class Path{public void moveTo(float x,float y){}public void lineTo(float x,float y){}public void quadTo(float a,float b,float c,float d){}public void close(){}}',
'android/animation/Animator.java':'package android.animation;public class Animator{}',
'android/animation/AnimatorListenerAdapter.java':'package android.animation;public class AnimatorListenerAdapter{public void onAnimationEnd(Animator a){}}',
'android/view/VelocityTracker.java':'package android.view;public class VelocityTracker{public static VelocityTracker obtain(){return new VelocityTracker();}public void addMovement(MotionEvent e){}public void computeCurrentVelocity(int units){}public float getXVelocity(int pointer){return 0;}public void recycle(){}}',
'android/graphics/Canvas.java':'''package android.graphics;public class Canvas{public Canvas(){}public Canvas(Bitmap b){}public void drawColor(int c){}public void scale(float x,float y){}public void drawBitmap(Bitmap b,Rect src,RectF dst,Paint p){}public void drawRect(float a,float b,float c,float d,Paint p){}public void drawPath(Path p,Paint paint){}public boolean clipRect(float a,float b,float c,float d){bottom=(int)d;return true;}public int bottom;public float translation;public int save(){return 1;}public boolean clipRect(int a,int b,int c,int d){bottom=d;return true;}public void translate(float x,float y){translation=x;}public void restoreToCount(int n){}}''',
'android/animation/ValueAnimator.java':'''package android.animation;public class ValueAnimator extends Animator{public static int starts;AnimatorListenerAdapter listener;public void addListener(AnimatorListenerAdapter a){listener=a;}public static boolean enabled=true;float v;Update u;interface Dummy{}public interface Update{void onAnimationUpdate(ValueAnimator a);}public static boolean areAnimatorsEnabled(){return enabled;}public static ValueAnimator ofFloat(float... v){ValueAnimator a=new ValueAnimator();a.v=v[0];return a;}public void setDuration(long n){}public void addUpdateListener(Update u){this.u=u;}public Object getAnimatedValue(){return v;}public void start(){starts++;if(u!=null)u.onAnimationUpdate(this);if(listener!=null)listener.onAnimationEnd(this);}public void cancel(){if(listener!=null)listener.onAnimationEnd(this);}}''',
'android/text/Layout.java':'''package android.text;public class Layout{public int getLineCount(){return 100;}public int getLineTop(int i){return i*35;}public int getLineBottom(int i){return (i+1)*35;}}''',
'android/view/View.java':'''package android.view;import android.content.*;public class View{public static final int VISIBLE=0;public int w=400,h=600,x,y;public Object tag;public boolean clickable,longClickable;public boolean isClickable(){return clickable;}public boolean isLongClickable(){return longClickable;}Context c;public View(Context c){this.c=c;}public android.content.res.Resources getResources(){return c.getResources();}public int getWidth(){return w;}public int getHeight(){return h;}public int getBottom(){return y+h;}public int getVisibility(){return VISIBLE;}public Object getTag(){return tag;}public void invalidate(){}public void requestLayout(){}protected void onSizeChanged(int w,int h,int ow,int oh){}protected void onDetachedFromWindow(){}public boolean dispatchTouchEvent(MotionEvent e){return true;}public boolean onKeyDown(int key,KeyEvent e){return false;}public boolean performAccessibilityAction(int a,android.os.Bundle b){return false;}}''',
'android/view/ViewGroup.java':'''package android.view;import android.content.*;import android.graphics.*;import java.util.*;public class ViewGroup extends View{public List<View> children=new ArrayList<>();public ViewGroup(Context c){super(c);}public int getChildCount(){return children.size();}public View getChildAt(int i){return children.get(i);}public void offsetDescendantRectToMyCoords(View v,Rect r){r.left+=v.x;r.right+=v.x;r.top+=v.y;r.bottom+=v.y;}protected void dispatchDraw(Canvas c){} }''',
'android/view/ViewConfiguration.java':'package android.view;public class ViewConfiguration{public static ViewConfiguration get(android.content.Context c){return new ViewConfiguration();}public int getScaledTouchSlop(){return 8;}public static int getLongPressTimeout(){return 500;}}',
'android/view/MotionEvent.java':'''package android.view;public class MotionEvent{public static final int ACTION_DOWN=0,ACTION_UP=1,ACTION_MOVE=2,ACTION_CANCEL=3,ACTION_POINTER_DOWN=5,ACTION_POINTER_UP=6;int action;float x,y;public long elapsed=100;public long getDownTime(){return 0;}public long getEventTime(){return elapsed;}public MotionEvent(int a,float x,float y){action=a;this.x=x;this.y=y;}public static MotionEvent obtain(MotionEvent e){return new MotionEvent(e.action,e.x,e.y);}public void setAction(int a){action=a;}public int getActionMasked(){return action;}public float getX(){return x;}public float getY(){return y;}public float getX(int i){return x;}public float getY(int i){return y;}public int getPointerId(int i){return 0;}public int findPointerIndex(int id){return id==0?0:-1;}public void recycle(){}}''',
'android/view/KeyEvent.java':'package android.view;public class KeyEvent{public static final int KEYCODE_PAGE_DOWN=93,KEYCODE_PAGE_UP=92,KEYCODE_DPAD_RIGHT=22,KEYCODE_DPAD_LEFT=21;}',
'android/view/accessibility/AccessibilityNodeInfo.java':'package android.view.accessibility;public class AccessibilityNodeInfo{public static final int ACTION_SCROLL_FORWARD=4096,ACTION_SCROLL_BACKWARD=8192;}',
'androidx/recyclerview/widget/RecyclerView.java':'''package androidx.recyclerview.widget;import android.view.*;import android.content.*;public class RecyclerView extends ViewGroup{public int offset,limit=3000,pt,pb,cancels,downs,ups;public boolean computing,finite;ItemDecoration decoration;public static class State{int count;public int getItemCount(){return count;}}public static abstract class ItemDecoration{public void getItemOffsets(android.graphics.Rect r,View v,RecyclerView p,State s){}}public static class ViewHolder{public final View itemView;ViewHolder(View v){itemView=v;}}public class Adapter{public int getItemCount(){return children.size();}}public Adapter getAdapter(){return new Adapter();}public int getChildAdapterPosition(View v){return children.indexOf(v);}public ViewHolder findViewHolderForAdapterPosition(int p){return finite&&p>=0&&p<children.size()?new ViewHolder(children.get(p)):null;}public void addItemDecoration(ItemDecoration d){decoration=d;}public void invalidateItemDecorations(){}public int tail(){if(decoration==null||children.isEmpty())return 0;android.graphics.Rect r=new android.graphics.Rect();State s=new State();s.count=children.size();decoration.getItemOffsets(r,children.get(children.size()-1),this,s);return r.bottom;}int max(){if(!finite)return limit;if(children.isEmpty())return 0;return Math.max(0,children.get(children.size()-1).getBottom()+offset+tail()-h+pb);}public RecyclerView(Context c){super(c);}public void setClipToPadding(boolean b){}public int getPaddingTop(){return pt;}public int getPaddingBottom(){return pb;}public void setPadding(int l,int t,int r,int b){int d=t-pt;pt=t;pb=b;for(View v:children)v.y+=d;}public void stopScroll(){}public boolean canScrollVertically(int dir){return dir>0?offset<max():offset>0;}public boolean isComputingLayout(){return computing;}public void scrollBy(int x,int y){int next=Math.max(0,Math.min(max(),offset+y)),d=next-offset;offset=next;for(View v:children)v.y-=d;onScrolled(x,d);}public void onScrolled(int x,int y){}@Override public boolean dispatchTouchEvent(MotionEvent e){switch(e.getActionMasked()){case 0:downs++;break;case 1:ups++;break;case 3:cancels++;break;}return true;}}''',
'ru/reader/rsvp/ReaderMarginMarksTextView.java':'''package ru.reader.rsvp;import android.content.*;import android.text.*;class ReaderMarginMarksTextView extends android.view.View{ReaderMarginMarksTextView(Context c){super(c);h=3500;}Layout getLayout(){return new Layout();}int getTotalPaddingTop(){return 0;}int getScrollY(){return 0;}}''',
'ru/reader/rsvp/NextWorkCard.java':'package ru.reader.rsvp;class NextWorkCard extends android.view.View{NextWorkCard(android.content.Context c){super(c);}}',
'ru/reader/rsvp/ReaderInlineImageView.java':'package ru.reader.rsvp;class ReaderInlineImageView extends android.view.View{ReaderInlineImageView(android.content.Context c){super(c);}public void requestLayout(){}}',
'ru/reader/rsvp/ReaderInlineFrame.java':'package ru.reader.rsvp;class ReaderInlineFrame{static int shift(ReaderMarginMarksTextView v,int line){return 0;}}',
'ru/reader/rsvp/PagesTest.java':'''package ru.reader.rsvp;import android.content.*;import android.graphics.*;import android.view.*;import android.animation.*;
public class PagesTest{
 static int checks;static void yes(boolean v,String m){checks++;if(!v)throw new AssertionError(m);}
 static class Host implements ReaderPageList.Host{int before,after,taps,chromeCalls;boolean allow=true,vertical,shown;public boolean onPageTap(float x,float y){taps++;return !vertical;}public boolean pageVerticalControls(){return vertical;}public void onPageVerticalSwipe(boolean show){chromeCalls++;shown=show;}public boolean mayTurn(){return allow;}public void beforeManualTurn(){before++;}public void afterManualTurn(boolean moved){if(moved)after++;}}
 static void event(ReaderPageList r,int a,float x,float y){r.dispatchTouchEvent(new MotionEvent(a,x,y));}
 static void swipe(ReaderPageList r,int x,int y,int endX,int endY){event(r,0,x,y);event(r,2,endX,endY);event(r,1,endX,endY);}
 public static void main(String[] args){
  for(int h=1;h<=2000;h++)yes(ReaderPageMath.inset(96,h)<=h/4,"landscape inset");
  for(int top=0;top<100;top++)for(int bottom=top+20;bottom<top+130;bottom++){
   int start=bottom-7,cut=ReaderPageMath.cut(top,bottom,bottom,start,start+20);
   yes(cut==start&&ReaderPageMath.forwardStep(top,cut)==start-top,"next page starts at hidden line");}
  yes(ReaderPageMath.cut(0,100,100,0,500)==100,"tall line still advances");
  yes(ReaderPageMath.cut(0,100,100,70,100)==100,"complete line retained");
  yes(ReaderPageMath.previousStart(100,100,83,118)==83,"previous align");
  Context c=new Context();Host host=new Host();ReaderPageList list=new ReaderPageList(c,host);ReaderMarginMarksTextView text=new ReaderMarginMarksTextView(c);list.children.add(text);
  list.configure(true,false);yes(list.getPaddingTop()==88&&list.getPaddingBottom()==96,"safe area");
  int end=list.pageBottom();yes(end==473,"cut measured line: "+end);Canvas canvas=new Canvas();list.dispatchDraw(canvas);yes(canvas.bottom==end,"actual draw clipped");
  yes(list.turn(1,true)&&list.offset==385,"exact first turn");yes(host.before==1&&host.after==1,"manual callbacks");
  yes(list.turn(1,true)&&list.offset==770,"second page no lost line");yes(list.turn(-1,true)&&list.offset==385,"reverse exact");yes(list.turn(-1,true)&&list.offset==0,"reverse first");
  int old=list.offset;swipe(list,300,200,100,200);yes(list.offset>old&&list.cancels==1&&list.ups==0,"left swipe cancels underlying tap");
  old=list.offset;swipe(list,100,200,300,200);yes(list.offset<old,"right swipe previous");
  old=list.offset;swipe(list,150,200,150,400);yes(list.offset==old,"vertical swipe no free scroll");
  swipe(list,150,200,165,200);yes(list.offset==old,"short swipe ignored");
  event(list,0,150,200);event(list,5,150,200);event(list,2,20,200);event(list,1,20,200);yes(list.offset==old,"multitouch cannot turn");
  int ups=list.ups;event(list,0,150,200);event(list,1,150,200);yes(list.ups==ups+1,"ordinary tap delegated");
  View card=new View(c);card.x=0;card.y=120;card.h=90;card.tag=ReaderPageList.INLINE_GESTURE;list.children.add(card);int cancels=list.cancels;swipe(list,100,150,250,150);yes(list.cancels==cancels,"inline right swipe stays with card");list.children.remove(card);
  host.allow=false;yes(!list.turn(1,true),"selection blocks manual turn");host.allow=true;
  int m=host.before;yes(list.turn(1,false)&&host.before==m,"automatic turn never triggers manual browse");yes(ValueAnimator.starts==0,"animation disabled");
  list.configure(true,true);yes(list.turn(1,true)&&ValueAnimator.starts==1,"enabled animates");ValueAnimator.enabled=false;yes(list.turn(1,true)&&ValueAnimator.starts==1,"system reduce motion respected");
  ValueAnimator.enabled=true;
  for(int mode=0;mode<4;mode++)for(boolean preferred:new boolean[]{false,true})yes(ReaderPageMath.effectivePages(preferred,mode)==(preferred&&mode!=3),"TTS always feed");
  yes(!ReaderPageMath.commit(-60,0,400,-50,650,22),"slow short gesture cancels");yes(ReaderPageMath.commit(-60,0,400,-900,650,22),"fast directional flick");yes(!ReaderPageMath.commit(-60,0,400,900,650,22),"reverse velocity cannot complete short gesture");
  for(int effect=0;effect<3;effect++){
   list.appearance(0xfff3e7d5,effect);list.scrollBy(0,-9999);old=list.offset;int b=host.before;
   event(list,0,350,200);event(list,2,275,200);yes(list.offset==old&&host.before==b,"preview never commits");list.dispatchDraw(new Canvas());event(list,1,275,200);yes(list.offset==old&&host.before==b,"cancel does not commit");
   event(list,0,350,200);event(list,2,140,200);yes(list.offset==old&&host.before==b,"long drag still uncommitted");list.dispatchDraw(new Canvas());event(list,1,140,200);yes(list.offset>old&&host.before==b+1,"commit once");
   old=list.offset;event(list,0,100,200);event(list,2,260,200);event(list,2,40,200);event(list,3,40,200);yes(list.offset==old,"reverse and cancel restore");
  }
  list.scrollBy(0,9999);yes(!list.turn(1,true)&&list.pageBottom()==504,"last page clamp");
  list.configure(true,false);list.scrollBy(0,-9999);list.configureFullscreen(true);
  yes(list.getPaddingTop()==0&&list.getPaddingBottom()==0,"fullscreen releases both toolbar insets");
  int fullEnd=list.pageBottom();yes(fullEnd==595,"fullscreen complete line cut "+fullEnd);
  yes(list.turn(1,true)&&list.offset==595,"fullscreen forward exact");yes(list.turn(-1,true)&&list.offset==0,"fullscreen reverse exact");
  int taps=host.taps;event(list,0,200,300);event(list,1,200,300);yes(host.taps==taps+1,"blank tap delegated to fullscreen host");
  text.clickable=true;event(list,0,200,300);event(list,1,200,300);yes(host.taps==taps+1,"text child owns its tap");text.clickable=false;
  event(list,0,200,300);MotionEvent held=new MotionEvent(1,200,300);held.elapsed=800;list.dispatchTouchEvent(held);yes(host.taps==taps+1,"long press never toggles chrome");
  event(list,0,200,300);event(list,2,200,330);event(list,1,200,300);yes(host.taps==taps+1,"moved finger never toggles chrome");
  for(int effect=0;effect<3;effect++){
   list.appearance(0xfff3e7d5,effect);list.scrollBy(0,-9999);list.configure(true,true);
   int before=list.offset;swipe(list,350,300,120,300);yes(list.offset>before,"fullscreen effect "+effect+" commits");
   swipe(list,100,300,340,300);yes(list.offset==before,"fullscreen effect "+effect+" reverses");
  }
  // v225: exercise actual dispatchTouchEvent, not a second gesture implementation.
  list.scrollBy(0,-9999);list.configure(true,true);host.vertical=true;text.clickable=true;
  int chrome=host.chromeCalls,before=host.before,offset=list.offset,upCount=list.ups,cancelCount=list.cancels;
  int anims=ValueAnimator.starts;
  swipe(list,200,350,200,150);yes(host.chromeCalls==++chrome&&!host.shown,"bottom-to-top hides both panels");
  swipe(list,200,150,200,350);yes(host.chromeCalls==++chrome&&host.shown,"top-to-bottom shows both panels");
  swipe(list,200,150,210,350);yes(host.chromeCalls==++chrome&&host.shown,"same direction does not toggle");
  yes(list.offset==offset&&host.before==before&&list.ups==upCount&&list.cancels==cancelCount+3,"chrome swipes cancel text touch without page turn");
  yes(ValueAnimator.starts==anims&&list.getPaddingTop()==0&&list.getPaddingBottom()==0,"no page animation or reflow");
  // Tap including the former top hot zone reaches the word view.
  event(list,0,200,25);event(list,1,200,25);yes(list.ups==++upCount&&host.chromeCalls==chrome,"top word tap delegated");
  event(list,0,200,300);event(list,1,200,300);yes(list.ups==++upCount&&host.chromeCalls==chrome,"center word tap delegated");
  swipe(list,200,200,200,235);yes(host.chromeCalls==chrome&&list.offset==offset,"small vertical movement ignored");
  swipe(list,200,200,280,280);yes(host.chromeCalls==chrome&&list.offset==offset,"diagonal ignored");
  event(list,0,200,350);event(list,1,200,150);yes(host.chromeCalls==++chrome&&!host.shown&&list.ups==upCount,"fast upward swipe without MOVE cancels word tap and hides panels");
  event(list,0,200,350);event(list,2,200,150);event(list,3,200,150);yes(host.chromeCalls==chrome,"cancel never toggles chrome");
  event(list,0,200,350);event(list,5,200,350);event(list,2,200,150);event(list,1,200,150);yes(host.chromeCalls==chrome,"multiple pointers ignored");
  event(list,0,200,350);host.allow=false;event(list,2,200,150);event(list,1,200,150);yes(host.chromeCalls==chrome,"active selection blocks gesture");host.allow=true;
  event(list,0,200,350);event(list,2,200,150);host.vertical=false;event(list,1,200,150);yes(host.chromeCalls==chrome,"mode changed before release");
  swipe(list,200,350,200,150);yes(host.chromeCalls==chrome,"normal reading ignores vertical chrome swipe");
  host.vertical=true;
  // Preserve all three page effects in the word-selection modes.
  for(int fx=0;fx<3;fx++){
   list.appearance(0xfff3e7d5,fx);swipe(list,350,300,120,300);yes(list.offset>offset&&host.chromeCalls==chrome,"horizontal page effect "+fx);
   swipe(list,100,300,340,300);yes(list.offset==offset&&host.chromeCalls==chrome,"reverse page effect "+fx);
  }
  View translation=new View(c);translation.y=120;translation.h=150;translation.tag=ReaderPageList.INLINE_GESTURE;list.children.add(translation);
  cancelCount=list.cancels;swipe(list,100,150,250,150);yes(list.cancels==cancelCount&&host.chromeCalls==chrome,"inline translation right swipe preserved");
  swipe(list,100,150,100,350);yes(host.chromeCalls==chrome,"inline card is excluded from chrome swipes");list.children.remove(translation);
  list.configureFullscreen(false);yes(list.getPaddingTop()==88&&list.getPaddingBottom()==96,"normal page insets restored");
  swipe(list,200,350,200,150);yes(host.chromeCalls==chrome,"non-fullscreen pages unchanged");
  list.configure(false,true);yes(list.getPaddingTop()==0&&list.getPaddingBottom()==0&&!list.turn(-1,true),"feed reset");
  ReaderPageList illustrated=new ReaderPageList(c,new Host());illustrated.configure(true,false);
  ReaderInlineImageView picture=new ReaderInlineImageView(c);picture.y=400;picture.h=150;picture.clickable=true;illustrated.children.add(picture);
  yes(illustrated.illustrationHeight()==416,"image height uses available page");
  yes(illustrated.pageBottom()==400,"image deferred whole rather than clipped");
  yes(illustrated.turn(1,true)&&picture.y==88,"next page starts at image");
  yes(illustrated.turn(-1,true)&&picture.y==400,"previous page returns exactly");
  illustrated.configureFullscreen(true);yes(illustrated.illustrationHeight()==600,"fullscreen image uses full height");
  illustrated.configure(false,false);yes(illustrated.illustrationHeight()==600,"feed uses viewport limit");
  // Finite content reproduces LinearLayoutManager's end clamp. The tail is
  // decoration only, so the final partial page can start at the correct line.
  for(int fx=0;fx<3;fx++){
   ReaderPageList last=new ReaderPageList(c,new Host());last.configure(true,false);last.configureFullscreen(true);last.appearance(0xfff3e7d5,fx);last.finite=true;
   ReaderMarginMarksTextView longText=new ReaderMarginMarksTextView(c);last.children.add(longText);
   yes(last.tail()==599,"virtual tail uses page height minus one");
   int prior=0;while(last.pageBottom()<600||longText.getBottom()>600){prior=last.offset;yes(last.turn(1,true),"last page still reachable");yes(last.offset>prior,"page advances");if(last.offset>3500)throw new AssertionError("unexpected empty page");}
   yes(last.offset==2975,"final page starts at next line, not clamp: "+last.offset);
   yes(!last.turn(1,true),"no blank page beyond book");yes(last.turn(-1,true)&&last.offset==prior,"exact last page reverse");
   last.configure(false,false);yes(last.tail()==0,"no tail in feed");
  }
  ReaderPageList tiny=new ReaderPageList(c,new Host());tiny.configure(true,false);tiny.configureFullscreen(true);tiny.finite=true;
  ReaderMarginMarksTextView shortText=new ReaderMarginMarksTextView(c){@Override android.text.Layout getLayout(){return new android.text.Layout(){@Override public int getLineCount(){return 18;}};}};shortText.h=637;tiny.children.add(shortText);
  yes(tiny.turn(1,true)&&tiny.offset==595,"one remaining line begins at correct position");
  yes(!tiny.turn(1,true),"last line and trailing padding cannot produce another page");
  yes(tiny.turn(-1,true)&&tiny.offset==0,"one-line final page reverses exactly");
  System.out.println("PASS: "+checks+" measured-page geometry, gesture and animation checks (Android doubles)");
 }
}'''
}
with tempfile.TemporaryDirectory() as d:
 base=Path(d);paths=[]
 for name,body in files.items():
  p=base/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(body);paths.append(str(p))
 subprocess.run(['javac','--release','17','-encoding','UTF-8','-d',str(base),*paths,str(j/'ReaderPageMath.java'),str(j/'ReaderFullscreen.java'),str(j/'ReaderPageList.java')],check=True)
 subprocess.run(['java','-cp',str(base),'ru.reader.rsvp.PagesTest'],check=True)
