package ru.reader.rsvp;

import android.app.AlertDialog;
import android.content.Context;
import android.text.InputType;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;

/** A tap on an existing numerical label edits the same underlying slider value. */
final class NumericSettingInput {
    private NumericSettingInput(){}
    static void bind(TextView label,SeekBar bar,String title,int min,int step,int divisor){
        label.setFocusable(true);
        label.setOnClickListener(v->{if(bar.isEnabled())show(label.getContext(),title,min,min+bar.getMax()*step,step,divisor,min+bar.getProgress()*step,n->{if(bar.isEnabled())bar.setProgress((n-min)/step);});});
    }
    static void attach(TextView label,String title,int min,int max,int step,int divisor,IntSupplier current,IntConsumer commit){
        label.setFocusable(true);label.setOnClickListener(v->show(label.getContext(),title,min,max,step,divisor,current.getAsInt(),commit));
    }
    static void show(Context c,String title,int min,int max,int step,int divisor,int current,IntConsumer commit){
        LinearLayout panel=new LinearLayout(c);panel.setOrientation(LinearLayout.VERTICAL);int pad=(int)(16*c.getResources().getDisplayMetrics().density+.5f);panel.setPadding(pad,0,pad,0);
        EditText input=new EditText(c);input.setSingleLine(true);int inputType=InputType.TYPE_CLASS_NUMBER|(min<0?InputType.TYPE_NUMBER_FLAG_SIGNED:0)|(divisor>1?InputType.TYPE_NUMBER_FLAG_DECIMAL:0);
        input.setInputType(inputType);
        // Accept both decimal separators, even if the current keyboard uses only one locale.
        if(divisor>1){input.setKeyListener(android.text.method.DigitsKeyListener.getInstance(min<0?"0123456789.,-+":"0123456789.,"));input.setRawInputType(inputType);}
        input.setText(NumericSettingMath.format(current,divisor));input.setSelectAllOnFocus(true);panel.addView(input,new LinearLayout.LayoutParams(-1,-2));
        String range=NumericSettingMath.format(min,divisor)+" – "+NumericSettingMath.format(max,divisor);
        TextView hint=new TextView(c);hint.setText("Допустимое значение: "+range);hint.setTextColor(UiColorScheme.foreground(c));panel.addView(hint);
        AlertDialog dialog=new SwipeDialogs.Builder(c).setTitle(title).setView(panel).setNegativeButton("Отмена",null).setPositiveButton("Применить",null).show();
        Runnable apply=()->{Integer value=NumericSettingMath.parse(input.getText().toString(),min,max,step,divisor);if(value==null){input.setError("Введите допустимое значение: "+range);return;}commit.accept(value);dialog.dismiss();};
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->apply.run());input.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);input.setOnEditorActionListener((v,action,event)->{if(action==android.view.inputmethod.EditorInfo.IME_ACTION_DONE){apply.run();return true;}return false;});
        input.requestFocus();if(dialog.getWindow()!=null)dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE|WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        input.post(()->{if(dialog.isShowing()){input.selectAll();android.view.inputmethod.InputMethodManager keyboard=(android.view.inputmethod.InputMethodManager)c.getSystemService(Context.INPUT_METHOD_SERVICE);if(keyboard!=null)keyboard.showSoftInput(input,android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT);}});
    }
}
