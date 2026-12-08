package ru.reader.rsvp;

import android.animation.ValueAnimator;
import android.graphics.*;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.*;
import android.view.animation.LinearInterpolator;

/** Decorative, touch-origin fill. Native View click/long-click dispatch remains the authority. */
final class LongPressFillDrawable extends Drawable {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip=new Path();
    private final float x,y,radius,corner;private float fraction,opacity=1f;
    private final int color;
    LongPressFillDrawable(View v,float x,float y){this.x=x;this.y=y;this.color=UiColorScheme.accent(v.getContext());
        radius=(float)Math.hypot(Math.max(x,v.getWidth()-x),Math.max(y,v.getHeight()-y));
        float c=12*v.getResources().getDisplayMetrics().density;
        if(v.getBackground() instanceof android.graphics.drawable.GradientDrawable)c=((android.graphics.drawable.GradientDrawable)v.getBackground()).getCornerRadius();
        corner=Math.max(0,c);setBounds(0,0,v.getWidth(),v.getHeight());clip.addRoundRect(new RectF(getBounds()),corner,corner,Path.Direction.CW);}
    public void draw(Canvas canvas){int saved=canvas.save();canvas.clipPath(clip);
        paint.setColor(color);paint.setAlpha(Math.round(255*.28f*opacity));canvas.drawCircle(x,y,radius*fraction,paint);canvas.restoreToCount(saved);}
    public void setAlpha(int a){opacity=a/255f;invalidateSelf();}public void setColorFilter(ColorFilter f){paint.setColorFilter(f);invalidateSelf();}public int getOpacity(){return PixelFormat.TRANSLUCENT;}
    static final class Observer {
        View target,fadeHost;LongPressFillDrawable fill,fading;ValueAnimator animator,fadeAnimator;float downX,downY;int slop;
        void event(View root,MotionEvent event){switch(event.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                clear();if(Build.VERSION.SDK_INT>=26&&!ValueAnimator.areAnimatorsEnabled())return;
                downX=event.getRawX();downY=event.getRawY();target=hit(root,downX,downY);
                if(target==null||!target.isLongClickable()){target=null;return;}
                if(target instanceof android.widget.TextView){
                    android.view.ViewParent parent=target.getParent();
                    while(parent instanceof View&&parent!=root){View ancestor=(View)parent;if(ancestor.isLongClickable()){target=ancestor;break;}parent=ancestor.getParent();}
                }
                int[] location=new int[2];target.getLocationOnScreen(location);slop=ViewConfiguration.get(target.getContext()).getScaledTouchSlop();
                fill=new LongPressFillDrawable(target,downX-location[0],downY-location[1]);target.getOverlay().add(fill);
                animator=ValueAnimator.ofFloat(0f,1f);animator.setDuration(ViewConfiguration.getLongPressTimeout());animator.setInterpolator(new LinearInterpolator());
                animator.addUpdateListener(a->{if(fill!=null){if(!target.isAttachedToWindow()){clear();return;}fill.fraction=(float)a.getAnimatedValue();fill.invalidateSelf();}});animator.start();break;
            case MotionEvent.ACTION_MOVE:if(target!=null&&(Math.abs(event.getRawX()-downX)>slop||Math.abs(event.getRawY()-downY)>slop))fade();break;
            case MotionEvent.ACTION_UP:case MotionEvent.ACTION_CANCEL:case MotionEvent.ACTION_POINTER_DOWN:fade();break;
        }}
        private static View hit(View v,float x,float y){if(v.getVisibility()!=View.VISIBLE||!v.isEnabled()||!v.isShown())return null;int[] p=new int[2];v.getLocationOnScreen(p);if(x<p[0]||y<p[1]||x>=p[0]+v.getWidth()||y>=p[1]+v.getHeight())return null;
            if(v instanceof android.widget.EditText||v instanceof android.widget.SeekBar||v instanceof ReaderMarginMarksTextView||v instanceof ReaderHighlightTextView||(v instanceof android.widget.TextView&&((android.widget.TextView)v).isTextSelectable()))return null;
            if(v instanceof ViewGroup){ViewGroup g=(ViewGroup)v;for(int i=g.getChildCount()-1;i>=0;i--){View found=hit(g.getChildAt(i),x,y);if(found!=null)return found;}}
            return v.isClickable()||v.isLongClickable()?v:null;
        }
        void fade(){if(fill==null||animator==null)return;animator.cancel();final LongPressFillDrawable old=fill;final View host=target;
            target=null;fill=null;animator=null;fadeHost=host;fading=old;ValueAnimator fade=ValueAnimator.ofFloat(old.opacity,0f);fadeAnimator=fade;fade.setDuration(150);fade.addUpdateListener(a->{old.opacity=(float)a.getAnimatedValue();old.invalidateSelf();});
            fade.addListener(new android.animation.AnimatorListenerAdapter(){@Override public void onAnimationEnd(android.animation.Animator a){host.getOverlay().remove(old);if(fading==old){fading=null;fadeHost=null;fadeAnimator=null;}}});fade.start();}
        void clear(){if(fadeAnimator!=null)fadeAnimator.cancel();if(fadeHost!=null&&fading!=null)fadeHost.getOverlay().remove(fading);fadeAnimator=null;fadeHost=null;fading=null;if(animator!=null)animator.cancel();if(target!=null&&fill!=null)target.getOverlay().remove(fill);animator=null;target=null;fill=null;}
    }
}
