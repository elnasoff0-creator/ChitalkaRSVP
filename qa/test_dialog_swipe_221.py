"""Exercise actual dialog drag classes with lightweight Android event doubles.
Does not replace instrumentation against native ViewGroup dispatch or window animation.
"""
from pathlib import Path
import subprocess,tempfile
root=Path(__file__).resolve().parents[1];j=root/'app/src/main/java/ru/reader/rsvp'
files={
'android/content/Context.java': 'package android.content; public class Context {public android.content.res.Resources getResources(){return new android.content.res.Resources();}}',
'android/content/res/Resources.java':'package android.content.res; public class Resources {public android.util.DisplayMetrics getDisplayMetrics(){return new android.util.DisplayMetrics();}}',
'android/util/DisplayMetrics.java':'package android.util;public class DisplayMetrics {public float density=1;}',
'android/os/SystemClock.java':'package android.os;public class SystemClock{public static long now;public static long uptimeMillis(){return now;}}',
'android/view/MotionEvent.java':'''package android.view;public class MotionEvent{public static final int ACTION_DOWN=0,ACTION_UP=1,ACTION_MOVE=2,ACTION_CANCEL=3,ACTION_POINTER_DOWN=5;int a,p;float x,y;public MotionEvent(int a,float x,float y){this(a,x,y,1);}public MotionEvent(int a,float x,float y,int p){this.a=a;this.x=x;this.y=y;this.p=p;}public int getActionMasked(){return a;}public float getRawX(){return x;}public float getRawY(){return y;}public int getPointerCount(){return p;}public static MotionEvent obtain(MotionEvent e){return new MotionEvent(e.a,e.x,e.y,e.p);}public void setAction(int a){this.a=a;}public void recycle(){}}''',
'android/view/ViewPropertyAnimator.java':'''package android.view;public class ViewPropertyAnimator{View v;float target;Runnable end;ViewPropertyAnimator(View v){this.v=v;}public void cancel(){end=null;}public ViewPropertyAnimator translationY(float y){target=y;return this;}public ViewPropertyAnimator setDuration(long n){return this;}public ViewPropertyAnimator withEndAction(Runnable a){end=a;return this;}public void start(){v.setTranslationY(target);Runnable e=end;end=null;if(e!=null)e.run();}}''',
'android/view/View.java':'''package android.view;import android.content.*;public class View{public static final int VISIBLE=0;public float translation;public int x,y,w=300,h=300,visibility=VISIBLE;public boolean up,down;Context c;public View(Context c){this.c=c;}public android.content.res.Resources getResources(){return c.getResources();}public int getWidth(){return w;}public int getHeight(){return h;}public int getVisibility(){return visibility;}public void getLocationOnScreen(int[] xy){xy[0]=x;xy[1]=y;}public boolean canScrollVertically(int direction){return direction>0?down:up;}public void setTranslationY(float f){translation=f;}public ViewPropertyAnimator animate(){return new ViewPropertyAnimator(this);}public boolean onTouchEvent(MotionEvent e){return false;}}''',
'android/view/ViewGroup.java':'''package android.view;import android.content.*;public class ViewGroup extends View{java.util.ArrayList<View> children=new java.util.ArrayList<>();public ViewGroup(Context c){super(c);}public void addView(View v){children.add(v);}public int getChildCount(){return children.size();}public View getChildAt(int i){return children.get(i);}public boolean onInterceptTouchEvent(MotionEvent e){return false;}}''',
'android/view/Window.java':'''package android.view;public class Window{public interface Callback{boolean dispatchTouchEvent(MotionEvent e);String other();}View decor;Callback cb;public Window(View decor,Callback cb){this.decor=decor;this.cb=cb;}public View getDecorView(){return decor;}public Callback getCallback(){return cb;}public void setCallback(Callback c){cb=c;}}''',
'android/widget/LinearLayout.java':'package android.widget;import android.content.*;public class LinearLayout extends android.view.ViewGroup {public static final int VERTICAL=1;public LinearLayout(Context c){super(c);}public void setOrientation(int n){}}',
'android/widget/ScrollView.java':'package android.widget;import android.content.*;public class ScrollView extends android.view.ViewGroup{public ScrollView(Context c){super(c);}}',
'android/widget/SeekBar.java':'package android.widget;import android.content.*;public class SeekBar extends android.view.View{public SeekBar(Context c){super(c);}}',
'android/widget/EditText.java':'package android.widget;import android.content.*;public class EditText extends android.view.View{public EditText(Context c){super(c);}}',
'android/widget/Switch.java':'package android.widget;import android.content.*;public class Switch extends android.view.View{public Switch(Context c){super(c);}}',
'android/app/Dialog.java':'''package android.app;import android.view.*;public class Dialog implements Window.Callback{Window w;public boolean showing=true;public int cancels,downs,ups,moves;public Dialog(View v){w=new Window(v,this);}public Window getWindow(){return w;}public boolean isShowing(){return showing;}public void dismiss(){showing=false;}public boolean dispatchTouchEvent(MotionEvent e){switch(e.getActionMasked()){case 0:downs++;break;case 1:ups++;break;case 2:moves++;break;case 3:cancels++;break;}return true;}public String other(){return "delegated";}}''',
'ru/reader/rsvp/SwipeTest.java':'''package ru.reader.rsvp;import android.content.*;import android.app.*;import android.os.*;import android.view.*;import android.widget.*;
public class SwipeTest {
 static Context c=new Context();static int checks;
 static void yes(boolean v,String m){checks++;if(!v)throw new AssertionError(m);}
 static MotionEvent e(int a,int y,long time){SystemClock.now=time;return new MotionEvent(a,50,y);}
 static SheetDragLayout sheet(){return new SheetDragLayout(c);}
 static void route(Dialog d,int a,int y,long t){d.getWindow().getCallback().dispatchTouchEvent(e(a,y,t));}
 public static void main(String[] args){
  for(boolean top:new boolean[]{false,true}){
   int start=150,dir=top?-1:1;
   SheetDragLayout s=sheet();Dialog d=new Dialog(s);s.attach(d,top);
   yes(s.onTouchEvent(e(0,start,0)),"blank consumes DOWN");yes(s.onTouchEvent(e(2,start+dir*100,300)),"blank consumes MOVE");yes(s.translation==dir*100,"blank drag direction");s.onTouchEvent(e(1,start+dir*100,400));yes(!d.showing,"blank dismissal");
   s=sheet();d=new Dialog(s);s.attach(d,top);s.onTouchEvent(e(0,start,0));s.onTouchEvent(e(2,start-dir*100,300));s.onTouchEvent(e(1,start-dir*100,400));yes(d.showing&&s.translation==0,"opposite direction");
   s=sheet();d=new Dialog(s);s.attach(d,top);s.onTouchEvent(e(0,start,0));s.onTouchEvent(e(2,start+dir*30,300));s.onTouchEvent(e(1,start+dir*30,400));yes(d.showing&&s.translation==0,"short drag settles");
   s=sheet();d=new Dialog(s);s.attach(d,top);s.onInterceptTouchEvent(e(0,start,0));yes(s.onInterceptTouchEvent(e(2,start+dir*100,300)),"intercept child click");s.onTouchEvent(e(2,start+dir*100,300));s.onTouchEvent(e(3,start+dir*100,400));yes(d.showing&&s.translation==0,"CANCEL settles");
   for(View control:new View[]{new SeekBar(c),new EditText(c),new Switch(c)}){s=sheet();s.addView(control);d=new Dialog(s);s.attach(d,top);s.onInterceptTouchEvent(e(0,start,0));yes(!s.onInterceptTouchEvent(e(2,start+dir*100,300)),"control owns touch");}
   ScrollView scrolling=new ScrollView(c);scrolling.up=scrolling.down=true;s=sheet();s.addView(scrolling);d=new Dialog(s);s.attachAnchored(d,top);s.onInterceptTouchEvent(e(0,start,0));yes(!s.onInterceptTouchEvent(e(2,start+dir*100,300)),"inner scroll retained");
   scrolling.up=scrolling.down=false;s.onInterceptTouchEvent(e(0,start,0));yes(s.onInterceptTouchEvent(e(2,start+dir*100,300)),"fully visible list drag");
   s=sheet();d=new Dialog(s);DialogSwipeRouter.install(d,top);yes(d.getWindow().getCallback().other().equals("delegated"),"other callbacks delegated");route(d,0,start,0);route(d,2,start+dir*110,300);yes(d.cancels==1&&s.translation==dir*110,"cancel underlying action before takeover");route(d,1,start+dir*110,400);yes(!d.showing&&d.ups==0,"window drag without click");
   s=sheet();s.addView(new EditText(c));d=new Dialog(s);DialogSwipeRouter.install(d,top);route(d,0,start,0);route(d,2,start+dir*110,300);route(d,1,start+dir*110,400);yes(d.showing&&d.cancels==0&&d.ups==1,"window edit priority");
   s=sheet();d=new Dialog(s);DialogSwipeRouter.install(d,top);route(d,0,start,0);route(d,1,start,100);yes(d.showing&&d.downs==1&&d.ups==1&&d.cancels==0,"normal click unaffected");
  }
  System.out.println("PASS: "+checks+" actual sheet and dialog routing checks with Android event doubles");
 }
}'''
}
with tempfile.TemporaryDirectory() as d:
 base=Path(d);paths=[]
 for name,body in files.items():
  p=base/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(body);paths.append(str(p))
 subprocess.run(['javac','--release','17','-encoding','UTF-8','-d',str(base),*paths,str(j/'SheetDragLayout.java'),str(j/'DialogSwipeRouter.java')],check=True)
 subprocess.run(['java','-cp',str(base),'ru.reader.rsvp.SwipeTest'],check=True)
