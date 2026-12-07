package ru.reader.rsvp;

import android.content.Context;
import android.graphics.drawable.Animatable;
import android.graphics.drawable.Drawable;
import android.view.View;
import android.widget.ImageView;

/** A lifecycle-bound ring sharing the exact Play icon animation. */
final class ScreenLoadingIndicator extends ImageView {
    ScreenLoadingIndicator(Context context,int color){super(context);setImageDrawable(LoadingPlayIcon.ring(getResources().getDisplayMetrics().density,color));setContentDescription("Загрузка");setClickable(false);setFocusable(false);}
    static ScreenLoadingIndicator wrap(android.widget.LinearLayout parent,View content,android.widget.LinearLayout.LayoutParams lp){
        Context c=parent.getContext();android.widget.FrameLayout area=new android.widget.FrameLayout(c);parent.addView(area,lp);area.addView(content,new android.widget.FrameLayout.LayoutParams(-1,-1));
        ScreenLoadingIndicator ring=new ScreenLoadingIndicator(c,UiColorScheme.accent(c));int size=Math.round(48*c.getResources().getDisplayMetrics().density);area.addView(ring,new android.widget.FrameLayout.LayoutParams(size,size,android.view.Gravity.CENTER));ring.show(false);return ring;
    }
    private void sync(){Drawable d=getDrawable();if(d instanceof Animatable){if(isAttachedToWindow()&&isShown()&&getWindowVisibility()==View.VISIBLE)((Animatable)d).start();else ((Animatable)d).stop();}}
    @Override protected void onAttachedToWindow(){super.onAttachedToWindow();sync();}
    @Override protected void onDetachedFromWindow(){Drawable d=getDrawable();if(d instanceof Animatable)((Animatable)d).stop();super.onDetachedFromWindow();}
    @Override protected void onVisibilityChanged(View changed,int visibility){super.onVisibilityChanged(changed,visibility);sync();}
    @Override protected void onWindowVisibilityChanged(int visibility){super.onWindowVisibilityChanged(visibility);sync();}
    void show(boolean loading){setVisibility(loading?View.VISIBLE:View.GONE);sync();}
}
