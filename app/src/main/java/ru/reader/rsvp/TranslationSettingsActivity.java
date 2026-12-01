package ru.reader.rsvp;

import android.app.AlertDialog;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.*;
import java.io.*;
import java.nio.charset.StandardCharsets;

public final class TranslationSettingsActivity extends NavigationActivity {
    private LinearLayout list;private EditText source,target,glossary;private RadioGroup providers;private Switch allowed,wifi;
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView label(String value){TextView t=new TextView(this);t.setText(value);t.setTextSize(15);t.setTextColor(UiColorScheme.foreground(this));return t;}
    private void button(String value,Runnable run){Button b=new Button(this);b.setText(value);b.setOnClickListener(v->run.run());list.addView(b);}
    @Override public void onCreate(Bundle state){super.onCreate(state);TranslationSettings s=TranslationSettings.read(this);
        LinearLayout root=new LinearLayout(this);root.setOrientation(1);root.setBackgroundColor(UiColorScheme.neutral(this));root.setPadding(dp(13),dp(5),dp(13),dp(10));setContentView(root);SafeSystemBars.matchBackground(this,UiColorScheme.neutral(this));AppToolbar.add(this,root,"Переводчик");
        ScrollView scroll=new ScrollView(this);root.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));list=new LinearLayout(this);list.setOrientation(1);scroll.addView(list);
        list.addView(label("Движок перевода (экспериментальные веб-интерфейсы)"));providers=new RadioGroup(this);providers.setOrientation(1);RadioButton google=new RadioButton(this);google.setText("Google Онлайн");google.setTextColor(UiColorScheme.foreground(this));google.setId(View.generateViewId());RadioButton yandex=new RadioButton(this);yandex.setText("Яндекс Онлайн");yandex.setTextColor(UiColorScheme.foreground(this));yandex.setId(View.generateViewId());providers.addView(google);providers.addView(yandex);providers.check(s.provider.equals("yandex")?yandex.getId():google.getId());providers.setTag(yandex.getId());list.addView(providers);
        list.addView(label("Язык оригинала (auto, en, zh, ja, de…)"));source=new EditText(this);source.setSingleLine(true);source.setText(s.source);source.setTextColor(UiColorScheme.foreground(this));list.addView(source);
        list.addView(label("Язык перевода (ru, en, de…)"));target=new EditText(this);target.setSingleLine(true);target.setText(s.target);target.setTextColor(UiColorScheme.foreground(this));list.addView(target);
        allowed=new Switch(this);allowed.setText("Разрешить отправку текста Google или Яндексу");allowed.setTextColor(UiColorScheme.foreground(this));allowed.setChecked(s.allowed);list.addView(allowed);wifi=new Switch(this);wifi.setText("Переводить только по Wi-Fi");wifi.setTextColor(UiColorScheme.foreground(this));wifi.setChecked(s.wifi);list.addView(wifi);
        list.addView(label("Словарь: CSV, две колонки «Оригинал;Замена». Заменяет фразы в машинном переводе; длинные правила имеют приоритет."));glossary=new EditText(this);glossary.setText(s.glossary);glossary.setMinLines(3);glossary.setGravity(android.view.Gravity.TOP);glossary.setTextColor(UiColorScheme.foreground(this));list.addView(glossary);
        button("Импорт CSV",()->{Intent i=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE);startActivityForResult(i,71);});
        button("Экспорт CSV",()->{Intent i=new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("text/csv").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"translation-glossary.csv");startActivityForResult(i,72);});
        button("Очистить кэш фрагментов",()->new AlertDialog.Builder(this).setTitle("Очистить кэш переводов?").setMessage("Готовые книги-переводы сохранятся.").setNegativeButton("Отмена",null).setPositiveButton("Очистить",(d,w)->new Thread(()->TranslationCache.clear(getApplicationContext()),"translation-cache-clear").start()).show());
        button("Сохранить",()->{if(save())finish();});
        list.addView(label("Новые переводы требуют интернета. Сохранённые доступны офлайн. Неофициальные интерфейсы могут быть недоступны; при отказе сервера запросы прекращаются."));
    }
    private boolean save(){try{String g=glossary.getText().toString();if(g.length()>262144)throw new IllegalArgumentException("Словарь слишком большой");TranslationGlossary.parse(g);TranslationSettings.prefs(this).edit().putString(TranslationSettings.PROVIDER,providers.getCheckedRadioButtonId()==(Integer)providers.getTag()?"yandex":"google").putString(TranslationSettings.SOURCE,TranslationSettings.language(source.getText().toString(),true)).putString(TranslationSettings.TARGET,TranslationSettings.language(target.getText().toString(),false)).putString(TranslationSettings.GLOSSARY,g).putBoolean(TranslationSettings.CONSENT,allowed.isChecked()).putBoolean(TranslationSettings.WIFI,wifi.isChecked()).apply();return true;}catch(Exception e){Toast.makeText(this,e.getMessage(),Toast.LENGTH_LONG).show();return false;}}
    @Override protected void onActivityResult(int request,int result,Intent data){super.onActivityResult(request,result,data);if(result!=RESULT_OK||data==null||data.getData()==null)return;try{
        if(request==71){try(InputStream in=getContentResolver().openInputStream(data.getData())){if(in==null)throw new IOException("Файл недоступен");ByteArrayOutputStream bytes=new ByteArrayOutputStream();byte[] buffer=new byte[4096];int n;while((n=in.read(buffer))!=-1){if(bytes.size()+n>262144)throw new IOException("Словарь слишком большой");bytes.write(buffer,0,n);}String value=bytes.toString("UTF-8");TranslationGlossary.parse(value);glossary.setText(value);}}
        else if(request==72){String value=glossary.getText().toString();TranslationGlossary.parse(value);try(OutputStream out=getContentResolver().openOutputStream(data.getData(),"wt")){if(out==null)throw new IOException("Файл недоступен");out.write(("\ufeff"+(value.startsWith("\ufeff")?value.substring(1):value)).getBytes(StandardCharsets.UTF_8));}}
    }catch(Exception e){Toast.makeText(this,"CSV: "+e.getMessage(),Toast.LENGTH_LONG).show();}}
}
