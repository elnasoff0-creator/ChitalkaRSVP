package ru.reader.rsvp;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
/** Shared focus-line geometry for reader and settings preview. */
final class FocusLinesView extends View {
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
    private boolean enabled;private int color,position=50;
    FocusLinesView(Context c){super(c);setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);setClickable(false);}
    void configure(boolean enabled,int color,int fallback,int position){this.enabled=enabled;this.color=color==0?fallback:color;this.position=Math.max(0,Math.min(100,position));invalidate();}
    @Override protected void onDraw(Canvas canvas){super.onDraw(canvas);if(!enabled)return;
        float d=getResources().getDisplayMetrics().density;paint.setColor(color);paint.setStrokeWidth(d);paint.setStyle(Paint.Style.STROKE);
        float x=getWidth()*position/100f,mid=getHeight()/2f,half=Math.min(45*d,mid);
        canvas.drawLine(0,mid-half,getWidth(),mid-half,paint);canvas.drawLine(0,mid+half,getWidth(),mid+half,paint);
        paint.setStrokeWidth(2*d);canvas.drawLine(x,mid-half,x,mid-half+9*d,paint);canvas.drawLine(x,mid+half-9*d,x,mid+half,paint);
    }
}
