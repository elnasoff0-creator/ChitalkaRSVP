package ru.reader.rsvp;

import android.content.Context;
import android.graphics.Paint;
import android.text.Layout;
import android.text.Spannable;
import android.text.Spanned;
import android.text.style.LineHeightSpan;
import android.text.style.UpdateLayout;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** Real visual-line inserts. Text, UTF-16 offsets, spans and word maps are unchanged.
 * The native Layout reserves a measured gap; real child views occupy that gap.
 * A change in width, typeface or font size automatically relocates the insert. */
final class ReaderInlineFrame extends FrameLayout {
    static final class Insert {
        final String id; final int offset; final View card; int height,cap=-1;
        Insert(String id,int offset,View card){this.id=id;this.offset=offset;this.card=card;}
    }
    private final TextView text;
    private final List<Insert> inserts=new ArrayList<>();
    private Spannable attached;
    private GapSpan gap;
    private int[] previousOffsets=new int[0],previousHeights=new int[0];
    private float previousMultiplier=1f;
    private android.animation.ValueAnimator collapse;
    private Insert collapsing;
    ReaderInlineFrame(Context c,TextView text){super(c);this.text=text;addView(text,new LayoutParams(-1,-2));}
    void replace(List<Insert> values){
        stopAnimation();
        for(Insert old:inserts)removeView(old.card);
        inserts.clear();inserts.addAll(values);
        for(Insert insert:inserts)addView(insert.card,new LayoutParams(-1,-2));
        requestLayout();
    }
    private void stopAnimation(){if(collapse!=null){android.animation.ValueAnimator old=collapse;collapse=null;old.cancel();}if(collapsing!=null){Insert item=collapsing;collapsing=null;inserts.remove(item);removeView(item.card);requestLayout();}}
    /** Store deletion precedes this purely visual collapse. Recycling is safe. */
    boolean collapse(String id){
        if(collapse!=null)return false;
        Insert target=null;for(Insert insert:inserts)if(insert.id.equals(id)){target=insert;break;}
        if(target==null||target.height<=0||!isAttachedToWindow())return false;
        if(android.os.Build.VERSION.SDK_INT>=26&&!android.animation.ValueAnimator.areAnimatorsEnabled())return false;
        final Insert item=target;collapsing=item;final int full=item.height;collapse=android.animation.ValueAnimator.ofInt(full,0);final android.animation.ValueAnimator anim=collapse;
        anim.setDuration(160);anim.addUpdateListener(a->{if(collapse!=anim)return;item.cap=(Integer)a.getAnimatedValue();item.card.setAlpha(item.cap/(float)full);requestLayout();});
        anim.addListener(new android.animation.AnimatorListenerAdapter(){@Override public void onAnimationEnd(android.animation.Animator a){if(collapse!=anim)return;collapse=null;collapsing=null;inserts.remove(item);removeView(item.card);requestLayout();}});anim.start();return true;
    }
    @Override protected void onDetachedFromWindow(){stopAnimation();super.onDetachedFromWindow();}
    private void updateGap(){
        Spannable current=text.getText() instanceof Spannable?(Spannable)text.getText():null;
        int[] offsets=new int[inserts.size()],heights=new int[inserts.size()];
        for(int i=0;i<inserts.size();i++){offsets[i]=inserts.get(i).offset;heights[i]=inserts.get(i).height;}
        float multiplier=text.getLineSpacingMultiplier();
        if(current==attached&&java.util.Arrays.equals(offsets,previousOffsets)&&java.util.Arrays.equals(heights,previousHeights)&&multiplier==previousMultiplier)return;
        if(attached!=null&&gap!=null)attached.removeSpan(gap);
        attached=current;previousOffsets=offsets;previousHeights=heights;previousMultiplier=multiplier;gap=null;
        if(current!=null&&current.length()>0&&!inserts.isEmpty()){
            gap=new GapSpan(offsets,heights,multiplier);
            current.setSpan(gap,0,current.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        text.forceLayout();
    }
    @Override protected void onMeasure(int widthSpec,int heightSpec){
        int width=MeasureSpec.getSize(widthSpec);
        int exact=MeasureSpec.makeMeasureSpec(width,MeasureSpec.EXACTLY);
        int free=MeasureSpec.makeMeasureSpec(0,MeasureSpec.UNSPECIFIED);
        for(Insert insert:inserts){insert.card.measure(exact,free);insert.height=insert.cap<0?insert.card.getMeasuredHeight():Math.min(insert.cap,insert.card.getMeasuredHeight());}
        updateGap();text.measure(exact,free);
        setMeasuredDimension(width,text.getMeasuredHeight());
    }
    @Override protected void onLayout(boolean changed,int left,int top,int right,int bottom){
        text.layout(0,0,right-left,text.getMeasuredHeight());
        Layout layout=text.getLayout();if(layout==null||text.length()==0)return;
        java.util.TreeMap<Integer,List<Insert>> lines=new java.util.TreeMap<>();
        for(Insert insert:inserts){int line=layout.getLineForOffset(Math.max(0,Math.min(text.length()-1,insert.offset)));lines.computeIfAbsent(line,k->new ArrayList<>()).add(insert);}
        for(java.util.Map.Entry<Integer,List<Insert>> line:lines.entrySet()){
            int total=0;for(Insert insert:line.getValue())total+=insert.height;
            int y=text.getTotalPaddingTop()+layout.getLineBottom(line.getKey())-total;
            for(Insert insert:line.getValue()){insert.card.layout(0,y,right-left,y+insert.height);y+=insert.height;}
        }
    }
    /** Android applies the spacing multiplier to descent on non-final lines.
     * Reserve only on the line containing the selection's final character. */
    private static final class GapSpan implements LineHeightSpan,UpdateLayout {
        final int[] offsets,heights;final float multiplier;
        GapSpan(int[] offsets,int[] heights,float multiplier){this.offsets=offsets;this.heights=heights;this.multiplier=multiplier;}
        @Override public void chooseHeight(CharSequence value,int start,int end,int spanstartv,int v,Paint.FontMetricsInt fm){
            int total=InlineLineGeometry.heightForLine(offsets,heights,start,end);
            if(total==0)return;
            int extra=InlineLineGeometry.reservedDescent(total,multiplier,end>=value.length());
            fm.descent+=extra;fm.bottom+=extra;
        }
    }
    static int lineCenter(TextView text,Layout lines,int line){Paint.FontMetricsInt fm=text.getPaint().getFontMetricsInt();return lines.getLineBaseline(line)+(fm.ascent+fm.descent)/2;}
    static int inkBottom(TextView text,Layout lines,int line){return lines.getLineBaseline(line)+text.getPaint().getFontMetricsInt().descent;}
}
