package ru.reader.rsvp;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ImageSpan;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/** One drawable for selection and completed status; tint is provided by the caller. */
final class SelectionMark {
    private SelectionMark(){}
    private static int dp(Context c,int n){return Math.round(c.getResources().getDisplayMetrics().density*n);}
    static ImageView view(Context c,int color,String description){
        ImageView v=new ImageView(c);v.setImageResource(R.drawable.ic_download_chapter_complete);
        v.setColorFilter(color);v.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        v.setLayoutParams(new LinearLayout.LayoutParams(dp(c,24),dp(c,24)));v.setContentDescription(description);return v;
    }
    private static Drawable drawable(Context c,int color){
        Drawable d=c.getDrawable(R.drawable.ic_download_chapter_complete).mutate();d.setTint(color);
        d.setBounds(0,0,dp(c,18),dp(c,18));return d;
    }
    static void attach(TextView v,int color,boolean leading){
        Drawable d=drawable(v.getContext(),color);v.setCompoundDrawablePadding(dp(v.getContext(),7));
        v.setCompoundDrawablesRelative(leading?d:null,null,leading?null:d,null);
    }
    static CharSequence completedLabel(Context c,String label,boolean complete){
        if(!complete)return label;
        // Keep a spoken fallback for accessibility while rendering one shared vector.
        String suffix="  Готово";SpannableString s=new SpannableString(label+suffix);
        s.setSpan(new ImageSpan(drawable(c,UiColorScheme.success(c)),ImageSpan.ALIGN_BOTTOM),label.length()+2,s.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }
}
