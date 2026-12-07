package ru.reader.rsvp;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Build;
import android.os.Bundle;
import android.text.Layout;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.recyclerview.widget.RecyclerView;
import java.util.ArrayDeque;

/** The feed and pages share one adapter, text layouts, annotations and word map.
 * Pages expose one measured viewport, step at line boundaries, and do not fling.
 * The optional horizontal reveal animates only drawing, not layout or word indices. */
final class ReaderPageList extends RecyclerView {
    interface Host {
        boolean mayTurn();
        void beforeManualTurn();
        void afterManualTurn(boolean moved);
    }
    static final Object INLINE_GESTURE=new Object();
    private final Host host;
    private final int slop,topInset,bottomInset;
    private final ArrayDeque<Integer> history=new ArrayDeque<>();
    private boolean pages,animation=true,tracking,captured,inlineGesture,invalidPointer,turning;
    private int pointer=-1,movement;
    private float downX,downY,slide;
    private ValueAnimator animator;
    ReaderPageList(Context context,Host host){
        super(context);this.host=host;slop=ViewConfiguration.get(context).getScaledTouchSlop();
        topInset=dp(88);bottomInset=dp(96);
        setClipToPadding(true);
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    boolean pages(){return pages;}
    void configure(boolean value,boolean animate){
        boolean changed=pages!=value;pages=value;animation=animate;
        if(changed){stopScroll();resetPages();tracking=false;captured=false;updateInsets();}
        else if(!animate)cancelAnimation();
        invalidate();
    }
    private void updateInsets(){
        int t=pages?ReaderPageMath.inset(topInset,getHeight()):0;
        int b=pages?ReaderPageMath.inset(bottomInset,getHeight()):0;
        if(getPaddingTop()!=t||getPaddingBottom()!=b)setPadding(0,t,0,b);
    }
    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){
        super.onSizeChanged(w,h,oldw,oldh);
        if(w!=oldw||h!=oldh){resetPages();updateInsets();}
    }
    void resetPages(){history.clear();cancelAnimation();}
    private void cancelAnimation(){
        if(animator!=null){animator.cancel();animator=null;}
        slide=0;invalidate();
    }
    @Override protected void onDetachedFromWindow(){resetPages();tracking=false;captured=false;super.onDetachedFromWindow();}
    @Override public void onScrolled(int dx,int dy){
        super.onScrolled(dx,dy);
        if(turning)movement+=dy;
        else if(dy!=0)history.clear();
        if(pages)invalidate();
    }
    private int bottom(){return Math.max(getPaddingTop()+1,getHeight()-getPaddingBottom());}
    private interface LineVisitor {void visit(int top,int bottom);}
    private void scanLines(View view,LineVisitor visitor){
        if(view.getVisibility()!=View.VISIBLE)return;
        if(view instanceof ReaderMarginMarksTextView){
            ReaderMarginMarksTextView text=(ReaderMarginMarksTextView)view;
            Layout layout=text.getLayout();if(layout==null||text.getWidth()==0)return;
            Rect bounds=new Rect(0,0,text.getWidth(),text.getHeight());offsetDescendantRectToMyCoords(text,bounds);
            int start=bounds.top+text.getTotalPaddingTop()-text.getScrollY();
            for(int line=0;line<layout.getLineCount();line++){
                int shift=ReaderInlineFrame.shift(text,line);
                visitor.visit(start+layout.getLineTop(line)+shift,start+layout.getLineBottom(line)+shift);
            }
        }else if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++)scanLines(group.getChildAt(i),visitor);
        }
    }
    private void scanLines(LineVisitor visitor){for(int i=0;i<getChildCount();i++)scanLines(getChildAt(i),visitor);}
    int pageBottom(){
        final int top=getPaddingTop(),bottom=bottom();
        if(!pages||!canScrollVertically(1))return bottom;
        final int[] cut={bottom};
        scanLines((a,b)->cut[0]=ReaderPageMath.cut(top,bottom,cut[0],a,b));
        return cut[0];
    }
    private void alignPreviousTop(){
        final int top=getPaddingTop();final int[] cut={top};
        scanLines((a,b)->cut[0]=ReaderPageMath.previousStart(top,cut[0],a,b));
        if(cut[0]<top&&canScrollVertically(-1))scrollBy(0,cut[0]-top);
    }
    boolean turn(int direction,boolean manual){
        if(!pages||direction==0||getHeight()<=getPaddingTop()+getPaddingBottom()||isComputingLayout()||
                !canScrollVertically(direction)||manual&&!host.mayTurn())return false;
        cancelAnimation();stopScroll();
        if(manual)host.beforeManualTurn();
        int step=direction>0?ReaderPageMath.forwardStep(getPaddingTop(),pageBottom()):
                (history.isEmpty()?ReaderPageMath.forwardStep(getPaddingTop(),bottom()):history.peekLast());
        boolean hadHistory=direction<0&&!history.isEmpty();
        movement=0;turning=true;
        try{
            scrollBy(0,direction*step);
            if(direction<0&&!hadHistory&&movement<0)alignPreviousTop();
        }finally{turning=false;}
        boolean moved=movement!=0;
        if(moved){
            if(direction>0){history.addLast(movement);while(history.size()>128)history.removeFirst();}
            else if(hadHistory){int expected=history.removeLast();if(-movement!=expected)history.clear();}
            if(animation&&(Build.VERSION.SDK_INT<26||ValueAnimator.areAnimatorsEnabled())){
                slide=direction*getWidth()*.30f;
                animator=ValueAnimator.ofFloat(slide,0);animator.setDuration(190);
                animator.addUpdateListener(a->{slide=(Float)a.getAnimatedValue();invalidate();});animator.start();
            }
        }
        if(manual)host.afterManualTurn(moved);
        invalidate();return moved;
    }
    @Override protected void dispatchDraw(Canvas canvas){
        if(!pages){super.dispatchDraw(canvas);return;}
        int save=canvas.save();canvas.clipRect(0,getPaddingTop(),getWidth(),pageBottom());
        if(slide!=0)canvas.translate(slide,0);
        super.dispatchDraw(canvas);canvas.restoreToCount(save);
    }
    private boolean markedAt(View view,float x,float y){
        if(view.getVisibility()!=View.VISIBLE)return false;
        Rect r=new Rect(0,0,view.getWidth(),view.getHeight());offsetDescendantRectToMyCoords(view,r);
        if(!r.contains((int)x,(int)y))return false;
        if(view.getTag()==INLINE_GESTURE)return true;
        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++)if(markedAt(group.getChildAt(i),x,y))return true;
        }
        return false;
    }
    private boolean markedAt(float x,float y){for(int i=0;i<getChildCount();i++)if(markedAt(getChildAt(i),x,y))return true;return false;}
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        if(!pages)return super.dispatchTouchEvent(event);
        final int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            cancelAnimation();tracking=host.mayTurn();captured=false;invalidPointer=false;
            pointer=event.getPointerId(0);downX=event.getX();downY=event.getY();inlineGesture=markedAt(downX,downY);
            // Do not allow interaction with an intentionally hidden partial line.
            if(tracking&&(downY<getPaddingTop()||downY>=pageBottom())){captured=true;return true;}
            boolean handled=super.dispatchTouchEvent(event);return handled||tracking;
        }
        if(!tracking)return super.dispatchTouchEvent(event);
        if(action==MotionEvent.ACTION_POINTER_DOWN||action==MotionEvent.ACTION_POINTER_UP){
            invalidPointer=true;
            if(!captured){MotionEvent cancel=MotionEvent.obtain(event);cancel.setAction(MotionEvent.ACTION_CANCEL);
                try{super.dispatchTouchEvent(cancel);}finally{cancel.recycle();}captured=true;}
        }
        if(action==MotionEvent.ACTION_MOVE&&!captured){
            if(!host.mayTurn()){tracking=false;return super.dispatchTouchEvent(event);}
            int at=event.findPointerIndex(pointer);
            if(at<0)invalidPointer=true;
            else{
                float dx=event.getX(at)-downX,dy=event.getY(at)-downY;
                // A right swipe started on an inline translation still opens its actions.
                boolean inline=inlineGesture&&dx>0&&Math.abs(dx)>Math.abs(dy);
                if(!inline&&(Math.abs(dx)>slop||Math.abs(dy)>slop)){
                    MotionEvent cancel=MotionEvent.obtain(event);cancel.setAction(MotionEvent.ACTION_CANCEL);
                    try{super.dispatchTouchEvent(cancel);}finally{cancel.recycle();}
                    captured=true;
                }
            }
        }
        if(captured){
            if(action==MotionEvent.ACTION_UP){
                int at=event.findPointerIndex(pointer);
                int direction=!invalidPointer&&at>=0?ReaderPageMath.direction(event.getX(at)-downX,event.getY(at)-downY,Math.max(dp(44),getWidth()*.12f)):0;
                captured=false;tracking=false;if(direction!=0&&host.mayTurn())turn(direction,true);
            }else if(action==MotionEvent.ACTION_CANCEL){captured=false;tracking=false;}
            return true;
        }
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL)tracking=false;
        return super.dispatchTouchEvent(event);
    }
    @Override public boolean onKeyDown(int key,KeyEvent e){
        if(pages&&host.mayTurn()){
            if(key==KeyEvent.KEYCODE_PAGE_DOWN||key==KeyEvent.KEYCODE_DPAD_RIGHT){turn(1,true);return true;}
            if(key==KeyEvent.KEYCODE_PAGE_UP||key==KeyEvent.KEYCODE_DPAD_LEFT){turn(-1,true);return true;}
        }
        return super.onKeyDown(key,e);
    }
    @Override public boolean performAccessibilityAction(int action,Bundle args){
        if(pages&&host.mayTurn()){
            if(action==AccessibilityNodeInfo.ACTION_SCROLL_FORWARD)return turn(1,true);
            if(action==AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD)return turn(-1,true);
        }
        return super.performAccessibilityAction(action,args);
    }
}
