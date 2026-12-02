package ru.reader.rsvp;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/** Common anchored overflow surface. Child scroll is independent of outside scroll. */
final class AnchoredActionDialog extends Dialog {
    private final View anchor,rows;
    private final SheetDragLayout card;
    private final ScrollView scroll;
    private final FrameLayout root;
    private final Activity owner;
    private final int[] axy=new int[2],rxy=new int[2],cxy=new int[2];
    private final int slop;
    private int measuredWidth=-1,desired,chrome,growthHeight;
    private AnchoredMenuGeometry.Placement position;
    private ValueAnimator animation,growth;
    private float progress,closingDrag;
    private boolean closing,started,stopped,forwarding,outside;
    private MotionEvent down;
    private Runnable afterClose;
    private ViewTreeObserver watched;
    private final ViewTreeObserver.OnGlobalLayoutListener layoutListener=this::reposition;
    private final ViewTreeObserver.OnScrollChangedListener scrollListener=this::reposition;
    AnchoredActionDialog(Context context,View anchor,SheetDragLayout card,ScrollView scroll,View rows){
        super(context);this.anchor=anchor;this.card=card;this.scroll=scroll;this.rows=rows;
        Context c=context;while(c instanceof ContextWrapper&&!(c instanceof Activity)){Context next=((ContextWrapper)c).getBaseContext();if(next==c)break;c=next;}owner=c instanceof Activity?(Activity)c:null;
        slop=ViewConfiguration.get(context).getScaledTouchSlop();requestWindowFeature(Window.FEATURE_NO_TITLE);
        root=new FrameLayout(context);root.setClipChildren(false);card.setVisibility(View.INVISIBLE);
        root.addView(card,new FrameLayout.LayoutParams(1,1));setContentView(root);setCanceledOnTouchOutside(false);
    }
    private int dp(int n){return CompactActionMenu.dp(getContext(),n);}
    @Override public void show(){
        if(anchor.getWindowToken()==null||owner!=null&&(owner.isFinishing()||owner.isDestroyed()))return;
        Window w=getWindow();if(w==null)return;
        w.setBackgroundDrawableResource(android.R.color.transparent);w.setWindowAnimations(0);w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        WindowManager.LayoutParams p=w.getAttributes();p.dimAmount=CompactActionMenu.DIM;p.width=-1;p.height=-1;w.setAttributes(p);
        super.show();w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.MATCH_PARENT);
        watched=anchor.getViewTreeObserver();watched.addOnGlobalLayoutListener(layoutListener);watched.addOnScrollChangedListener(scrollListener);
        root.getViewTreeObserver().addOnGlobalLayoutListener(layoutListener);
        root.post(this::reposition);
    }
    private void reposition(){
        if(stopped||closing||!isShowing()||root.getWidth()<=0||root.getHeight()<=0)return;
        if(!anchor.isAttachedToWindow()){dismiss();return;}
        Rect safe=CompactActionMenu.available(anchor);root.getLocationOnScreen(rxy);anchor.getLocationOnScreen(axy);
        int left=Math.max(0,safe.left-rxy[0]),top=Math.max(0,safe.top-rxy[1]);
        int right=Math.min(root.getWidth(),safe.right-rxy[0]),bottom=Math.min(root.getHeight(),safe.bottom-rxy[1]);
        if(right<=left||bottom<=top)return;
        int width=CompactActionMenu.width(getContext(),new Rect(left,top,right,bottom));
        if(width!=measuredWidth){
            measuredWidth=width;
            // Measure actual header/handle/padding, not a hard-coded fraction of the display.
            LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)scroll.getLayoutParams();lp.height=0;scroll.setLayoutParams(lp);
            int free=View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED);
            card.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),free);chrome=card.getMeasuredHeight();
            rows.measure(View.MeasureSpec.makeMeasureSpec(Math.max(1,width-card.getPaddingLeft()-card.getPaddingRight()),View.MeasureSpec.EXACTLY),free);
            desired=chrome+rows.getMeasuredHeight();
        }
        AnchoredMenuGeometry.Placement next=AnchoredMenuGeometry.place(left,top,right,bottom,axy[0]-rxy[0],axy[1]-rxy[1],anchor.getWidth(),anchor.getHeight(),width,desired,chrome+dp(CompactActionMenu.ROW),dp(8));
        boolean changed=position==null||position.x!=next.x||position.y!=next.y||position.width!=next.width||position.height!=next.height||position.below!=next.below;
        AnchoredMenuGeometry.Placement previous=position;position=next;card.attachAnchored(this,next.below);
        if(changed){
            LinearLayout.LayoutParams lp=(LinearLayout.LayoutParams)scroll.getLayoutParams();lp.height=Math.max(1,next.height-chrome);scroll.setLayoutParams(lp);
            FrameLayout.LayoutParams box=new FrameLayout.LayoutParams(next.width,next.height);box.leftMargin=next.x;box.topMargin=next.y;card.setLayoutParams(box);
            if(!started||animation!=null)applyReveal(progress);
            else if(previous!=null&&next.height>previous.height&&previous.below==next.below)animateGrowth(growth==null?previous.height:growthHeight,next);
            else if(previous==null||previous.width!=next.width||previous.height!=next.height||previous.below!=next.below){stopGrowth();card.setClipBounds(null);}
        }
        if(!started){started=true;card.setVisibility(View.VISIBLE);animate(1f,220,null);}
    }
    private void stopGrowth(){if(growth!=null){ValueAnimator a=growth;growth=null;a.cancel();}}
    private void animateGrowth(int oldHeight,AnchoredMenuGeometry.Placement next){
        stopGrowth();growthHeight=oldHeight;ValueAnimator a=ValueAnimator.ofInt(oldHeight,next.height);growth=a;a.setDuration(150);a.setInterpolator(new DecelerateInterpolator());
        a.addUpdateListener(v->{if(growth!=a)return;int h=(Integer)v.getAnimatedValue();growthHeight=h;card.setClipBounds(next.below?new Rect(0,0,next.width,h):new Rect(0,next.height-h,next.width,next.height));});
        a.addListener(new android.animation.AnimatorListenerAdapter(){@Override public void onAnimationEnd(android.animation.Animator x){if(growth==a){growth=null;card.setClipBounds(null);}}});a.start();
    }
    /** Reveal an unscaled menu from the exact anchor rectangle. */
    private void applyReveal(float value){
        progress=value;if(position==null)return;
        int w=position.width,h=position.height;
        int aw=Math.max(1,Math.min(w,anchor.getWidth())),ah=Math.max(1,Math.min(h,anchor.getHeight()));
        int ax=axy[0]-rxy[0],ay=axy[1]-rxy[1];
        int startX=Math.max(0,Math.min(w-aw,ax-position.x)),startY=position.below?0:h-ah;
        int l=Math.round(startX*(1-value)),t=Math.round(startY*(1-value));
        int r=Math.round((startX+aw)*(1-value)+w*value),b=Math.round((startY+ah)*(1-value)+h*value);
        card.setClipBounds(value>=1f?null:new Rect(l,t,Math.max(l+1,r),Math.max(t+1,b)));
        card.setTranslationX((ax-position.x-startX)*(1-value));
        card.setTranslationY((ay-position.y-startY)*(1-value)+(closing?closingDrag*value:0));
        card.setAlpha(.65f+.35f*value);
    }
    private void animate(float to,long duration,Runnable end){
        if(animation!=null){ValueAnimator old=animation;animation=null;old.cancel();}
        ValueAnimator a=ValueAnimator.ofFloat(progress,to);animation=a;a.setDuration(duration);a.setInterpolator(new DecelerateInterpolator());
        a.addUpdateListener(v->applyReveal((Float)v.getAnimatedValue()));
        a.addListener(new android.animation.AnimatorListenerAdapter(){@Override public void onAnimationEnd(android.animation.Animator animator){if(animation!=a)return;animation=null;if(end!=null)end.run();}});a.start();
    }
    void closeThen(Runnable action){afterClose=action;dismiss();}
    @Override public void dismiss(){
        if(stopped||closing)return;
        if(!isShowing()||!started||owner!=null&&(owner.isFinishing()||owner.isDestroyed())){finishClose();return;}
        stopGrowth();closing=true;closingDrag=card.getTranslationY();animate(0f,180,this::finishClose);
    }
    private void finishClose(){Runnable action=afterClose;afterClose=null;super.dismiss();if(action!=null&&(owner==null||!owner.isFinishing()&&!owner.isDestroyed()))action.run();}
    @Override protected void onStop(){
        stopped=true;stopGrowth();if(animation!=null){ValueAnimator old=animation;animation=null;old.cancel();}
        if(watched!=null&&watched.isAlive()){watched.removeOnGlobalLayoutListener(layoutListener);watched.removeOnScrollChangedListener(scrollListener);}
        if(root.getViewTreeObserver().isAlive())root.getViewTreeObserver().removeOnGlobalLayoutListener(layoutListener);
        clearOutside();super.onStop();
    }
    private boolean inside(MotionEvent e){card.getLocationOnScreen(cxy);return e.getRawX()>=cxy[0]&&e.getRawX()<cxy[0]+card.getWidth()&&e.getRawY()>=cxy[1]&&e.getRawY()<cxy[1]+card.getHeight();}
    private void clearOutside(){if(down!=null){down.recycle();down=null;}outside=false;forwarding=false;}
    private void forward(MotionEvent event){
        if(owner==null)return;
        MotionEvent copy=MotionEvent.obtain(event);View decor=owner.getWindow().getDecorView();decor.getLocationOnScreen(cxy);
        copy.offsetLocation(event.getRawX()-cxy[0]-event.getX(),event.getRawY()-cxy[1]-event.getY());
        owner.dispatchTouchEvent(copy);copy.recycle();
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        if(closing)return true;
        int action=event.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){clearOutside();outside=!inside(event);if(outside){down=MotionEvent.obtain(event);return true;}}
        if(!outside)return super.dispatchTouchEvent(event);
        if(action==MotionEvent.ACTION_MOVE&&down!=null){
            float dx=event.getRawX()-down.getRawX(),dy=event.getRawY()-down.getRawY();
            if(!forwarding&&owner!=null&&Math.abs(dy)>slop&&Math.abs(dy)>Math.abs(dx)){forwarding=true;forward(down);}
            if(forwarding){forward(event);root.postOnAnimation(this::reposition);}return true;
        }
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
            boolean was=forwarding;if(was)forward(event);clearOutside();if(!was&&action==MotionEvent.ACTION_UP)dismiss();else root.postOnAnimation(this::reposition);return true;
        }
        if(forwarding)forward(event);return true;
    }
}
