package ru.reader.rsvp;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.text.Layout;
import android.text.Spanned;
import android.text.TextPaint;
import android.text.style.MetricAffectingSpan;
import android.widget.TextView;

/** Draw backgrounds inside font ascent/descent, not the full Android line box.
 * Layout still owns glyph positions, wrapping, selection geometry and bidi runs.
 * Background markers are appearance-only, so TTS updates do not reflow the text.
 */
class ReaderHighlightTextView extends TextView {
    private final Paint fill=new Paint();
    private final Path selection=new Path();
    private final Rect clip=new Rect();
    private final TextPaint measure=new TextPaint();
    private final Paint.FontMetrics metrics=new Paint.FontMetrics();
    ReaderHighlightTextView(Context context){super(context);}
    @Override protected void onDraw(Canvas canvas){
        Layout layout=getLayout();CharSequence text=getText();
        if(layout!=null&&text instanceof Spanned&&text.length()>0){
            Spanned spans=(Spanned)text;int save=canvas.save();
            // Same origin as TextView's actual text layout (including gravity).
            canvas.translate(getCompoundPaddingLeft(),getTotalPaddingTop());
            canvas.clipRect(getScrollX(),getScrollY(),getScrollX()+getWidth()-getCompoundPaddingLeft()-getCompoundPaddingRight(),getScrollY()+getHeight()-getTotalPaddingTop()-getTotalPaddingBottom());
            if(canvas.getClipBounds(clip)){
                int first=layout.getLineForVertical(clip.top),last=layout.getLineForVertical(clip.bottom);
                int from=layout.getLineStart(first),to=layout.getLineEnd(last);
                for(ReaderBackgroundSpan marker:spans.getSpans(from,to,ReaderBackgroundSpan.class))drawRange(canvas,layout,spans,marker,marker.color,first,last);
                // The live word is always on top, independent of span insertion order.
                for(ReaderWordHighlightSpan word:spans.getSpans(from,to,ReaderWordHighlightSpan.class))if(word.usesCanvas())drawRange(canvas,layout,spans,word,word.backgroundColor(),first,last);
            }
            canvas.restoreToCount(save);
        }
        super.onDraw(canvas);
    }
    private void drawRange(Canvas canvas,Layout layout,Spanned text,Object marker,int color,int first,int last){
        if((color>>>24)==0)return;
        int start=text.getSpanStart(marker),end=text.getSpanEnd(marker);if(start<0||end<=start)return;
        int a=Math.max(first,layout.getLineForOffset(start)),b=Math.min(last,layout.getLineForOffset(end-1));
        fill.setColor(color);
        for(int line=a;line<=b;line++){
            int x=Math.max(start,layout.getLineStart(line)),y=Math.min(end,layout.getLineVisibleEnd(line));
            // Android may return the full final line including trailing spaces.
            while(y>x&&(Character.isWhitespace(text.charAt(y-1))||Character.isSpaceChar(text.charAt(y-1))))y--;
            if(y<=x)continue; // do not paint blank/newline-only rows
            float baseline=layout.getLineBaseline(line);
            float left=layout.getLineLeft(line),right=layout.getLineRight(line);
            if(right<=left)continue;
            // Measure each metric run independently: an enlarged cursor word must
            // not expand the background of all neighboring words on that line.
            int run=x;
            while(run<y){
                int next=text.nextSpanTransition(run,y,MetricAffectingSpan.class);
                if(next<=run)break;
                measure.set(getPaint());
                for(MetricAffectingSpan style:text.getSpans(run,next,MetricAffectingSpan.class))style.updateMeasureState(measure);
                measure.getFontMetrics(metrics);
                float top=baseline+metrics.ascent,bottom=baseline+metrics.descent;
                if(bottom>top){
                    selection.reset();layout.getSelectionPath(run,next,selection);
                    int save=canvas.save();canvas.clipPath(selection);
                    // Clip horizontally to the actual visual line, not the paragraph width.
                    canvas.drawRect(left,top,right,bottom,fill);canvas.restoreToCount(save);
                }
                run=next;
            }
        }
    }
}
