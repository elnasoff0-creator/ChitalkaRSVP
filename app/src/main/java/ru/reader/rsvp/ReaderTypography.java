package ru.reader.rsvp;

import android.graphics.Paint;
import android.widget.TextView;

/** One typography contract for full-text reading and its settings preview. */
final class ReaderTypography {
    private ReaderTypography(){}
    static int clampSpacing(int percent){return Math.max(50,Math.min(200,percent));}
    static int complement(int percent){return 100-Math.max(0,Math.min(100,percent));}
    static int textSize(int size){return Math.max(12,(int)(size*.60f));}
    static float spacingMultiplier(int percent,float naturalHeight,float extra){
        int p=clampSpacing(percent);float requested=1.12f*p/100f;
        // Preserve the established formula for existing settings. Below the old
        // minimum, do not request baseline distances shorter than font metrics.
        if(p<80&&naturalHeight>0)requested=Math.max(requested,1f-extra/naturalHeight);
        return requested;
    }
    static void apply(TextView view,int size,int percent){
        float density=view.getResources().getDisplayMetrics().density;
        float extra=Math.round(density*Math.max(8,size/3));
        Paint.FontMetrics fm=view.getPaint().getFontMetrics();
        view.setLineSpacing(extra,spacingMultiplier(percent,fm.descent-fm.ascent,extra));
    }
}
