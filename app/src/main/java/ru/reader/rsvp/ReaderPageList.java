package ru.reader.rsvp;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Bitmap;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.view.VelocityTracker;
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
        default boolean onPageTap(float x,float y){return false;}
        default boolean pageVerticalControls(){return false;}
        default void onPageVerticalSwipe(boolean show){}
    }
    static final Object INLINE_GESTURE=new Object();
    private final Host host;
    private final int slop,topInset,bottomInset;
    private final ArrayDeque<Integer> history=new ArrayDeque<>();
    private boolean pages,fullscreen,animation=true,tracking,captured,inlineGesture,invalidPointer,turning,interactiveDown,tapMoved,verticalControlsDown;
    private int pointer=-1,movement;
    private float downX,downY;
    private int effect=ReaderPageMath.REVEAL, paperColor=0xfff3e7d5, dragDirection;
    private float pageProgress;
    private Bitmap currentPage,neighborPage;
    private boolean previewing,gestureSettling;
    private final Paint pagePaint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private VelocityTracker velocity;
    boolean previewing(){return previewing;}
    boolean gestureActive(){return captured||gestureSettling;}
    boolean touchActive(){return tracking||gestureActive();}
    void appearance(int color,int selectedEffect){paperColor=color;effect=ReaderPageMath.effect(selectedEffect);}
    private boolean animatePages(){return animation&&(Build.VERSION.SDK_INT<26||ValueAnimator.areAnimatorsEnabled());}
    private ValueAnimator animator;
    ReaderPageList(Context context,Host host){
        super(context);this.host=host;slop=ViewConfiguration.get(context).getScaledTouchSlop();
        topInset=dp(88);bottomInset=dp(96);
        setClipToPadding(true);
        addItemDecoration(new RecyclerView.ItemDecoration(){
            @Override public void getItemOffsets(Rect out,View view,RecyclerView parent,RecyclerView.State state){
                int p=parent.getChildAdapterPosition(view);
                out.set(0,0,0,pages&&p>=0&&p==state.getItemCount()-1?Math.max(0,illustrationHeight()-1):0);
            }
        });
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    boolean pages(){return pages;}
    void configure(boolean value,boolean animate){
        boolean changed=pages!=value;pages=value;animation=animate;
        if(changed){stopScroll();resetPages();tracking=false;captured=false;recycleVelocity();updateInsets();}
        else if(!animate)cancelAnimation();
        invalidate();
    }
    void configureFullscreen(boolean enabled){
        if(fullscreen==enabled)return;
        fullscreen=enabled;stopScroll();resetPages();updateInsets();invalidate();
    }
    private void updateInsets(){
        int t=pages&&!fullscreen?ReaderPageMath.inset(topInset,getHeight()):0;
        int b=pages&&!fullscreen?ReaderPageMath.inset(bottomInset,getHeight()):0;
        if(getPaddingTop()!=t||getPaddingBottom()!=b)setPadding(0,t,0,b);
        invalidateItemDecorations();
        for(int i=0;i<getChildCount();i++)resizeIllustrations(getChildAt(i));
    }
    private void resizeIllustrations(View view){if(view instanceof ReaderInlineImageView)view.requestLayout();else if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;for(int i=0;i<group.getChildCount();i++)resizeIllustrations(group.getChildAt(i));}}
    int illustrationHeight(){int height=getHeight();if(height<=0)height=getResources().getDisplayMetrics().heightPixels;return Math.max(1,height-getPaddingTop()-getPaddingBottom());}
    @Override protected void onSizeChanged(int w,int h,int oldw,int oldh){
        super.onSizeChanged(w,h,oldw,oldh);
        if(w!=oldw||h!=oldh){resetPages();updateInsets();}
    }
    void resetPages(){history.clear();if(tracking)invalidPointer=true;cancelAnimation();}
    private void cancelAnimation(){
        if(animator!=null){ValueAnimator a=animator;animator=null;a.cancel();}
        gestureSettling=false;pageProgress=0;dragDirection=0;releaseImages();invalidate();
    }
    @Override protected void onDetachedFromWindow(){resetPages();tracking=false;captured=false;recycleVelocity();super.onDetachedFromWindow();}
    @Override public void onScrolled(int dx,int dy){
        super.onScrolled(dx,dy);
        if(turning)movement+=dy;
        else if(dy!=0)history.clear();
        if(pages)invalidate();
    }
    private boolean hasUnreadPageContent(){
        if(getAdapter()==null||getAdapter().getItemCount()==0)return false;
        RecyclerView.ViewHolder last=findViewHolderForAdapterPosition(getAdapter().getItemCount()-1);
        if(last==null)return true;
        if(last.itemView.getBottom()<=bottom())return false;
        // ItemDecoration gives layout room, but is not book content. Ignore the
        // trailing text padding too when the final measured line is already visible.
        final int[] end={Integer.MIN_VALUE};
        scanLines(last.itemView,(a,b)->end[0]=Math.max(end[0],b));
        return end[0]==Integer.MIN_VALUE||end[0]>bottom();
    }
    private int bottom(){return Math.max(getPaddingTop()+1,getHeight()-getPaddingBottom());}
    private interface LineVisitor {void visit(int top,int bottom);}
    private void scanLines(View view,LineVisitor visitor){
        if(view.getVisibility()!=View.VISIBLE)return;
        if(view instanceof ReaderInlineImageView||view instanceof NextWorkCard){
            Rect bounds=new Rect(0,0,view.getWidth(),view.getHeight());offsetDescendantRectToMyCoords(view,bounds);visitor.visit(bounds.top,bounds.bottom);
        }else if(view instanceof ReaderMarginMarksTextView){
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
        if(!pages||!hasUnreadPageContent()||!canScrollVertically(1))return bottom;
        final int[] cut={bottom};
        scanLines((a,b)->cut[0]=ReaderPageMath.cut(top,bottom,cut[0],a,b));
        return cut[0];
    }
    private void alignPreviousTop(){
        final int top=getPaddingTop();final int[] cut={top};
        scanLines((a,b)->cut[0]=ReaderPageMath.previousStart(top,cut[0],a,b));
        if(cut[0]<top&&canScrollVertically(-1))scrollBy(0,cut[0]-top);
    }
    private int turnStep(int direction){return direction>0?ReaderPageMath.forwardStep(getPaddingTop(),pageBottom()):
        (history.isEmpty()?ReaderPageMath.forwardStep(getPaddingTop(),bottom()):history.peekLast());}
    private void scrollPage(int direction,int step,boolean hadHistory){
        movement=0;turning=true;
        try{scrollBy(0,direction*step);if(direction<0&&!hadHistory&&movement<0)alignPreviousTop();}
        finally{turning=false;}
    }
    private boolean canTurn(int direction,boolean manual){return pages&&direction!=0&&getWidth()>0&&getHeight()>getPaddingTop()+getPaddingBottom()&&!isComputingLayout()&&canScrollVertically(direction)&&(direction<0||hasUnreadPageContent())&&(!manual||host.mayTurn());}
    private boolean commitTurn(int direction,boolean manual){
        if(!canTurn(direction,manual))return false;
        stopScroll();if(manual)host.beforeManualTurn();
        boolean hadHistory=direction<0&&!history.isEmpty();scrollPage(direction,turnStep(direction),hadHistory);
        boolean moved=movement!=0;
        if(moved){
            if(direction>0){history.addLast(movement);while(history.size()>128)history.removeFirst();}
            else if(hadHistory){int expected=history.removeLast();if(-movement!=expected)history.clear();}
        }
        if(manual)host.afterManualTurn(moved);invalidate();return moved;
    }
    boolean turn(int direction,boolean manual){
        if(!canTurn(direction,manual))return false;
        cancelAnimation();
        if(animation&&animatePages()&&capturePair(direction)){
            // Commit the actual viewport once, then draw the two captured pages.
            boolean moved=commitTurn(direction,manual);
            if(moved){settle(1f,false,false);return true;}releaseImages();return false;
        }
        return commitTurn(direction,manual);
    }
    private Bitmap capture(){
        int height=bottom()-getPaddingTop(),width=getWidth();if(height<=0||width<=0)return null;
        // Two RGBA images, at most 12 MiB combined. Never rasterize the whole book.
        double scale=Math.min(1d,Math.sqrt((6d*1024*1024)/(4d*width*height)));
        Bitmap image=Bitmap.createBitmap(Math.max(1,(int)(width*scale)),Math.max(1,(int)(height*scale)),Bitmap.Config.ARGB_8888);
        Canvas c=new Canvas(image);c.drawColor(paperColor);c.scale((float)image.getWidth()/width,(float)image.getHeight()/height);
        c.translate(0,-getPaddingTop());c.clipRect(0,getPaddingTop(),width,pageBottom());super.dispatchDraw(c);return image;
    }
    private void releaseImages(){
        currentPage=null;neighborPage=null; // GPU may still own the previous draw; let GC release it safely.
    }
    private boolean capturePair(int direction){
        releaseImages();dragDirection=0;
        if(!canTurn(direction,false))return false;
        int delta=0;boolean movedAttempt=false;previewing=true;stopScroll();
        try{
            currentPage=capture();if(currentPage==null)return false;
            movedAttempt=true;scrollPage(direction,turnStep(direction),direction<0&&!history.isEmpty());delta=movement;
            if(delta==0)return false;
            neighborPage=capture();if(neighborPage==null)return false;
            dragDirection=direction;return true;
        }catch(RuntimeException|OutOfMemoryError error){return false;}
        finally{
            // Preview is read-only for logical position/statistics. Always restore the original viewport.
            if(movedAttempt&&delta==0)delta=movement;
            try{if(delta!=0){turning=true;try{scrollBy(0,-delta);}finally{turning=false;}}}finally{previewing=false;if(dragDirection==0)releaseImages();}
        }
    }
    private void settle(float target,boolean commit,boolean manual){
        if(currentPage==null||neighborPage==null){int direction=dragDirection;cancelAnimation();if(commit)commitTurn(direction,manual);return;}
        gestureSettling=true;final int direction=dragDirection;
        final ValueAnimator a=ValueAnimator.ofFloat(pageProgress,target);animator=a;
        a.setDuration(Math.max(80,Math.round(230*Math.abs(target-pageProgress))));
        a.addUpdateListener(v->{pageProgress=(Float)v.getAnimatedValue();invalidate();});
        a.addListener(new AnimatorListenerAdapter(){@Override public void onAnimationEnd(Animator ended){
            if(animator!=a)return;animator=null;gestureSettling=false;
            if(commit)commitTurn(direction,manual);
            releaseImages();pageProgress=0;dragDirection=0;invalidate();
        }});a.start();
    }
    private void image(Canvas c,Bitmap image,float x){
        if(image!=null&&!image.isRecycled())c.drawBitmap(image,null,new android.graphics.RectF(x,getPaddingTop(),x+getWidth(),bottom()),pagePaint);
    }
    private void shadow(Canvas c,float edge,int direction){
        float width=dp(18),a=direction>0?edge:edge-width,b=direction>0?edge+width:edge;
        pagePaint.setShader(new LinearGradient(a,0,b,0,direction>0?0x6630221e:0x0030221e,direction>0?0x0030221e:0x6630221e,Shader.TileMode.CLAMP));
        c.drawRect(a,getPaddingTop(),b,bottom(),pagePaint);pagePaint.setShader(null);
    }
    @Override protected void dispatchDraw(Canvas canvas){
        if(!pages){super.dispatchDraw(canvas);return;}
        int save=canvas.save();canvas.clipRect(0,getPaddingTop(),getWidth(),bottom());
        if(currentPage==null||neighborPage==null||dragDirection==0){canvas.clipRect(0,getPaddingTop(),getWidth(),pageBottom());super.dispatchDraw(canvas);canvas.restoreToCount(save);return;}
        float w=getWidth(),p=pageProgress,edge=dragDirection>0?w*(1-p):w*p;int direction=dragDirection;
        image(canvas,neighborPage,effect==ReaderPageMath.SLIDE?direction*w*(1-p):0);
        if(effect!=ReaderPageMath.CURL)image(canvas,currentPage,-direction*w*p);
        else{
            int clipped=canvas.save();canvas.clipRect(direction>0?0:edge,getPaddingTop(),direction>0?edge:w,bottom());image(canvas,currentPage,0);canvas.restoreToCount(clipped);
            float fold=Math.min(dp(58),Math.min(w*p,w*(1-p)));
            if(fold>0){float tip=edge+direction*fold;Path shape=new Path();shape.moveTo(edge,getPaddingTop());shape.lineTo(tip,getPaddingTop()+fold*.6f);shape.lineTo(edge+direction*fold*.65f,bottom()-fold*.6f);shape.lineTo(edge,bottom());shape.quadTo(edge-direction*fold*.2f,(getPaddingTop()+bottom())/2f,edge,getPaddingTop());shape.close();
                int light=0xffe6d9c6,dark=0xffa99986; // tinted paper surface from current theme
                light=blend(paperColor,0xffffffff,.18f);dark=blend(paperColor,0xff000000,.18f);
                pagePaint.setShader(new LinearGradient(edge,0,tip,0,new int[]{dark,light,paperColor},null,Shader.TileMode.CLAMP));canvas.drawPath(shape,pagePaint);pagePaint.setShader(null);
            }
        }
        if(p>0&&p<1&&effect!=ReaderPageMath.SLIDE)shadow(canvas,edge,direction);
        canvas.restoreToCount(save);
    }
    private static int blend(int a,int b,float t){int red=(int)(((a>>16)&255)*(1-t)+((b>>16)&255)*t),green=(int)(((a>>8)&255)*(1-t)+((b>>8)&255)*t),blue=(int)((a&255)*(1-t)+(b&255)*t);return 0xff000000|red<<16|green<<8|blue;}
    private void recycleVelocity(){if(velocity!=null){velocity.recycle();velocity=null;}}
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
    /** Blank space/cover/live text may not have a TextView tap handler. Never steal
     * clicks from an interactive descendant, including inline translation cards. */
    private boolean interactiveAt(View view,float x,float y){
        if(view.getVisibility()!=View.VISIBLE)return false;
        Rect bounds=new Rect(0,0,view.getWidth(),view.getHeight());offsetDescendantRectToMyCoords(view,bounds);
        if(!bounds.contains((int)x,(int)y))return false;
        if(view.isClickable()||view.isLongClickable()||view.getTag()==INLINE_GESTURE)return true;
        if(view instanceof ViewGroup){ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++)if(interactiveAt(group.getChildAt(i),x,y))return true;
        }
        return false;
    }
    private boolean interactiveAt(float x,float y){for(int i=0;i<getChildCount();i++)if(interactiveAt(getChildAt(i),x,y))return true;return false;}
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        if(!pages)return super.dispatchTouchEvent(event);
        final int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            cancelAnimation();recycleVelocity();tracking=host.mayTurn();captured=false;invalidPointer=false;
            pointer=event.getPointerId(0);downX=event.getX();downY=event.getY();inlineGesture=markedAt(downX,downY);
            interactiveDown=fullscreen&&interactiveAt(downX,downY);tapMoved=false;
            verticalControlsDown=tracking&&fullscreen&&!inlineGesture&&host.pageVerticalControls();
            if(tracking){velocity=VelocityTracker.obtain();velocity.addMovement(event);}
            if(tracking&&(downY<getPaddingTop()||downY>=pageBottom())){captured=true;return true;}
            boolean handled=super.dispatchTouchEvent(event);return handled||tracking;
        }
        if(!tracking)return super.dispatchTouchEvent(event);
        if(velocity!=null)velocity.addMovement(event);
        if(action==MotionEvent.ACTION_POINTER_DOWN||action==MotionEvent.ACTION_POINTER_UP){
            invalidPointer=true;tapMoved=true;
            if(!captured){MotionEvent cancel=MotionEvent.obtain(event);cancel.setAction(MotionEvent.ACTION_CANCEL);try{super.dispatchTouchEvent(cancel);}finally{cancel.recycle();}captured=true;}
        }
        if(action==MotionEvent.ACTION_MOVE&&!captured){
            if(!host.mayTurn()){tracking=false;recycleVelocity();return super.dispatchTouchEvent(event);}
            int at=event.findPointerIndex(pointer);if(at<0)invalidPointer=true;
            else{float dx=event.getX(at)-downX,dy=event.getY(at)-downY;
                if(Math.abs(dx)>slop||Math.abs(dy)>slop)tapMoved=true;
                boolean inline=inlineGesture&&dx>0&&Math.abs(dx)>Math.abs(dy);
                if(!inline&&(Math.abs(dx)>slop||Math.abs(dy)>slop)){
                    MotionEvent cancel=MotionEvent.obtain(event);cancel.setAction(MotionEvent.ACTION_CANCEL);try{super.dispatchTouchEvent(cancel);}finally{cancel.recycle();}captured=true;
                }
            }
        }
        // Resolve vertical chrome gestures before page commits or child ACTION_UP.
        // A fast swipe can finish without a delivered MOVE; cancel the child then too.
        if(action==MotionEvent.ACTION_UP&&verticalControlsDown&&fullscreen&&!invalidPointer&&host.mayTurn()&&host.pageVerticalControls()){
            int at=event.findPointerIndex(pointer);
            int chrome=at<0?ReaderFullscreen.NO_SWIPE:ReaderFullscreen.verticalSwipe(event.getX(at)-downX,event.getY(at)-downY,Math.max(slop,dp(48)));
            if(chrome!=ReaderFullscreen.NO_SWIPE){
                if(!captured){MotionEvent cancel=MotionEvent.obtain(event);cancel.setAction(MotionEvent.ACTION_CANCEL);try{super.dispatchTouchEvent(cancel);}finally{cancel.recycle();}}
                captured=false;tracking=false;recycleVelocity();cancelAnimation();
                host.onPageVerticalSwipe(chrome==ReaderFullscreen.SHOW_PANELS);return true;
            }
        }
        if(captured){
            int at=event.findPointerIndex(pointer);float dx=at<0?0:event.getX(at)-downX,dy=at<0?0:event.getY(at)-downY;
            if(action==MotionEvent.ACTION_MOVE&&!invalidPointer&&host.mayTurn()&&animatePages()){
                int direction=ReaderPageMath.direction(dx,dy,slop);
                if(direction!=0&&direction!=dragDirection)capturePair(direction);
                pageProgress=direction==dragDirection&&dragDirection!=0?ReaderPageMath.progress(dx,getWidth()):0;invalidate();
            }
            if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
                float vx=0;if(velocity!=null){velocity.computeCurrentVelocity(1000);vx=velocity.getXVelocity(pointer);}
                int direction=!invalidPointer&&action==MotionEvent.ACTION_UP&&host.mayTurn()?ReaderPageMath.direction(dx,dy,Math.max(slop,dp(22))):0;
                boolean commit=direction!=0&&ReaderPageMath.commit(dx,dy,getWidth(),vx,dp(650),Math.max(slop,dp(22)))&&canTurn(direction,true);
                captured=false;tracking=false;recycleVelocity();
                if(currentPage!=null&&neighborPage!=null){settle(commit&&direction==dragDirection?1f:0f,commit&&direction==dragDirection,true);}
                else if(commit)commitTurn(direction,true);else cancelAnimation();
            }return true;
        }
        boolean blankTap=fullscreen&&action==MotionEvent.ACTION_UP&&!invalidPointer&&!tapMoved&&!interactiveDown&&!inlineGesture&&host.mayTurn()
            &&ReaderFullscreen.shortTap(event.getEventTime()-event.getDownTime(),event.getX()-downX,event.getY()-downY,slop,ViewConfiguration.getLongPressTimeout());
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){tracking=false;recycleVelocity();}
        boolean handled=super.dispatchTouchEvent(event);
        return (blankTap&&host.onPageTap(event.getX(),event.getY()))||handled;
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
