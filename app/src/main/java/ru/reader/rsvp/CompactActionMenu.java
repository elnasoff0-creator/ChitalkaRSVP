package ru.reader.rsvp;

import android.content.Context;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;

/** Shared visual dimensions for overflow sheets and anchored overflow menus. */
final class CompactActionMenu {
    static final int WIDTH=320,ROW=48,GAP=4,ICON=20,TEXT=15,HEADING=16,RADIUS=16;
    static final float DIM=.15f,MAX_HEIGHT=.60f;
    static int dp(Context c,float n){return Math.round(c.getResources().getDisplayMetrics().density*n);}
    static Rect available(View v){Rect rect=new Rect();v.getWindowVisibleDisplayFrame(rect);if(rect.width()<=0||rect.height()<=0)rect.set(0,0,v.getResources().getDisplayMetrics().widthPixels,v.getResources().getDisplayMetrics().heightPixels);return rect;}
    static int width(Context c,Rect rect){return Math.max(1,Math.min(dp(c,WIDTH),rect.width()-dp(c,16)));}
    static int listHeight(Context c,Rect rect,View rows,int width,int chrome){rows.measure(View.MeasureSpec.makeMeasureSpec(Math.max(1,width),View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));return Math.max(dp(c,ROW),Math.min(rows.getMeasuredHeight(),(int)(rect.height()*MAX_HEIGHT)-chrome));}
    static GradientDrawable background(Context c,int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(c,radius));return d;}
    static ScrollView scroll(Context c,LinearLayout rows){ScrollView scroll=new ScrollView(c);scroll.setFillViewport(false);scroll.setVerticalScrollBarEnabled(true);scroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);scroll.addView(rows,new ScrollView.LayoutParams(-1,-2));return scroll;}
}
