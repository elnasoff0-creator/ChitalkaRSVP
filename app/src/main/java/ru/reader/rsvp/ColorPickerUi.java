package ru.reader.rsvp;

import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListPopupWindow;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.IntConsumer;

/** Compact native, anchored and scrollable color/theme selectors and a single RGB editor. */
final class ColorPickerUi {
    private static final int[] CHANNELS={0xffdc2626,0xff16803c,0xff1769e8};
    private static final int[] CHANNELS_DARK={0xffff7777,0xff64db85,0xff73aaff};
    private static final String[] CHANNEL_NAMES={"Красный (R)","Зелёный (G)","Синий (B)"};
    private static final int[] PALETTE={0xffe53935,0xff43a047,0xff1e88e5,0xfffbc02d,0xfffb8c00,0xff8e24aa,0xffec407a,0xff26a69a,0xff757575,0xffffffff,0xff202020,0xff30221e,0xffa26949,0xfff3e7d5};
    private static final String[] NAMES={"Красный","Зелёный","Синий","Жёлтый","Оранжевый","Фиолетовый","Розовый","Бирюзовый","Серый","Белый","Чёрный","Коричневый","Тёплый","Сепия"};
    private final Context c; private final int surface,ink;
    ColorPickerUi(Context c,int surface){this.c=c;this.surface=surface;ink=ReaderButtonColors.contrastingText(surface);}
    private int dp(int n){return Math.round(c.getResources().getDisplayMetrics().density*n);}
    private GradientDrawable shape(int color,int radius,boolean border){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));if(border)d.setStroke(dp(1),UiColorScheme.blend(surface,ink,.25f));return d;}
    private TextView text(String s,int sp){TextView v=new TextView(c);v.setText(s);v.setTextSize(sp);v.setTextColor(ink);return v;}
    private LinearLayout column(){LinearLayout l=new LinearLayout(c);l.setOrientation(LinearLayout.VERTICAL);return l;}
    private LinearLayout row(){LinearLayout l=new LinearLayout(c);l.setOrientation(LinearLayout.HORIZONTAL);l.setGravity(Gravity.CENTER_VERTICAL);return l;}
    static String name(int color){for(int i=0;i<PALETTE.length;i++)if(PALETTE[i]==color)return NAMES[i];return ColorValue.hex(color);}
    private void setIcon(ImageView image,int id){
        if(id==R.drawable.ic_reading_theme_day||id==R.drawable.ic_reading_theme_night||id==R.drawable.ic_reading_theme_soft||id==R.drawable.ic_reading_theme_sepia||id==R.drawable.ic_reading_theme_custom){
            android.content.res.Resources.Theme theme=c.getResources().newTheme();theme.setTo(c.getTheme());theme.applyStyle(ink==Color.WHITE?R.style.ReadingIconDark:R.style.ReadingIconLight,true);image.setImageDrawable(c.getResources().getDrawable(id,theme).mutate());
        }else{image.setImageResource(id);image.setColorFilter(ink);}
    }
    private View swatch(int color){TextView v=text(color==0?"—":"",12);v.setGravity(Gravity.CENTER);v.setBackground(shape(color==0?surface:color,30,true));return v;}
    static final class Choice {
        final String label;final int color,icon;final boolean selected,showHex;final Runnable action;
        Choice(String label,int color,int icon,boolean selected,boolean showHex,Runnable action){this.label=label;this.color=color;this.icon=icon;this.selected=selected;this.showHex=showHex;this.action=action;}
    }
    View color(String label,int selected,int initial,String noneLabel,int[] oldPalette,boolean compact,IntConsumer commit){
        ArrayList<Choice> options=new ArrayList<>();
        if(noneLabel!=null)options.add(new Choice(noneLabel,0,0,selected==0,false,()->commit.accept(0)));
        appendColorChoices(options,selected,initial,oldPalette,commit);
        String known=name(selected);String code=ColorValue.hex(selected);
        String value=selected==0?(noneLabel==null?"Без цвета":noneLabel):(known.equals(code)?code:known+" · "+code);
        return selector(label,value,selected,0,compact,options);
    }
    void appendColorChoices(List<Choice> options,int selected,int initial,IntConsumer commit){appendColorChoices(options,selected,initial,null,commit);}
    private void appendColorChoices(List<Choice> options,int selected,int initial,int[] oldPalette,IntConsumer commit){
        LinkedHashMap<Integer,String> all=new LinkedHashMap<>();
        for(int i=0;i<PALETTE.length;i++)all.put(PALETTE[i],NAMES[i]);
        if(oldPalette!=null)for(int color:oldPalette)if(color!=0)all.putIfAbsent(color,name(color));
        // A saved custom value is never lost or silently converted to a preset.
        if(selected!=0)all.putIfAbsent(selected,"Текущий цвет");
        for(java.util.Map.Entry<Integer,String> e:all.entrySet()){
            int color=e.getKey();options.add(new Choice(e.getValue(),color,0,color==selected,true,()->commit.accept(color)));
        }
        options.add(0,new Choice("Пользовательский цвет…",0,R.drawable.ic_reading_theme_custom,false,false,()->rgbDialog(selected==0?initial:selected,commit)));
        options.add(1,new Choice("",0,0,false,false,null));
    }
    View selector(String label,String value,int color,int icon,boolean compact,List<Choice> options){
        boolean stacked=compact||c.getResources().getConfiguration().screenWidthDp<340||c.getResources().getConfiguration().fontScale>1.3f;
        LinearLayout outer=stacked?column():row();outer.setPadding(dp(9),dp(6),dp(9),dp(6));outer.setBackground(shape(surface,12,true));outer.setMinimumHeight(dp(48));
        TextView title=text(label,compact?12:15);outer.addView(title,stacked?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,1));
        LinearLayout summary=row();summary.setPadding(0,dp(3),0,0);
        if(icon!=0){ImageView image=new ImageView(c);setIcon(image,icon);image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);summary.addView(image,new LinearLayout.LayoutParams(dp(23),dp(23)));}
        else summary.addView(swatch(color),new LinearLayout.LayoutParams(dp(20),dp(20)));
        TextView valueView=text(value,compact?11:13);valueView.setPadding(dp(5),0,dp(2),0);valueView.setMaxLines(2);valueView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if(compact){View spacer=new View(c);summary.addView(spacer,new LinearLayout.LayoutParams(0,1,1));}else summary.addView(valueView,new LinearLayout.LayoutParams(0,-2,1));
        TextView arrow=text("▾",18);summary.addView(arrow,new LinearLayout.LayoutParams(-2,-2));outer.addView(summary,stacked?new LinearLayout.LayoutParams(-1,-2):new LinearLayout.LayoutParams(0,-2,1));
        outer.setContentDescription(label+": "+value+". Выбрать");outer.setFocusable(true);outer.setOnClickListener(v->showChoices(outer,options));return outer;
    }
    /** A full-width dropdown with no visible heading, icon or color swatch. */
    View textSelector(String accessibilityLabel,String[] labels,int selected,IntConsumer commit){
        return textSelector(accessibilityLabel,labels,selected,0,commit);
    }
    /** Optional themed vector arrow; existing callers retain their original presentation. */
    View textSelector(String accessibilityLabel,String[] labels,int selected,int arrowIcon,IntConsumer commit){
        final int[] index={Math.max(0,Math.min(labels.length-1,selected))};
        LinearLayout outer=row();outer.setPadding(dp(9),dp(6),dp(9),dp(6));
        outer.setBackground(shape(surface,12,true));outer.setMinimumHeight(dp(48));
        TextView valueView=text(labels[index[0]],15);valueView.setMaxLines(2);
        valueView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        outer.addView(valueView,new LinearLayout.LayoutParams(0,-2,1));
        if(arrowIcon!=0){
            ImageView arrow=new ImageView(c);setIcon(arrow,arrowIcon);arrow.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            LinearLayout.LayoutParams ap=new LinearLayout.LayoutParams(dp(20),dp(20));ap.leftMargin=dp(8);outer.addView(arrow,ap);
        }else{
            TextView arrow=text("▾",18);arrow.setPadding(dp(8),0,0,0);
            outer.addView(arrow,new LinearLayout.LayoutParams(-2,-2));
        }
        Runnable refresh=()->{valueView.setText(labels[index[0]]);outer.setContentDescription(accessibilityLabel+": "+labels[index[0]]+". Выбрать");};
        refresh.run();outer.setFocusable(true);
        outer.setOnClickListener(v->{
            if(!outer.isEnabled())return;
            ArrayList<Choice> options=new ArrayList<>();
            for(int i=0;i<labels.length;i++){
                final int choice=i;
                options.add(new Choice(labels[i],0,0,index[0]==i,false,()->{
                    if(!outer.isEnabled())return;
                    index[0]=choice;commit.accept(choice);refresh.run();
                }));
            }
            showChoices(outer,options,true);
        });
        return outer;
    }
    private void showChoices(View anchor,List<Choice> options){showChoices(anchor,options,false);}
    private void showChoices(View anchor,List<Choice> options,boolean textOnly){
        ListPopupWindow popup=new ListPopupWindow(c);popup.setAnchorView(anchor);popup.setModal(true);
        popup.setBackgroundDrawable(shape(surface,12,true));popup.setInputMethodMode(ListPopupWindow.INPUT_METHOD_NOT_NEEDED);
        Rect visible=new Rect();anchor.getWindowVisibleDisplayFrame(visible);
        int width=Math.min(Math.max(anchor.getWidth(),dp(290)),Math.max(dp(80),visible.width()-dp(16)));
        popup.setWidth(width);int[] location=new int[2];anchor.getLocationOnScreen(location);
        popup.setHorizontalOffset(Math.min(0,visible.right-dp(8)-location[0]-width));
        // Native ListPopupWindow selects above/below the anchor and scrolls the items.
        popup.setHeight(ViewGroup.LayoutParams.WRAP_CONTENT);
        popup.setAdapter(new BaseAdapter(){
            public int getCount(){return options.size();}public Object getItem(int i){return options.get(i);}public long getItemId(int i){return i;}
            public boolean areAllItemsEnabled(){return false;}public boolean isEnabled(int i){return options.get(i).action!=null;}
            public View getView(int i,View unused,ViewGroup parent){
                Choice choice=options.get(i);if(choice.action==null){View line=new View(c);line.setBackgroundColor(UiColorScheme.blend(surface,ink,.25f));line.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1,dp(1)));return line;}LinearLayout item=row();item.setMinimumHeight(dp(48));item.setPadding(dp(11),dp(7),dp(11),dp(7));
                if(choice.selected)item.setBackground(shape(UiColorScheme.blend(surface,UiColorScheme.accent(c),.16f),8,false));
                if(choice.icon!=0){ImageView icon=new ImageView(c);setIcon(icon,choice.icon);icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);item.addView(icon,new LinearLayout.LayoutParams(dp(24),dp(24)));}
                else if(!textOnly)item.addView(swatch(choice.color),new LinearLayout.LayoutParams(dp(23),dp(23)));
                LinearLayout words=column();words.setPadding(dp(textOnly?0:10),0,dp(5),0);words.addView(text(choice.label,15));
                if(choice.showHex)words.addView(text(ColorValue.hex(choice.color),12));
                item.addView(words,new LinearLayout.LayoutParams(0,-2,1));
                if(choice.selected){item.addView(SelectionMark.view(c,UiColorScheme.accent(c),"Выбрано"));}
                return item;
            }
        });
                View.OnAttachStateChangeListener detach=new View.OnAttachStateChangeListener(){public void onViewAttachedToWindow(View v){}public void onViewDetachedFromWindow(View v){popup.dismiss();}};
        anchor.addOnAttachStateChangeListener(detach);popup.setOnDismissListener(()->anchor.removeOnAttachStateChangeListener(detach));
        popup.setOnItemClickListener((parent,view,position,id)->{Runnable action=options.get(position).action;if(action!=null){popup.dismiss();action.run();}});popup.show();
    }
    private void rgbDialog(int initial,IntConsumer commit){
        final int[] color={initial==0?0xffa26949:initial};final boolean[] syncing={false};
        LinearLayout content=column();content.setPadding(dp(18),dp(8),dp(18),dp(8));
        ScrollView scroll=new ScrollView(c);scroll.setFillViewport(false);scroll.addView(content,new ScrollView.LayoutParams(-1,-2));
        content.addView(text("Код цвета (HEX)",14));LinearLayout hexRow=row();
        EditText hex=new EditText(c);hex.setTextColor(ink);hex.setSingleLine(true);hex.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);hex.setFilters(new InputFilter[]{new InputFilter.LengthFilter(7)});hex.setText(ColorValue.hex(color[0]));
        hexRow.addView(hex,new LinearLayout.LayoutParams(0,-2,1));View preview=new View(c);preview.setBackground(shape(color[0],8,true));LinearLayout.LayoutParams sw=new LinearLayout.LayoutParams(dp(48),dp(48));sw.leftMargin=dp(12);hexRow.addView(preview,sw);content.addView(hexRow);
        EditText[] fields=new EditText[3];SeekBar[] bars=new SeekBar[3];
        for(int i=0;i<3;i++){
            LinearLayout labelRow=row();TextView label=text(CHANNEL_NAMES[i],15);label.setTextColor(ink==Color.WHITE?CHANNELS_DARK[i]:CHANNELS[i]);label.setTypeface(Typeface.DEFAULT,Typeface.BOLD);labelRow.addView(label,new LinearLayout.LayoutParams(0,-2,1));
            EditText field=new EditText(c);field.setSingleLine(true);field.setTextColor(ink);field.setGravity(Gravity.CENTER);field.setInputType(InputType.TYPE_CLASS_NUMBER);field.setFilters(new InputFilter[]{new InputFilter.LengthFilter(3)});field.setText(String.valueOf(ColorValue.channel(color[0],i)));fields[i]=field;labelRow.addView(field,new LinearLayout.LayoutParams(dp(76),-2));content.addView(labelRow);
            SeekBar bar=new SeekBar(c);bar.setMax(255);bar.setProgress(ColorValue.channel(color[0],i));bar.setTag(UiColorScheme.RGB_CHANNEL_TAG);ColorStateList tint=ColorStateList.valueOf(ink==Color.WHITE?CHANNELS_DARK[i]:CHANNELS[i]);bar.setProgressTintList(tint);bar.setThumbTintList(tint);bar.setProgressBackgroundTintList(ColorStateList.valueOf((tint.getDefaultColor()&0xffffff)|0x44000000));bars[i]=bar;content.addView(bar,new LinearLayout.LayoutParams(-1,dp(44)));
        }
        TextView sample=text("Пример цвета текста",16);sample.setGravity(Gravity.CENTER);sample.setPadding(0,dp(7),0,dp(7));sample.setTextColor(color[0]);content.addView(sample);
        TextView fill=text("Пример цвета фона",16);fill.setGravity(Gravity.CENTER);fill.setPadding(dp(6),dp(10),dp(6),dp(10));fill.setTextColor(ReaderButtonColors.contrastingText(color[0]));fill.setBackground(shape(color[0],8,true));content.addView(fill);
        TextView heading=text("Пользовательский цвет (RGB)",20);heading.setTypeface(Typeface.DEFAULT,Typeface.BOLD);heading.setPadding(dp(18),dp(15),dp(18),dp(6));
        AlertDialog dialog=new RoundedDialogs.Builder(c).setCustomTitle(heading).setView(scroll).setNegativeButton("Отмена",null).setPositiveButton("Применить",null).create();
        if(dialog.getWindow()!=null){dialog.getWindow().setBackgroundDrawable(shape(surface,18,false));dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN|android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);}
        content.setFocusableInTouchMode(true);content.requestFocus();
        Runnable valid=()->{boolean ok=ColorValue.parse(hex.getText().toString())!=null;for(EditText field:fields)try{int n=Integer.parseInt(field.getText().toString());ok&=n>=0&&n<=255;}catch(NumberFormatException e){ok=false;}if(dialog.getButton(AlertDialog.BUTTON_POSITIVE)!=null)dialog.getButton(AlertDialog.BUTTON_POSITIVE).setEnabled(ok);};
        java.util.function.IntConsumer sync=source->{syncing[0]=true;
            if(source!=3)hex.setText(ColorValue.hex(color[0]));hex.setError(null);
            for(int i=0;i<3;i++){int n=ColorValue.channel(color[0],i);bars[i].setProgress(n);if(source!=i)fields[i].setText(String.valueOf(n));fields[i].setError(null);}
            preview.setBackground(shape(color[0],8,true));sample.setTextColor(color[0]);fill.setTextColor(ReaderButtonColors.contrastingText(color[0]));fill.setBackground(shape(color[0],8,true));syncing[0]=false;valid.run();};
        hex.addTextChangedListener(watch(()->{if(syncing[0])return;Integer parsed=ColorValue.parse(hex.getText().toString());if(parsed==null){hex.setError("Введите #RRGGBB");valid.run();return;}color[0]=parsed;sync.accept(3);}));
        for(int i=0;i<3;i++){
            final int ch=i;
            fields[i].addTextChangedListener(watch(()->{if(syncing[0])return;try{int n=Integer.parseInt(fields[ch].getText().toString());if(n<0||n>255)throw new NumberFormatException();color[0]=ColorValue.replaceChannel(color[0],ch,n);sync.accept(ch);}catch(NumberFormatException ex){fields[ch].setError("0–255");valid.run();}}));
            bars[i].setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){public void onProgressChanged(SeekBar bar,int n,boolean user){if(user&&!syncing[0]){color[0]=ColorValue.replaceChannel(color[0],ch,n);sync.accept(-1);}}public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}});
        }
        dialog.show();dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setTextColor(ink);dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(ink);dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{dialog.dismiss();commit.accept(color[0]);});valid.run();
    }
    private static TextWatcher watch(Runnable callback){return new TextWatcher(){public void beforeTextChanged(CharSequence s,int start,int count,int after){}public void onTextChanged(CharSequence s,int start,int before,int count){}public void afterTextChanged(Editable s){callback.run();}};}
}
