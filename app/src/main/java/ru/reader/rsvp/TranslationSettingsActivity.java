package ru.reader.rsvp;

import android.content.Intent;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

/** Translator settings follow the same themed surfaces, action buttons and
 * explicit selection outlines used by the rest of the settings UI. */
public final class TranslationSettingsActivity extends NavigationActivity {
    private LinearLayout list;private EditText source,target,glossary;private Switch allowed,wifi;
    private String selectedProvider="google";private TextView google,yandex;
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private int surface(){return UiColorScheme.neutral(this);}
    private int ink(){return ReaderButtonColors.contrastingText(surface());}
    private GradientDrawable rounded(int fill,int radius){GradientDrawable d=new GradientDrawable();d.setColor(fill);d.setCornerRadius(dp(radius));return d;}
    private TextView label(String value,int sp,boolean bold){TextView t=new TextView(this);t.setText(value);t.setTextSize(sp);t.setTextColor(ink());t.setTypeface(Typeface.DEFAULT,bold?Typeface.BOLD:Typeface.NORMAL);return t;}
    private LinearLayout section(String title){LinearLayout card=new LinearLayout(this);card.setOrientation(LinearLayout.VERTICAL);card.setBackground(rounded(surface(),16));card.setPadding(dp(12),dp(10),dp(12),dp(10));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.bottomMargin=dp(12);list.addView(card,lp);TextView heading=label(title,18,true);heading.setPadding(0,0,0,dp(9));card.addView(heading);return card;}
    private TextView action(LinearLayout parent,String value,int icon,boolean primary,boolean danger,Runnable run){
        int fill=primary?ReaderButtonColors.accent(this,surface()):ReaderButtonColors.neutral(this,surface());int color=danger?UiColorScheme.error(this):ReaderButtonColors.contrastingText(fill);
        TextView b=label(value,16,primary);b.setTextColor(color);b.setGravity(Gravity.CENTER_VERTICAL);b.setBackground(rounded(fill,15));b.setPadding(dp(14),dp(11),dp(14),dp(11));b.setMinHeight(dp(48));
        if(icon!=0){Drawable drawable=getDrawable(icon);if(drawable!=null){drawable=drawable.mutate();drawable.setTint(color);drawable.setBounds(0,0,dp(20),dp(20));b.setCompoundDrawablesRelative(drawable,null,null,null);b.setCompoundDrawablePadding(dp(10));}}
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(4);lp.bottomMargin=dp(4);parent.addView(b,lp);b.setOnClickListener(v->run.run());return b;
    }
    private void updateProviders(){
        int fill=ReaderButtonColors.neutral(this,surface()),color=ReaderButtonColors.contrastingText(fill);
        for(TextView row:new TextView[]{google,yandex}){boolean checked=row==google?"google".equals(selectedProvider):"yandex".equals(selectedProvider);row.setBackground(UiColorScheme.selectionOutline(this,checked,fill,12));row.setTextColor(color);row.setCompoundDrawablesRelative(null,null,null,null);if(checked)SelectionMark.attach(row,UiColorScheme.accent(this),false);row.setSelected(checked);}
    }
    private EditText field(LinearLayout card,String caption,String value,boolean multi){
        TextView name=label(caption,14,false);name.setPadding(0,dp(6),0,dp(3));card.addView(name);
        EditText edit=new EditText(this);edit.setSingleLine(!multi);if(multi){edit.setMinLines(4);edit.setGravity(Gravity.TOP|Gravity.START);edit.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);}
        else edit.setInputType(android.text.InputType.TYPE_CLASS_TEXT|android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        edit.setText(value);edit.setTextSize(15);edit.setTextColor(ink());edit.setHintTextColor(UiColorScheme.blend(ink(),surface(),.45f));edit.setPadding(dp(12),dp(10),dp(12),dp(10));GradientDrawable bg=rounded(UiColorScheme.blend(surface(),ink(),.055f),10);bg.setStroke(dp(1),UiColorScheme.blend(surface(),ink(),.23f));edit.setBackground(bg);card.addView(edit,new LinearLayout.LayoutParams(-1,-2));return edit;
    }
    private Switch toggle(LinearLayout card,String caption,boolean checked){Switch sw=new Switch(this);sw.setText(caption);sw.setTextSize(15);sw.setTextColor(ink());sw.setChecked(checked);sw.setPadding(dp(4),dp(8),dp(4),dp(8));sw.setMinHeight(dp(48));sw.setShowText(false);int[][] states={{android.R.attr.state_checked},{}};sw.setThumbTintList(new ColorStateList(states,new int[]{UiColorScheme.accent(this),UiColorScheme.blend(surface(),ink(),.35f)}));sw.setTrackTintList(new ColorStateList(states,new int[]{UiColorScheme.selected(this),UiColorScheme.blend(surface(),ink(),.15f)}));card.addView(sw,new LinearLayout.LayoutParams(-1,-2));return sw;}
    @Override public void onCreate(Bundle state){super.onCreate(state);TranslationSettings s=TranslationSettings.read(this);selectedProvider=s.provider;
        LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setBackgroundColor(UiColorScheme.background(this));root.setPadding(dp(13),dp(5),dp(13),dp(10));setContentView(root);SafeSystemBars.install(this);SafeSystemBars.matchBackground(this,UiColorScheme.background(this));AppToolbar.add(this,root,"Переводчик");
        ScrollView scroll=new ScrollView(this);scroll.setFillViewport(true);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));list=new LinearLayout(this);list.setOrientation(LinearLayout.VERTICAL);list.setPadding(0,dp(5),0,dp(10));scroll.addView(list,new ScrollView.LayoutParams(-1,-2));
        LinearLayout engines=section("Движок перевода");google=action(engines,"Google Онлайн",0,false,false,()->{selectedProvider="google";updateProviders();});yandex=action(engines,"Яндекс Онлайн",0,false,false,()->{selectedProvider="yandex";updateProviders();});
        TextView notice=label("Экспериментальные веб-интерфейсы. Доступность сервиса может меняться.",13,false);notice.setPadding(0,dp(6),0,0);engines.addView(notice);updateProviders();
        LinearLayout languages=section("Языки");source=field(languages,"Язык оригинала (auto, en, zh, ja, de…)",s.source,false);target=field(languages,"Язык перевода (ru, en, de…)",s.target,false);
        LinearLayout network=section("Интернет и разрешения");allowed=toggle(network,"Разрешить отправку текста Google или Яндексу",s.allowed);wifi=toggle(network,"Переводить только по Wi-Fi",s.wifi);
        LinearLayout dictionary=section("Словарь переводов");TextView help=label("CSV: Оригинал;Замена. Длинные правила имеют приоритет. Замены применяются к результату перевода.",13,false);dictionary.addView(help);glossary=field(dictionary,"Правила",s.glossary,true);
        action(dictionary,"Импорт CSV",R.drawable.ic_download_action_folder_input,false,false,()->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,71);});
        action(dictionary,"Экспорт CSV",R.drawable.ic_log_share,false,false,()->{Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/csv").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"translation-glossary.csv");startActivityForResult(i,72);});
        LinearLayout cache=section("Кэш переводов");cache.addView(label("Готовые переводы доступны без интернета. Очистка удаляет кэш фрагментов, но сохраняет готовые книги и мини-плашки.",13,false));
        action(cache,"Очистить кэш фрагментов",R.drawable.ic_download_action_trash,false,true,()->new SwipeDialogs.Builder(this).setTitle("Очистить кэш переводов?").setIcon(R.drawable.ic_download_action_trash).setMessage("Готовые книги-переводы и мини-плашки сохранятся.").setNegativeButton("Отмена",null).setPositiveButton("Очистить",(d,w)->new Thread(()->TranslationCache.clear(getApplicationContext()),"translation-cache-clear").start()).show());
        if(state!=null){selectedProvider=state.getString("provider",selectedProvider);source.setText(state.getString("source",s.source));target.setText(state.getString("target",s.target));glossary.setText(state.getString("glossary",s.glossary));allowed.setChecked(state.getBoolean("allowed",s.allowed));wifi.setChecked(state.getBoolean("wifi",s.wifi));updateProviders();}
        // A fixed save action, rather than a button below a potentially long dictionary.
        action(root,"Сохранить",R.drawable.ic_save_local,true,false,()->{if(save())finish();});
    }
    @Override protected void onSaveInstanceState(Bundle out){out.putString("provider",selectedProvider);out.putString("source",source.getText().toString());out.putString("target",target.getText().toString());out.putString("glossary",glossary.getText().toString());out.putBoolean("allowed",allowed.isChecked());out.putBoolean("wifi",wifi.isChecked());super.onSaveInstanceState(out);}
    private boolean save(){try{String g=glossary.getText().toString();if(g.length()>262144)throw new IllegalArgumentException("Словарь слишком большой");TranslationGlossary.parse(g);TranslationSettings.prefs(this).edit().putString(TranslationSettings.PROVIDER,selectedProvider).putString(TranslationSettings.SOURCE,TranslationSettings.language(source.getText().toString(),true)).putString(TranslationSettings.TARGET,TranslationSettings.language(target.getText().toString(),false)).putString(TranslationSettings.GLOSSARY,g).putBoolean(TranslationSettings.CONSENT,allowed.isChecked()).putBoolean(TranslationSettings.WIFI,wifi.isChecked()).apply();return true;}catch(Exception e){Toast.makeText(this,e.getMessage(),Toast.LENGTH_LONG).show();return false;}}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(result!=RESULT_OK||data==null||data.getData()==null)return;try{
        if(request==71){try(InputStream in=getContentResolver().openInputStream(data.getData())){if(in==null)throw new IOException("Файл недоступен");ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] buffer=new byte[4096];int n;while((n=in.read(buffer))!=-1){if(bytes.size()+n>262144)throw new IOException("Словарь слишком большой");bytes.write(buffer,0,n);}String value=bytes.toString("UTF-8");TranslationGlossary.parse(value);glossary.setText(value);}}
        else if(request==72){String value=glossary.getText().toString();TranslationGlossary.parse(value);try(OutputStream out=getContentResolver().openOutputStream(data.getData(),"wt")){if(out==null)throw new IOException("Файл недоступен");out.write(("\ufeff"+(value.startsWith("\ufeff")?value.substring(1):value)).getBytes(StandardCharsets.UTF_8));}}
    }catch(Exception e){Toast.makeText(this,"CSV: "+e.getMessage(),Toast.LENGTH_LONG).show();}}
}
