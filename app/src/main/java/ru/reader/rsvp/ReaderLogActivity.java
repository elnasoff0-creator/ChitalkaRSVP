package ru.reader.rsvp;

import android.content.ClipData;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import android.text.TextWatcher;
import android.text.Editable;
import androidx.core.content.FileProvider;
import java.io.File;
import java.util.ArrayList;
import java.util.Locale;

/** Newest-first, searchable diagnostic journal. Rows are recycled, not inflated en masse. */
public final class ReaderLogActivity extends NavigationActivity {
    private int foreground,background,filter;
    private EditText search;
    private ListView list;
    private TextView[] tabs=new TextView[4];
    private final ArrayList<Entry> entries=new ArrayList<>(),visible=new ArrayList<>();
    private BaseAdapter adapter;
    private int dp(int x){return (int)(x*getResources().getDisplayMetrics().density+.5f);}
    private GradientDrawable shape(int color,int radius){GradientDrawable d=new GradientDrawable();d.setColor(color);d.setCornerRadius(dp(radius));return d;}
    private TextView label(String s,int sp){TextView v=new TextView(this);v.setText(s);v.setTextSize(sp);v.setTextColor(foreground);return v;}
    private ImageView image(int id,int color){ImageView v=new ImageView(this);v.setImageResource(id);v.setColorFilter(color);return v;}
    @Override public void onCreate(Bundle b){super.onCreate(b);
        if(!ChteicoStore.developerUnlocked(this)){finish();return;}
        background=UiColorScheme.background(this);foreground=UiColorScheme.foreground(this);SafeSystemBars.matchBackground(this,background);
        LinearLayout base=new LinearLayout(this);base.setOrientation(1);base.setBackgroundColor(background);base.setPadding(dp(13),dp(14),dp(13),dp(10));setContentView(base);
        LinearLayout title=new LinearLayout(this);title.setGravity(Gravity.CENTER_VERTICAL);
        ImageView drawer=image(R.drawable.ic_menu_lines,foreground);drawer.setPadding(dp(8),dp(8),dp(8),dp(8));drawer.setContentDescription("Меню");drawer.setOnClickListener(v->UniversalDrawer.show(this));title.addView(drawer,new LinearLayout.LayoutParams(dp(42),dp(48)));
        TextView heading=label("Лог-файл ПРОЧиталки",20);heading.setTypeface(null,Typeface.BOLD);title.addView(heading,new LinearLayout.LayoutParams(0,-2,1));base.addView(title);
        LinearLayout actions=new LinearLayout(this);addAction(actions,"Обновить",R.drawable.ic_log_refresh,false,this::refresh);addAction(actions,"Поделиться",R.drawable.ic_log_share,false,this::share);addAction(actions,"Очистить",R.drawable.ic_download_action_trash,true,this::askClear);base.addView(actions);
        Switch detail=new Switch(this);detail.setText("Подробная диагностика TTS");detail.setTextColor(foreground);
        detail.setChecked(ReaderDiagnosticLog.detailedTts());detail.setOnCheckedChangeListener((v,enabled)->ReaderDiagnosticLog.setDetailedTts(this,enabled));
        base.addView(detail);
        TextView performance=label("Производительность",15);performance.setGravity(Gravity.CENTER);
        performance.setPadding(dp(8),dp(10),dp(8),dp(10));performance.setBackground(shape(UiColorScheme.neutral(this),14));
        performance.setOnClickListener(v->showPerformance());base.addView(performance);
        search=new EditText(this);search.setSingleLine(true);search.setTextSize(15);search.setTextColor(foreground);search.setHintTextColor(UiColorScheme.muted(this));search.setHint("Поиск по журналу...");GradientDrawable field=shape(background,20);field.setStroke(dp(1),UiColorScheme.blend(background,foreground,.18f));search.setBackground(field);search.setPadding(dp(16),0,dp(16),0);
        LinearLayout.LayoutParams searchLp=new LinearLayout.LayoutParams(-1,dp(46));searchLp.setMargins(0,dp(12),0,dp(8));base.addView(search,searchLp);
        search.addTextChangedListener(new TextWatcher(){public void beforeTextChanged(CharSequence s,int a,int c,int f){}public void onTextChanged(CharSequence s,int a,int before,int count){applyFilter(true);}public void afterTextChanged(Editable e){}});
        LinearLayout filters=new LinearLayout(this);String[] names={"Все","Файлы","Процессы","Ошибки"};for(int i=0;i<names.length;i++){final int index=i;TextView v=label(names[i],13);v.setGravity(Gravity.CENTER);v.setTypeface(null,Typeface.BOLD);v.setPadding(dp(7),dp(8),dp(7),dp(8));tabs[i]=v;filters.addView(v,new LinearLayout.LayoutParams(0,-2,1));v.setOnClickListener(w->{filter=index;applyFilter(true);});}base.addView(filters);
        TextView hint=label("Последние события сверху",13);hint.setTextColor(UiColorScheme.muted(this));hint.setPadding(0,dp(8),0,dp(9));base.addView(hint);
        list=new ListView(this);list.setDivider(null);list.setDividerHeight(dp(9));list.setCacheColorHint(0);list.setPadding(0,0,0,dp(8));base.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        adapter=new BaseAdapter(){public int getCount(){return visible.size();}public Object getItem(int i){return visible.get(i);}public long getItemId(int i){return i;}public View getView(int i,View convert,ViewGroup parent){Row row=convert instanceof Row?(Row)convert:new Row();row.bind(visible.get(i));return row;}};list.setAdapter(adapter);
        base.setFocusableInTouchMode(true);base.requestFocus();{if(ReaderDiagnosticLog.enabled()) ReaderDiagnosticLog.event("UI","log_view_open");}refresh();
    }
    private void addAction(LinearLayout parent,String name,int icon,boolean danger,Runnable action){LinearLayout item=new LinearLayout(this);item.setOrientation(1);item.setGravity(Gravity.CENTER);item.setBackground(shape(UiColorScheme.neutral(this),14));item.addView(image(icon,danger?UiColorScheme.error(this):foreground),new LinearLayout.LayoutParams(dp(20),dp(20)));TextView t=label(name,12);t.setGravity(Gravity.CENTER);t.setPadding(0,dp(4),0,0);item.addView(t);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(64),1);if(parent.getChildCount()>0)lp.leftMargin=dp(8);parent.addView(item,lp);item.setContentDescription(name);item.setOnClickListener(v->action.run());}
    private static final class Entry{String date="",level="INFO",component="",message="";Entry(String line){String[] parts=line.split(" \\| ",4);if(parts.length==4&&(parts[1].equals("INFO")||parts[1].equals("WARN")||parts[1].equals("ERROR"))){date=parts[0];level=parts[1];component=parts[2];message=parts[3];}else if(parts.length>=3){date=parts[0];component=parts[1];message=parts[2]+(parts.length==4?" | "+parts[3]:"");level=ReaderDiagnosticLog.level(message);}else message=line;}}
    private final class Row extends LinearLayout{TextView date,severity,component,message;Row(){super(ReaderLogActivity.this);setOrientation(1);setPadding(dp(12),dp(11),dp(12),dp(11));setBackground(shape(UiColorScheme.neutral(ReaderLogActivity.this),14));LinearLayout top=new LinearLayout(ReaderLogActivity.this);date=label("",12);date.setTextColor(UiColorScheme.muted(ReaderLogActivity.this));top.addView(date,new LinearLayout.LayoutParams(0,-2,1));severity=label("",11);top.addView(severity);addView(top);component=label("",14);component.setTypeface(null,Typeface.BOLD);component.setPadding(0,dp(5),0,dp(3));addView(component);message=label("",12);message.setTextIsSelectable(true);addView(message);}void bind(Entry e){date.setText(e.date);severity.setText(e.level);severity.setTextColor(e.level.equals("ERROR")?UiColorScheme.error(ReaderLogActivity.this):e.level.equals("WARN")?(UiColorScheme.dark(ReaderLogActivity.this)?0xffffcf76:0xff9c712a):UiColorScheme.success(ReaderLogActivity.this));component.setText(e.component);message.setText(e.message);}}
    private void applyFilter(boolean reset){if(adapter==null)return;String query=search.getText().toString().toLowerCase(Locale.ROOT);visible.clear();for(Entry e:entries){String c=e.component.toUpperCase(Locale.ROOT);boolean ok=filter==0||(filter==1&&(c.startsWith("FILE")||c.equals("CACHE")||c.equals("SAF")||c.equals("COVER")||c.startsWith("WEB_SAVE")))||(filter==2&&(c.equals("TASK")||c.equals("MUTATION")||c.startsWith("EDGE")||c.equals("HTTP")||c.equals("DOWNLOAD")||c.equals("WS")))||(filter==3&&!e.level.equals("INFO"));if(ok&&(e.date+" "+e.level+" "+e.component+" "+e.message).toLowerCase(Locale.ROOT).contains(query))visible.add(e);}for(int i=0;i<tabs.length;i++){tabs[i].setBackground(shape(i==filter?UiColorScheme.neutral(this):background,20));tabs[i].setTextColor(i==filter?foreground:UiColorScheme.muted(this));}int pos=list.getFirstVisiblePosition();adapter.notifyDataSetChanged();list.setSelection(reset?0:Math.min(pos,Math.max(0,visible.size()-1)));}
    @Override protected void onResume(){super.onResume();if(!ChteicoStore.developerUnlocked(this))finish();}
    private void refresh(){ReaderDiagnosticLog.snapshot(s->{if(isDestroyed())return;entries.clear();for(String line:s.split("\n"))if(!line.trim().isEmpty())entries.add(new Entry(line));applyFilter(false);});}
    private void showPerformance(){
        Runtime rt=Runtime.getRuntime();long heap=(rt.totalMemory()-rt.freeMemory())/1048576L;
        new RoundedDialogs.Builder(this).setTitle("Производительность")
            .setMessage(EdgeSpeechQueue.performanceSnapshot()+"\nJava heap, МБ: "+heap+" / "+(rt.maxMemory()/1048576L))
            .setNegativeButton("Закрыть",null).setPositiveButton("Обновить",(d,w)->showPerformance()).show();
    }
    private void askClear(){new RoundedDialogs.Builder(this).setTitle("Очистить журнал?").setMessage("Удалить события диагностики? Книги и кэш MP3 не затрагиваются.").setNegativeButton("Отмена",null).setPositiveButton("Очистить",(d,w)->ReaderDiagnosticLog.clear(this::refresh)).show();}
    private void share(){ReaderDiagnosticLog.prepareExport(this::sendExport);}
    private void sendExport(File file){if(file==null){Toast.makeText(this,"Не удалось подготовить лог-файл",Toast.LENGTH_LONG).show();return;}try{Uri uri=FileProvider.getUriForFile(this,getPackageName()+".fileprovider",file);Intent intent=new Intent(Intent.ACTION_SEND);intent.setType("text/plain");intent.putExtra(Intent.EXTRA_STREAM,uri);intent.setClipData(ClipData.newRawUri("PROChitalka log",uri));intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);startActivity(Intent.createChooser(intent,"Отправить лог-файл"));}catch(Exception e){Toast.makeText(this,"Не удалось открыть отправку журнала",Toast.LENGTH_LONG).show();}}
}
