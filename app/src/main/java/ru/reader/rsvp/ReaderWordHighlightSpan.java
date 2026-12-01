package ru.reader.rsvp;

import android.text.TextPaint;
import android.text.style.CharacterStyle;
import android.text.style.UpdateAppearance;

/** Pure draw-state word background: opacity changes never reflow TextView Layout. */
final class ReaderWordHighlightSpan extends CharacterStyle implements UpdateAppearance {
    private final int rgb;
    private int alpha;
    private final int baseAlpha;
    private boolean canvasBackground;
    ReaderWordHighlightSpan(int color){this(color,100);}
    ReaderWordHighlightSpan(int color,int opacityPercent){rgb=color&0x00ffffff;baseAlpha=Math.round(255f*Math.max(0,Math.min(100,opacityPercent))/100f);alpha=baseAlpha;}
    void setOpacity(float opacity){alpha=Math.max(0,Math.min(255,Math.round(baseAlpha*opacity)));}
    void useCanvas(){canvasBackground=true;}
    int backgroundColor(){return (alpha<<24)|rgb;}
    boolean usesCanvas(){return canvasBackground;}
    @Override public void updateDrawState(TextPaint paint){if(!canvasBackground)paint.bgColor=backgroundColor();}
}
