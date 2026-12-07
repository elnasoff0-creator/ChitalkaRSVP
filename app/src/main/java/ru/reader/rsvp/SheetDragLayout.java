package ru.reader.rsvp;

import android.app.Dialog;
import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;

/** A single direction-aware dismissal gesture for top and bottom sheet content.
 * Clicks and text controls stay responsive; a scrolling child gets first refusal. */
public final class SheetDragLayout extends LinearLayout {
    private Dialog dialog;
    private boolean fromTop,anchored;
    private float startX,startY;
    private boolean intercepting,tracking;
    private float movement;
    private long started;
    private final float density;

    public SheetDragLayout(Context context){
        super(context);
        density=context.getResources().getDisplayMetrics().density;
        setOrientation(VERTICAL);
    }
    public void attach(Dialog dialog,boolean fromTop){this.dialog=dialog;this.fromTop=fromTop;anchored=false;}
    void attachAnchored(Dialog dialog,boolean fromTop){this.dialog=dialog;this.fromTop=fromTop;anchored=true;}

    @Override public boolean onInterceptTouchEvent(MotionEvent event){
        switch(event.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                begin(event);
                return false;
            case MotionEvent.ACTION_MOVE:
                if(shouldDrag(event)){intercepting=true;return true;}
                return false;
            case MotionEvent.ACTION_POINTER_DOWN:tracking=false;return false;
            default:return false;
        }
    }
    private void begin(MotionEvent e){startX=e.getRawX();startY=e.getRawY();intercepting=false;tracking=true;movement=0f;started=android.os.SystemClock.uptimeMillis();}
    private boolean shouldDrag(MotionEvent event){
        float dy=event.getRawY()-startY,dx=event.getRawX()-startX;
        return tracking&&dialog!=null&&event.getPointerCount()==1&&((fromTop&&dy<0)||(!fromTop&&dy>0))
            &&Math.abs(dy)>density*24&&Math.abs(dy)>Math.abs(dx)*1.35f
            &&!scrollableUnderFinger(this,fromTop?1:-1,startX,startY,anchored);
    }
    private void moveWindow(float distance){
        if(dialog==null||dialog.getWindow()==null)return;
        View decor=anchored?this:dialog.getWindow().getDecorView();
        decor.animate().cancel();decor.setTranslationY(distance);
    }
    private void settle(boolean dismiss){
        if(dialog==null||dialog.getWindow()==null)return;
        View decor=anchored?this:dialog.getWindow().getDecorView();
        if(dismiss&&anchored){dialog.dismiss();return;}
        if(dismiss){
            float target=(fromTop?-1f:1f)*Math.max(decor.getHeight(),density*200);
            decor.animate().translationY(target).setDuration(155).withEndAction(()->{
                if(dialog.isShowing())dialog.dismiss();
            }).start();
        }else decor.animate().translationY(0f).setDuration(170).start();
    }
    @Override public boolean onTouchEvent(MotionEvent event){
        // A non-clickable gap must own DOWN, otherwise Android never routes MOVE here.
        if(event.getActionMasked()==MotionEvent.ACTION_DOWN){begin(event);return true;}
        if(event.getActionMasked()==MotionEvent.ACTION_POINTER_DOWN){if(intercepting)settle(false);tracking=false;intercepting=false;return true;}
        if(!intercepting){
            if(event.getActionMasked()==MotionEvent.ACTION_MOVE&&shouldDrag(event))intercepting=true;
            else {if(event.getActionMasked()==MotionEvent.ACTION_UP||event.getActionMasked()==MotionEvent.ACTION_CANCEL)tracking=false;return tracking||event.getActionMasked()==MotionEvent.ACTION_UP;}
        }
        switch(event.getActionMasked()){
            case MotionEvent.ACTION_MOVE:
                float dy=event.getRawY()-startY;
                movement=fromTop?Math.min(0,dy):Math.max(0,dy);
                moveWindow(movement);
                return true;
            case MotionEvent.ACTION_UP:
                long elapsed=Math.max(1,android.os.SystemClock.uptimeMillis()-started);
                float velocity=movement*1000f/elapsed;
                boolean dismiss=(fromTop?-movement:movement)>Math.max(density*68,getHeight()*.28f)
                    ||(fromTop?-velocity:velocity)>density*700;
                settle(dismiss);intercepting=false;tracking=false;return true;
            case MotionEvent.ACTION_CANCEL:
                settle(false);intercepting=false;tracking=false;return true;
            default:return true;
        }
    }
    /** Only the scrollable child actually touched may block a swipe-to-dismiss.
     * A chapter list must not disable swipes started on the header/drag handle. */
    static boolean scrollableUnderFinger(View v,int direction,float rawX,float rawY,boolean anchored){
        if(v.getVisibility()!=View.VISIBLE)return false;
        int[] location=new int[2];
        v.getLocationOnScreen(location);
        if(rawX<location[0]||rawX>=location[0]+v.getWidth()
                ||rawY<location[1]||rawY>=location[1]+v.getHeight())return false;
        if(v instanceof android.widget.SeekBar||v instanceof android.widget.EditText||v instanceof android.widget.Switch)return true;
        if(anchored&&v instanceof android.widget.ScrollView&&(v.canScrollVertically(1)||v.canScrollVertically(-1)))return true;
        if(v instanceof ViewGroup){
            ViewGroup group=(ViewGroup)v;
            for(int i=group.getChildCount()-1;i>=0;i--)
                if(scrollableUnderFinger(group.getChildAt(i),direction,rawX,rawY,anchored))return true;
        }
        return v.canScrollVertically(direction);
    }
}
