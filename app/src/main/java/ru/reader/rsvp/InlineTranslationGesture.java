package ru.reader.rsvp;

import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewParent;

/** Same horizontal-direction threshold as archive. A swipe reveals actions,
 * never deletes by itself. Vertical scrolling remains owned by RecyclerView. */
final class InlineTranslationGesture implements View.OnTouchListener {
    private final View card;private final Runnable menu;private final int slop,limit;
    private float x,y,shift;private boolean horizontal,vertical,longPressed;
    private final Runnable held=this::longPress;
    private void longPress(){if(!horizontal&&!vertical&&card.isAttachedToWindow()){longPressed=true;card.performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);menu.run();}}
    InlineTranslationGesture(View card,Runnable menu){this.card=card;this.menu=menu;slop=ViewConfiguration.get(card.getContext()).getScaledTouchSlop();limit=Math.round(96*card.getResources().getDisplayMetrics().density);}
    void cancel(){card.removeCallbacks(held);card.animate().cancel();card.setTranslationX(0);ViewParent p=card.getParent();if(p!=null)p.requestDisallowInterceptTouchEvent(false);}
    @Override public boolean onTouch(View view,MotionEvent e){
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:cancel();x=e.getRawX();y=e.getRawY();shift=0;horizontal=vertical=longPressed=false;card.postDelayed(held,ViewConfiguration.getLongPressTimeout());return true;
            case MotionEvent.ACTION_MOVE:
                float dx=e.getRawX()-x,dy=e.getRawY()-y;
                if(!horizontal&&!vertical&&!longPressed){if(ArchiveSwipeMath.horizontal(dx,dy,slop,0)){horizontal=true;card.removeCallbacks(held);ViewParent p=card.getParent();if(p!=null)p.requestDisallowInterceptTouchEvent(true);}else if(Math.abs(dy)>slop||dx<-slop){vertical=true;card.removeCallbacks(held);}}
                if(horizontal){shift=ArchiveSwipeMath.offset(0,dx,limit);card.setTranslationX(shift);}return true;
            case MotionEvent.ACTION_UP:
                card.removeCallbacks(held);boolean reveal=horizontal&&ArchiveSwipeMath.reveal(shift,limit,true);ViewParent p=card.getParent();if(p!=null)p.requestDisallowInterceptTouchEvent(false);card.animate().translationX(0).setDuration(150).start();if(reveal&&!longPressed)menu.run();else if(!horizontal&&!vertical&&!longPressed)view.performClick();return true;
            case MotionEvent.ACTION_CANCEL:case MotionEvent.ACTION_POINTER_DOWN:cancel();vertical=true;return true;
            default:return true;
        }
    }
}
