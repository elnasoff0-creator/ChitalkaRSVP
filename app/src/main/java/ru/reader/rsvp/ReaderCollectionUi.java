package ru.reader.rsvp;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.function.IntSupplier;

/** Shared reader archive header, close button, dropdown and circular icon counts. */
final class ReaderCollectionUi {
    private ReaderCollectionUi(){}
    static int dp(Activity a,int v){return Math.round(v*a.getResources().getDisplayMetrics().density);}
    static void header(Activity a,LinearLayout root,String title){
        AppToolbar.add(a,root,title);
        LinearLayout bar=(LinearLayout)root.getChildAt(root.getChildCount()-1);
        bar.addView(close(a,a::finish),new LinearLayout.LayoutParams(dp(a,44),dp(a,44)));
    }
    static ImageView close(Activity a,Runnable action){
        ImageView icon=new ImageView(a);icon.setImageResource(R.drawable.ic_reader_collection_close);
        int neutral=UiColorScheme.neutral(a);icon.setColorFilter(ReaderButtonColors.contrastingText(neutral));
        icon.setPadding(dp(a,10),dp(a,10),dp(a,10),dp(a,10));icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        icon.setBackground(CompactActionMenu.background(a,neutral,13));icon.setContentDescription("Закрыть");icon.setOnClickListener(v->action.run());return icon;
    }
    static View sorting(Activity a,boolean date,java.util.function.IntConsumer choice){
        return new ColorPickerUi(a,UiColorScheme.neutral(a)).textSelector("Сортировка",new String[]{"По порядку","По дате"},date?1:0,choice);
    }
    /** A horizontal swipe is a UI action, not an ItemTouchHelper removal. Keep stable rows. */
    static void swipes(androidx.recyclerview.widget.RecyclerView list,java.util.function.BiConsumer<androidx.recyclerview.widget.RecyclerView.ViewHolder,Boolean> action){
        final int slop=android.view.ViewConfiguration.get(list.getContext()).getScaledTouchSlop();
        final float threshold=48*list.getResources().getDisplayMetrics().density;
        list.addOnItemTouchListener(new androidx.recyclerview.widget.RecyclerView.SimpleOnItemTouchListener(){
            float x,y;boolean candidate,captured;androidx.recyclerview.widget.RecyclerView.ViewHolder holder;
            @Override public boolean onInterceptTouchEvent(androidx.recyclerview.widget.RecyclerView rv,android.view.MotionEvent e){
                switch(e.getActionMasked()){
                    case android.view.MotionEvent.ACTION_DOWN:
                        x=e.getX();y=e.getY();View child=rv.findChildViewUnder(x,y);holder=child==null?null:rv.getChildViewHolder(child);candidate=holder!=null;captured=false;break;
                    case android.view.MotionEvent.ACTION_POINTER_DOWN:case android.view.MotionEvent.ACTION_CANCEL:case android.view.MotionEvent.ACTION_UP:candidate=false;break;
                    case android.view.MotionEvent.ACTION_MOVE:
                        if(!candidate)break;float dx=e.getX()-x,dy=e.getY()-y;
                        if(Math.abs(dy)>slop&&Math.abs(dy)>=Math.abs(dx)){candidate=false;break;}
                        if(Math.abs(dx)>slop&&Math.abs(dx)>1.35f*Math.abs(dy)){captured=true;return true;}break;
                }return false;
            }
            @Override public void onTouchEvent(androidx.recyclerview.widget.RecyclerView rv,android.view.MotionEvent e){
                if(e.getActionMasked()==android.view.MotionEvent.ACTION_POINTER_DOWN)captured=false;
                if(e.getActionMasked()==android.view.MotionEvent.ACTION_UP){float dx=e.getX()-x,dy=e.getY()-y;
                    if(captured&&holder!=null&&holder.getBindingAdapterPosition()!=androidx.recyclerview.widget.RecyclerView.NO_POSITION&&Math.abs(dx)>=threshold&&Math.abs(dx)>1.25f*Math.abs(dy))action.accept(holder,dx<0);
                    captured=false;candidate=false;holder=null;
                }else if(e.getActionMasked()==android.view.MotionEvent.ACTION_CANCEL){captured=false;candidate=false;holder=null;}
            }
        });
    }
    static View countedIcon(Activity a,int icon,int ink,IntSupplier count){
        FrameLayout frame=new FrameLayout(a);frame.setClipChildren(false);
        ImageView image=new ImageView(a);image.setImageResource(icon);image.setColorFilter(ink);
        FrameLayout.LayoutParams ip=new FrameLayout.LayoutParams(dp(a,24),dp(a,24),Gravity.START|Gravity.BOTTOM);frame.addView(image,ip);
        TextView badge=new TextView(a);badge.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP,10);badge.setTypeface(Typeface.DEFAULT,Typeface.BOLD);badge.setGravity(Gravity.CENTER);badge.setIncludeFontPadding(false);
        badge.setSingleLine(true);badge.setTextColor(UiColorScheme.onAccent(a));
        GradientDrawable bg=new GradientDrawable();bg.setShape(GradientDrawable.OVAL);bg.setColor(UiColorScheme.accent(a));badge.setBackground(bg);
        frame.addView(badge,new FrameLayout.LayoutParams(dp(a,20),dp(a,20),Gravity.END|Gravity.TOP));
        final Runnable update=new Runnable(){public void run(){
            int n=count.getAsInt();String text=n==-1?"…":n<0?"!":Integer.toString(n);badge.setText(text);
            int size=dp(a,Math.max(18,9+text.length()*6));FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)badge.getLayoutParams();lp.width=size;lp.height=size;badge.setLayoutParams(lp);
            frame.setContentDescription(n==-1?"Подсчёт":n<0?"Не удалось подсчитать":text);
            if(n==-1&&frame.isAttachedToWindow())frame.postDelayed(this,250);
        }};
        frame.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener(){public void onViewAttachedToWindow(View v){update.run();}public void onViewDetachedFromWindow(View v){frame.removeCallbacks(update);}});
        update.run();return frame;
    }
}
