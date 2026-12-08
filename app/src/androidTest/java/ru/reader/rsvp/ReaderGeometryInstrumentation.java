package ru.reader.rsvp;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.graphics.Color;
import android.os.Bundle;
import android.text.Layout;
import android.util.TypedValue;
import android.view.View;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;

/** Optional on-device smoke test. Uses the real Android TextView / Layout and FrameLayout. */
public final class ReaderGeometryInstrumentation extends Instrumentation {
    @Override public void onCreate(Bundle arguments){super.onCreate(arguments);start();}
    @Override public void onStart(){
        Bundle result=new Bundle();
        try{
            runOnMainSync(()->exercise(getTargetContext()));
            result.putString("stream","\nPASS: real Android Layout line baselines, offsets, visual gaps, inverse mapping, removal and illustration block measurement\n");
            finish(Activity.RESULT_OK,result);
        }catch(Throwable failure){
            result.putString("stream","\nFAIL: "+android.util.Log.getStackTraceString(failure)+"\n");
            finish(Activity.RESULT_CANCELED,result);
        }
    }
    private static void check(boolean value,String reason){if(!value)throw new AssertionError(reason);}
    private static void layout(ReaderInlineFrame frame,int width){
        frame.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        frame.layout(0,0,width,frame.getMeasuredHeight());
    }
    private static View fixed(Context context,int height){return new View(context){@Override protected void onMeasure(int w,int h){setMeasuredDimension(MeasureSpec.getSize(w),height);}};}
    private static int[] metrics(Layout layout){
        int[] values=new int[layout.getLineCount()*4];for(int i=0;i<layout.getLineCount();i++){values[4*i]=layout.getLineStart(i);values[4*i+1]=layout.getLineEnd(i);values[4*i+2]=layout.getLineBaseline(i);values[4*i+3]=layout.getLineBottom(i);}return values;
    }
    private static void exercise(Context context){
        try(ReaderInlineImageView.Loader loader=new ReaderInlineImageView.Loader()){
            ReaderBookImages.Image picture=new ReaderBookImages.Image(new java.io.File(context.getCacheDir(),"geometry-only.png"),"Test",false,300,600,"");
            int[] cap={360};ReaderInlineImageView image=new ReaderInlineImageView(context,picture,loader,()->cap[0],()->{});
            int width=520;int spec=View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY);
            int free=View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED);
            image.measure(spec,free);check(image.getMeasuredHeight()<=cap[0],"image fits normal page");
            cap[0]=760;image.requestLayout();image.measure(spec,free);check(image.getMeasuredHeight()>360&&image.getMeasuredHeight()<=760,"fullscreen height remeasures image");
        }
        String body="Arthur did not like sitting astride instructor Athena’s orange dragon, Brooks. The dragon was large with a thick neck and particularly powerful wings.\n\nHe took another look at the mysterious card. The sky was bright and the sea was calm.";
        for(int width:new int[]{360,520,760})for(float size:new float[]{20f,32f,48f})for(int spacing:new int[]{80,100,160}){
            ReaderMarginMarksTextView text=new ReaderMarginMarksTextView(context);
            text.setTextColor(Color.BLACK);text.setTextSize(TypedValue.COMPLEX_UNIT_PX,size);text.setPadding(18,9,18,9);text.setText(body,TextView.BufferType.SPANNABLE);ReaderTypography.apply(text,(int)size,spacing);
            ReaderInlineFrame frame=new ReaderInlineFrame(context,text);layout(frame,width);
            Layout source=text.getLayout();check(source!=null&&source.getLineCount()>2,"baseline layout");
            int[] original=metrics(source);int originalHeight=frame.getMeasuredHeight();int first=source.getLineStart(0),third=source.getLineStart(2);
            View a=fixed(context,61),b=fixed(context,23),c=fixed(context,40);
            frame.replace(Arrays.asList(new ReaderInlineFrame.Insert("a",first,a),new ReaderInlineFrame.Insert("b",first,b),new ReaderInlineFrame.Insert("c",third,c)));layout(frame,width);
            Layout current=text.getLayout();check(Arrays.equals(original,metrics(current)),"native metrics unchanged at "+width+"/"+size+"/"+spacing);
            check(frame.getMeasuredHeight()==originalHeight+124,"height = original + exact gaps");
            check(a.getTop()==text.getTotalPaddingTop()+current.getLineBottom(0),"card directly under first line");
            check(b.getTop()==a.getBottom()&&b.getBottom()==a.getTop()+84,"same-line cards do not overlap");
            check(c.getTop()==text.getTotalPaddingTop()+current.getLineBottom(2)+84,"third line insertion");
            for(int i=0;i<current.getLineCount();i++){
                int expected=i==0?0:i<=2?84:124;
                check(ReaderInlineFrame.shift(text,i)==expected,"local shifts");
                int sourceY=(current.getLineTop(i)+current.getLineBottom(i))/2;
                check(ReaderInlineFrame.lineForY(text,current,sourceY+expected)==i,"inverse line hit-test");
            }
            check(body.contentEquals(text.getText()),"original text intact");
            frame.replace(Collections.emptyList());layout(frame,width);
            check(frame.getMeasuredHeight()==originalHeight&&Arrays.equals(original,metrics(text.getLayout())),"geometry restored after removal");
        }
    }
}
