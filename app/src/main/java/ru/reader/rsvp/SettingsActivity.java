package ru.reader.rsvp;

import android.app.Activity;
import android.content.Intent;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.EditText;
import android.text.InputType;

/** Separate, persistent reader settings with live typography/background preview. */
public class SettingsActivity extends NavigationActivity {
    private static final int NO_COLOR=0x00000000;
    private static final int NORMAL=0,RSVP=1,CURSOR=2;

    private SharedPreferences prefs;
    private int currentTab=0; // 0 appearance, 1 reading, 2 audio, 3 online, 4 Chteico
    private LinearLayout root, list;
    private ScrollView settingsScroll;
    private int shownTab=-1;
    private final int[] sectionScroll=new int[5];
    private int chteicoHelpTapCount=0;
    private TextView preview, sizeValue, ttsWordPreview, rsvpPreview, rsvpPausedPreview, annotationPreview, cursorPreview;
    private FocusLinesView rsvpPreviewLines;
    private android.widget.FrameLayout rsvpPreviewFrame;
    private LinearLayout modeSettings, modeSelector;
    private int bg, fg, font, size, display, buttonColor, accentButtonColor;
    private final String[] fontNames={"Без засечек", "С засечками", "Моноширинный"};
    private final int[] backgrounds={0xffffffff,0xfff3e7d5,0xfff1e0c7,0xffdfe9d9,0xffe3e8ee,0xffe6dff1,0xff1e2025,0xff303438,0xff283d32,0xffded8c9,0xfffff0da,0xffdde5df};
    private final int[] textColors={0xff202020,0xff30221e,0xff444444,0xff5b4638,0xffe8e5db,0xff365541,0xff604b7b};
    private final int[] accentColors={NO_COLOR,0xffa26949,0xff915439,0xff2e6be5,0xffd96c1a,0xff4c9a60,0xff9454d2,0xff39424f};

    @Override public void onCreate(Bundle state){
        super.onCreate(state);
        prefs=getSharedPreferences("reader",MODE_PRIVATE);
        if(getIntent().getBooleanExtra("audio_tab",false)) currentTab=2;
        if(getIntent().getBooleanExtra("online_tab",false)) currentTab=3;
        if(getIntent().getBooleanExtra("rsvp_tab",false)) currentTab=1;
        if(getIntent().getBooleanExtra("chteico_tab",false)) currentTab=4;
        if(getIntent().getBooleanExtra("download_folders",false)){
            currentTab=3; revealDownloadFolders=true; // scroll to the relocated SAF section
        }
        if(state!=null){
            currentTab=state.getInt("active_settings_tab",currentTab);
            int[] saved=state.getIntArray("settings_tab_positions");
            if(saved!=null&&saved.length==sectionScroll.length)System.arraycopy(saved,0,sectionScroll,0,saved.length);
        }
        RsvpAppearance.migrate(prefs);load();draw();
    }
    @Override protected void onSaveInstanceState(Bundle out){
        if(settingsScroll!=null&&shownTab>=0)sectionScroll[shownTab]=settingsScroll.getScrollY();
        out.putInt("active_settings_tab",currentTab);out.putIntArray("settings_tab_positions",sectionScroll.clone());
        super.onSaveInstanceState(out);
    }
    int dp(int n){return (int)(getResources().getDisplayMetrics().density*n+.5f);}    
    private void pickFont(){android.content.Intent pick=new android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT);
        pick.setType("*/*");pick.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        pick.putExtra(android.content.Intent.EXTRA_MIME_TYPES,new String[]{"font/ttf","font/otf","application/x-font-ttf","application/octet-stream"});
        startActivityForResult(pick,12122);
    }
    @Override protected void onActivityResult(int request,int result,android.content.Intent data){
        super.onActivityResult(request,result,data);
        if(EdgeFolderPicker.accept(this,request,result,data,ok->{if(ok)draw();}))return;
        if(DownloadFolderPicker.receive(this,request,result,data,DownloadFolderPicker.BOOK_REQUEST,DownloadFolderPicker.BOOK,ok->{if(ok){EdgeChapterArchive.invalidate();draw();}})
            ||DownloadFolderPicker.receive(this,request,result,data,DownloadFolderPicker.MANGA_REQUEST,DownloadFolderPicker.MANGA,ok->{if(ok)draw();})
            ||DownloadFolderPicker.receive(this,request,result,data,DownloadFolderPicker.AUDIO_REQUEST,DownloadFolderPicker.AUDIO,ok->{if(ok)draw();})){
            return; // The async picker redraws only after successful SAF verification.
        }
        if(request!=12122||result!=RESULT_OK||data==null||data.getData()==null)return;
        try{String name=ReaderFontLibrary.importFont(this,data.getData());prefs.edit().putString(ReaderFontLibrary.KEY,name).apply();draw();}
        catch(Exception ex){android.widget.Toast.makeText(this,ex.getMessage(),android.widget.Toast.LENGTH_LONG).show();}
    }
    private void fontDialog(View anchor){
        java.util.ArrayList<String> names=ReaderFontLibrary.names(this);
        String selected=ReaderFontLibrary.choice(this,prefs);
        android.widget.ListPopupWindow popup=new android.widget.ListPopupWindow(this);
        popup.setAnchorView(anchor);popup.setModal(true);popup.setBackgroundDrawable(rounded(cardColor(),12));
        android.graphics.Rect visible=new android.graphics.Rect();anchor.getWindowVisibleDisplayFrame(visible);
        popup.setWidth(Math.min(anchor.getWidth(),Math.max(dp(80),visible.width()-dp(16))));
        popup.setHeight(-2);popup.setInputMethodMode(android.widget.ListPopupWindow.INPUT_METHOD_NOT_NEEDED);
        popup.setAdapter(new android.widget.BaseAdapter(){
            public int getCount(){return names.size()+2;}public Object getItem(int i){return i>=2?names.get(i-2):null;}public long getItemId(int i){return i;}
            public boolean areAllItemsEnabled(){return false;}public boolean isEnabled(int i){return i!=1;}
            public View getView(int i,View unused,android.view.ViewGroup parent){
                if(i==1){View line=new View(SettingsActivity.this);line.setBackgroundColor(UiColorScheme.blend(cardColor(),settingsInk(),.25f));line.setLayoutParams(new android.widget.AbsListView.LayoutParams(-1,dp(1)));return line;}
                String name=i==0?"Добавить шрифт TTF / OTF":names.get(i-2);
                LinearLayout row=new LinearLayout(SettingsActivity.this);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(12),dp(8),dp(12),dp(8));row.setMinimumHeight(dp(48));
                LinearLayout words=col();TextView title=text(name,15,i==0);words.addView(title);
                if(i>=2){TextView sample=text("Аа Бб 123",16,false);sample.setTypeface(ReaderFontLibrary.preview(SettingsActivity.this,name));words.addView(sample);}
                row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
                if(i>=2&&name.equals(selected)){row.addView(SelectionMark.view(SettingsActivity.this,UiColorScheme.accent(SettingsActivity.this),"Выбрано"));}
                return row;
            }
        });
        popup.setOnItemClickListener((parent,view,position,id)->{popup.dismiss();if(position==0){pickFont();return;}if(position>=2){prefs.edit().putString(ReaderFontLibrary.KEY,names.get(position-2)).apply();draw();}});
        popup.show();
        if(popup.getListView()!=null)popup.getListView().setOnItemLongClickListener((parent,view,position,id)->{
            if(position<2)return false;String name=names.get(position-2);
            if(java.util.Arrays.asList(ReaderFontLibrary.NAMES).contains(name))return true;
            popup.dismiss();new RoundedDialogs.Builder(this).setTitle("Удалить шрифт?").setMessage(name)
                .setNegativeButton("Отмена",null).setPositiveButton("Удалить",(d,w)->{
                    if(!new java.io.File(ReaderFontLibrary.folder(this),name).delete()){android.widget.Toast.makeText(this,"Не удалось удалить шрифт",android.widget.Toast.LENGTH_SHORT).show();return;}
                    if(ReaderFontLibrary.choice(this,prefs).equals(name))prefs.edit().remove(ReaderFontLibrary.KEY).apply();draw();
                }).show();return true;
        });
        View.OnAttachStateChangeListener detach=new View.OnAttachStateChangeListener(){public void onViewAttachedToWindow(View v){}public void onViewDetachedFromWindow(View v){popup.dismiss();}};
        anchor.addOnAttachStateChangeListener(detach);popup.setOnDismissListener(()->anchor.removeOnAttachStateChangeListener(detach));
    }
    private void drawSelectedTab(int index){
        if(settingsScroll!=null&&shownTab>=0)sectionScroll[shownTab]=settingsScroll.getScrollY();
        currentTab=index;draw();
    }
    void load(){bg=prefs.getInt("bg",0xfff3e7d5);fg=prefs.getInt("fg",0xff30221e);font=prefs.getInt("font",0);size=prefs.getInt("size",34);display=prefs.getInt("display",1);buttonColor=prefs.getInt("button_color",NO_COLOR);accentButtonColor=prefs.getInt("button_accent_color",NO_COLOR);}    
    void put(String k,int v){prefs.edit().putInt(k,v).apply();
        if("bg".equals(k)||"fg".equals(k))ReadingThemeCycle.saveCustom(prefs,bg,fg);
    }
    private PackageInfo installedPackageInfo(){
        try{return getPackageManager().getPackageInfo(getPackageName(),0);}catch(Exception ignored){return null;}
    }
    String installedVersion(){PackageInfo info=installedPackageInfo();return info!=null && info.versionName!=null ? info.versionName : "неизвестна";}
    long installedCode(){PackageInfo info=installedPackageInfo();if(info==null)return 0;return Build.VERSION.SDK_INT>=28 ? info.getLongVersionCode() : info.versionCode;}
    int contrast(int background){double v=(Color.red(background)*0.299+Color.green(background)*0.587+Color.blue(background)*0.114);return v<140?Color.WHITE:0xff30221e;}
    GradientDrawable rounded(int c,int rad){GradientDrawable gd=new GradientDrawable();gd.setColor(c);gd.setCornerRadius(dp(rad));return gd;}
    GradientDrawable outlined(int color,int radius){GradientDrawable d=rounded(color,radius);d.setStroke(dp(1),0xff938475);return d;}
    int cardColor(){return UiColorScheme.neutral(this);}
    int settingsInk(){return contrast(cardColor());}
    int buttonFill(){return ReaderButtonColors.neutral(this,cardColor());}
    int activeColor(){return UiColorScheme.accent(this);}
    Typeface face(){return ReaderFontLibrary.selected(this,prefs);}
    LinearLayout col(){LinearLayout l=new LinearLayout(this);l.setOrientation(1);return l;}
    TextView text(String str,int sp,boolean bold){TextView t=new TextView(this);t.setText(str);t.setTextSize(sp);t.setTextColor(settingsInk());t.setTypeface(Typeface.DEFAULT,bold?Typeface.BOLD:Typeface.NORMAL);return t;}
    void gap(int height){View v=new View(this);list.addView(v,new LinearLayout.LayoutParams(-1,dp(height)));}
    void header(String name){TextView t=text(name,18,true);t.setPadding(0,dp(14),0,dp(9));list.addView(t);}    
    TextView action(String name,Runnable click){TextView t=text(name,16,false);t.setBackground(rounded(buttonFill(),15));t.setTextColor(contrast(buttonFill()));t.setPadding(dp(14),dp(14),dp(14),dp(14));LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(5),0,dp(5));t.setLayoutParams(lp);t.setOnClickListener(v->click.run());return t;}
    TextView action(String name,int icon,Runnable click){TextView t=action(name,click);t.setCompoundDrawablesWithIntrinsicBounds(icon,0,0,0);t.setCompoundDrawablePadding(dp(10));for(android.graphics.drawable.Drawable d:t.getCompoundDrawables())if(d!=null)d.mutate().setTint(contrast(buttonFill()));return t;}
    void draw(){
        // Retain the scroll position of the tab being replaced, including after a live preference change.
        if(settingsScroll!=null&&shownTab>=0)sectionScroll[shownTab]=settingsScroll.getScrollY();
        ttsWordPreview=null;rsvpPreview=null;rsvpPausedPreview=null;cursorPreview=null;rsvpPreviewLines=null;rsvpPreviewFrame=null;annotationPreview=null;modeSettings=null;modeSelector=null;
        root=col();root.setBackgroundColor(bg);root.setPadding(dp(13),dp(4),dp(13),dp(9));setContentView(root);SafeSystemBars.matchBackground(this,bg);
        String[] names={"Общие","Чтение","Аудио","Онлайн","Чтейцо"};
        AppToolbar.add(this,root,"Настройки · "+names[Math.max(0,Math.min(currentTab,names.length-1))]);
        final int[] icons={R.drawable.ic_tab_appearance,R.drawable.ic_book,R.drawable.ic_tab_music,
            R.drawable.ic_tab_online,R.drawable.ic_chteico_nav};
        android.widget.HorizontalScrollView tabs=BrowserTabs.iconStrip(this,names,icons,currentTab,index->{
            if(index!=currentTab)drawSelectedTab(index);
        });
        LinearLayout.LayoutParams tabsLp=new LinearLayout.LayoutParams(-1,dp(56));tabsLp.topMargin=dp(6);root.addView(tabs,tabsLp);
        settingsScroll=new ScrollView(this);settingsScroll.setFillViewport(true);
        android.widget.FrameLayout viewport=new android.widget.FrameLayout(this);
        viewport.setBackgroundColor(UiColorScheme.neutral(this));
        root.addView(viewport,new LinearLayout.LayoutParams(-1,0,1));
        viewport.addView(settingsScroll,new android.widget.FrameLayout.LayoutParams(-1,-1));
        list=BrowserTabs.panel(this);settingsScroll.addView(list,new ScrollView.LayoutParams(-1,-2));BrowserTabs.fixedViewport(this,viewport,list);
        shownTab=currentTab;
        final int position=Math.max(0,sectionScroll[currentTab]);
        final ScrollView restoredScroll=settingsScroll;
        restoredScroll.post(()->{if(settingsScroll==restoredScroll){
            if(revealDownloadFolders&&currentTab==3&&downloadFoldersAnchor!=null){revealDownloadFolders=false;restoredScroll.scrollTo(0,downloadFoldersAnchor.getTop());}
            else restoredScroll.scrollTo(0,position);}});
        if(currentTab==1){drawRsvpSettings();return;}
        if(currentTab==2){drawAudioSettings();return;}
        if(currentTab==3){drawOnlineSettings();return;}
        if(currentTab==4){drawChteicoSettings();return;}
        headerWithHelp("Редактирование меню");
        settingSwitch("Редактирование долгим нажатием",MenuEditPrefs.LONG_PRESS,false);
        list.addView(action("Редактирование контекстного меню",R.drawable.ic_menu_lines,()->startActivity(new Intent(this,SelectionMenuEditorActivity.class))));
        gap(4);
        header("Цветовое оформление");
        drawThemePicker();
        appearanceColor("Цвет фона","bg",bg,bg,null,backgrounds);
        appearanceColor("Цвет текста","fg",fg,fg,null,textColors);
        appearanceColor("Цвет фоновых подложек","panel_color",prefs.getInt("panel_color",NO_COLOR),cardColor(),"Стандартный",backgrounds);
        drawUiColorScheme();
        buttonPalette(false);
        buttonPalette(true);
        // Diagnostics are accessible only from the developer drawer.
    }
    /** Shared typography controls now belong exclusively to the Reading tab. */
    private ImageView typographyIcon(int resource){
        ImageView icon=new ImageView(this);icon.setImageResource(resource);icon.setColorFilter(settingsInk());icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);return icon;
    }
    private LinearLayout typographyRow(int resource){
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.setPadding(dp(6),dp(3),dp(6),dp(3));
        LinearLayout.LayoutParams iconLp=new LinearLayout.LayoutParams(dp(24),dp(24));iconLp.rightMargin=dp(8);row.addView(typographyIcon(resource),iconLp);return row;
    }
    private View sizeControl(String symbol,int delta){
        android.widget.FrameLayout target=new android.widget.FrameLayout(this);target.setMinimumWidth(dp(48));target.setMinimumHeight(dp(48));target.setFocusable(true);
        TextView button=text(symbol,20,true);button.setGravity(Gravity.CENTER);button.setTextColor(contrast(buttonFill()));button.setBackground(rounded(buttonFill(),10));
        android.widget.FrameLayout.LayoutParams visual=new android.widget.FrameLayout.LayoutParams(dp(36),dp(36),Gravity.CENTER);target.addView(button,visual);
        target.setContentDescription(delta<0?"Уменьшить размер шрифта":"Увеличить размер шрифта");target.setOnClickListener(v->changeSize(delta));return target;
    }
    private void drawTypographySettings(){
        preview=new TextView(this);preview.setText("Предпросмотр текста\nМежстрочный интервал");preview.setGravity(Gravity.CENTER);
        preview.setPadding(dp(12),dp(10),dp(12),dp(10));list.addView(preview,new LinearLayout.LayoutParams(-1,-2));applyPreview();
        LinearLayout sizing=typographyRow(R.drawable.ic_reading_font_size);sizing.addView(text("Размер шрифта",15,false),new LinearLayout.LayoutParams(0,-2,1));
        sizing.addView(sizeControl("−",-2),new LinearLayout.LayoutParams(dp(48),dp(48)));
        sizeValue=text(String.valueOf(size),16,true);sizeValue.setGravity(Gravity.CENTER);sizeValue.setMinWidth(dp(30));sizing.addView(sizeValue,new LinearLayout.LayoutParams(-2,-2));
        NumericSettingInput.attach(sizeValue,"Размер шрифта",16,76,1,1,()->size,n->{size=n;put("size",size);sizeValue.setText(String.valueOf(size));applyPreview();});
        sizing.addView(sizeControl("+",2),new LinearLayout.LayoutParams(dp(48),dp(48)));list.addView(sizing);
        LinearLayout fontRow=typographyRow(R.drawable.ic_reading_font);fontRow.setBackground(outlined(cardColor(),12));fontRow.setMinimumHeight(dp(48));
        fontRow.addView(text("Шрифт",15,false),new LinearLayout.LayoutParams(0,-2,1));TextView choice=text(ReaderFontLibrary.choice(this,prefs),14,false);
        choice.setGravity(Gravity.END);choice.setMaxLines(2);choice.setEllipsize(android.text.TextUtils.TruncateAt.END);fontRow.addView(choice,new LinearLayout.LayoutParams(0,-2,2));
        TextView arrow=text(" ▾",18,false);fontRow.addView(arrow);fontRow.setContentDescription("Шрифт: "+ReaderFontLibrary.choice(this,prefs)+". Выбрать");fontRow.setFocusable(true);fontRow.setOnClickListener(v->fontDialog(fontRow));addColorRow(fontRow);
        LinearLayout weightRow=typographyRow(R.drawable.ic_reading_font_weight);
        weightRow.addView(text("Толщина шрифта",15,false),new LinearLayout.LayoutParams(0,-2,1));
        TextView weightValue=text(fontWeightLabel(ReaderFontLibrary.weight(prefs)),15,true);weightRow.addView(weightValue);list.addView(weightRow);
        SeekBar fontWeight=new SeekBar(this);fontWeight.setMax(ReaderFontWeight.MAX_STEP);int currentWeight=ReaderFontLibrary.weight(prefs);fontWeight.setProgress(ReaderFontWeight.toStep(currentWeight));list.addView(fontWeight);
        fontWeight.setContentDescription("Толщина шрифта от 1 до 100");
        fontWeight.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int n,boolean user){int value=ReaderFontWeight.fromStep(n);weightValue.setText(fontWeightLabel(value));put(ReaderFontLibrary.WEIGHT,value);applyPreview();}
            public void onStartTrackingTouch(SeekBar b){} public void onStopTrackingTouch(SeekBar b){}
        });
        NumericSettingInput.bind(weightValue,fontWeight,"Толщина шрифта",1,1,1);
        final int percent=ReaderTypography.clampSpacing(prefs.getInt("reading_line_spacing_percent",50));
        LinearLayout spacingRow=typographyRow(R.drawable.ic_reading_line_spacing);spacingRow.addView(text("Межстрочный интервал",15,false),new LinearLayout.LayoutParams(0,-2,1));
        TextView lineLabel=text(lineSpacingLabel(percent),15,true);spacingRow.addView(lineLabel);list.addView(spacingRow);
        SeekBar spacing=new SeekBar(this);spacing.setMax(150);spacing.setProgress(percent-50);list.addView(spacing);
        spacing.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            @Override public void onProgressChanged(SeekBar bar,int step,boolean user){
                int value=50+Math.max(0,Math.min(150,step));lineLabel.setText(lineSpacingLabel(value));
                put("reading_line_spacing_percent",value);applyPreview();
            }
            @Override public void onStartTrackingTouch(SeekBar bar){}
            @Override public void onStopTrackingTouch(SeekBar bar){}
        });
        NumericSettingInput.bind(lineLabel,spacing,"Межстрочный интервал",50,1,100);
    }
    private static String fontWeightLabel(int w){return String.valueOf(ReaderFontWeight.label(w));}
    private static String lineSpacingLabel(int percent){
        return String.format(java.util.Locale.forLanguageTag("ru-RU"),"%.2f×",percent/100f);
    }
    private void readingSectionDivider(){
        gap(15);
        View separator=new View(this);
        separator.setBackgroundColor(settingsInk()==Color.WHITE?0x55ffffff:0x55866d5c);
        list.addView(separator,new LinearLayout.LayoutParams(-1,dp(1)));
        gap(8);
    }
    /** A consistent 48dp help target in the same row as its section heading. */
    private void headerWithHelp(String title){headerWithHelp(title,title);}
    private void headerWithHelp(String title,String section){
        LinearLayout row=new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView heading=text(title,18,true);
        heading.setPadding(0,dp(14),dp(8),dp(9));
        row.addView(heading,new LinearLayout.LayoutParams(0,-2,1));
        ImageView help=new ImageView(this);
        help.setImageResource(R.drawable.ic_info_help);
        help.setColorFilter(settingsInk());
        help.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        help.setPadding(dp(12),dp(12),dp(12),dp(12));
        help.setContentDescription("Справка: "+section);
        row.addView(help,new LinearLayout.LayoutParams(dp(48),dp(48)));
        help.setOnClickListener(v->startActivity(new Intent(this,ActivityInfo.class)
            .putExtra("help_section",section)));
        list.addView(row,new LinearLayout.LayoutParams(-1,-2));
    }
    void drawChteicoSettings(){
        final android.content.SharedPreferences game=ChteicoStore.prefs(this);
        headerWithHelp("Чтейцо","Чтейцо — описание");
        gap(4);
        android.widget.Switch enabled=new android.widget.Switch(this);
        enabled.setText("Включить Чтейцо");enabled.setTextColor(settingsInk());enabled.setTextSize(16);
        enabled.setPadding(dp(4),dp(12),dp(4),dp(12));
        enabled.setChecked(ChteicoStore.enabled(this));list.addView(enabled);
        enabled.setOnCheckedChangeListener((v,on)->{ChteicoStore.setEnabled(this,on);draw();});
        gap(12);
        android.widget.Switch homePet=new android.widget.Switch(this);
        homePet.setText("Интерактивный питомец в главном меню");
        homePet.setTextColor(settingsInk());homePet.setTextSize(15);
        homePet.setPadding(dp(4),dp(10),dp(4),dp(10));
        homePet.setChecked(getSharedPreferences("reader",0).getBoolean("mini_pet_on_home",true));
        list.addView(homePet);
        homePet.setOnCheckedChangeListener((button,on)->getSharedPreferences("reader",0).edit().putBoolean("mini_pet_on_home",on).apply());

        gap(12);
        if(ChteicoStore.developerUnlocked(this)){
            LinearLayout devBox=col();devBox.setBackground(outlined(cardColor(),16));devBox.setPadding(dp(14),dp(14),dp(14),dp(14));
            LinearLayout devHeader=new LinearLayout(this);devHeader.setGravity(Gravity.CENTER_VERTICAL);
            ImageView devIcon=new ImageView(this);devIcon.setImageResource(R.drawable.ic_dev_beaker);devIcon.setColorFilter(settingsInk());
            devHeader.addView(devIcon,new LinearLayout.LayoutParams(dp(24),dp(24)));
            LinearLayout devTexts=col();LinearLayout.LayoutParams devTextsLp=new LinearLayout.LayoutParams(-2,-2);devTextsLp.leftMargin=dp(10);
            TextView devTitle=text("Режим разработчика",17,true);devTexts.addView(devTitle);
            TextView devSub=text("Разблокировано! Вы нашли скрытые настройки Чтейцо.",12,false);devSub.setTextColor(0xff8c8073);devTexts.addView(devSub);
            devHeader.addView(devTexts,devTextsLp);devBox.addView(devHeader);
            final int[] stageValues={ChteicoStore.EGG,ChteicoStore.CHICK,ChteicoStore.READER,ChteicoStore.ADULT,ChteicoStore.DEAD};
            final String[] stageLabels={"Чтейцо","Чтенчик","Чтенец","Чтун","Погиб"};
            final int[] branchValues={ChteicoStore.CLASSIC,ChteicoStore.SPEED,ChteicoStore.AUDIO};
            final String[] branchLabels={"Обычное чтение","Скорочтение","Аудиокниги"};
            int stageIndex=Math.max(0,Math.min(stageValues.length-1,ChteicoStore.visualStage(this)));
            int currentBranch=ChteicoStore.branch(this); if(currentBranch<ChteicoStore.CLASSIC||currentBranch>ChteicoStore.AUDIO)currentBranch=ChteicoStore.CLASSIC;
            int branchIndex=currentBranch==ChteicoStore.SPEED?1:currentBranch==ChteicoStore.AUDIO?2:0;
            View spaceTop=new View(this);devBox.addView(spaceTop,new LinearLayout.LayoutParams(-1,dp(10)));
            LinearLayout stageRow=new LinearLayout(this);stageRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView stageLabel=text("Этап",16,true);stageRow.addView(stageLabel,new LinearLayout.LayoutParams(dp(64),-2));
            android.widget.Spinner stageSpinner=new android.widget.Spinner(this);
            android.widget.ArrayAdapter<String> stageAdapter=contrastSpinnerAdapter(stageLabels);
            stageSpinner.setAdapter(stageAdapter);stageSpinner.setSelection(stageIndex,false);
            styleSpinner(stageSpinner);stageSpinner.setPadding(dp(12),0,dp(12),0);
            stageRow.addView(stageSpinner,new LinearLayout.LayoutParams(0,dp(50),1));devBox.addView(stageRow);
            View spaceMid=new View(this);devBox.addView(spaceMid,new LinearLayout.LayoutParams(-1,dp(8)));
            LinearLayout branchRow=new LinearLayout(this);branchRow.setGravity(Gravity.CENTER_VERTICAL);
            TextView branchLabel=text("Вид",16,true);branchRow.addView(branchLabel,new LinearLayout.LayoutParams(dp(64),-2));
            android.widget.Spinner branchSpinner=new android.widget.Spinner(this);
            android.widget.ArrayAdapter<String> branchAdapter=contrastSpinnerAdapter(branchLabels);
            branchSpinner.setAdapter(branchAdapter);branchSpinner.setSelection(branchIndex,false);
            styleSpinner(branchSpinner);branchSpinner.setPadding(dp(12),0,dp(12),0);
            branchRow.addView(branchSpinner,new LinearLayout.LayoutParams(0,dp(50),1));devBox.addView(branchRow);
            // Ignore initial/programmatic Spinner callbacks, including callbacks when leaving preview.
            final int[] selectedStage={stageIndex},selectedBranch={branchIndex};
            stageSpinner.setEnabled(!ChteicoStore.dead(this));
            branchSpinner.setEnabled(!ChteicoStore.dead(this)&&!ChteicoStore.developerDeathPreview(this));
            final Runnable applyDeveloperChoice=()->{
                int nextStage=Math.max(0,Math.min(stageValues.length-1,stageSpinner.getSelectedItemPosition()));
                int nextBranch=Math.max(0,Math.min(branchValues.length-1,branchSpinner.getSelectedItemPosition()));
                if(nextStage==selectedStage[0]&&nextBranch==selectedBranch[0])return;
                selectedStage[0]=nextStage;selectedBranch[0]=nextBranch;
                if(ChteicoStore.dead(SettingsActivity.this))return;
                int targetStage=stageValues[nextStage],targetBranch=branchValues[nextBranch];
                if(targetStage==ChteicoStore.DEAD){
                    ChteicoStore.setDeveloperDeathPreview(SettingsActivity.this,true);
                    branchSpinner.setEnabled(false);
                    return;
                }
                if(ChteicoStore.developerDeathPreview(SettingsActivity.this)){
                    ChteicoStore.setDeveloperDeathPreview(SettingsActivity.this,false);
                    selectedStage[0]=Math.max(0,Math.min(stageValues.length-1,ChteicoStore.stage(SettingsActivity.this)));
                    int actualBranch=ChteicoStore.branch(SettingsActivity.this);
                    selectedBranch[0]=actualBranch==ChteicoStore.SPEED?1:actualBranch==ChteicoStore.AUDIO?2:0;
                    stageSpinner.setSelection(selectedStage[0],false);
                    branchSpinner.setSelection(selectedBranch[0],false);
                    branchSpinner.setEnabled(true);
                    return;
                }
                if(targetStage!=ChteicoStore.stage(SettingsActivity.this) || (targetStage!=ChteicoStore.EGG && targetBranch!=ChteicoStore.branch(SettingsActivity.this))){
                    ChteicoStore.setDeveloperState(SettingsActivity.this,targetStage,targetBranch);
                }
            };
            stageSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
                @Override public void onItemSelected(android.widget.AdapterView<?> parent,View view,int position,long id){applyDeveloperChoice.run();}
                @Override public void onNothingSelected(android.widget.AdapterView<?> parent){}
            });
            branchSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener(){
                @Override public void onItemSelected(android.widget.AdapterView<?> parent,View view,int position,long id){applyDeveloperChoice.run();}
                @Override public void onNothingSelected(android.widget.AdapterView<?> parent){}
            });
            TextView deathPreviewHint=text("«Погиб» — только изображение. Для выхода выберите другой этап: вернётся настоящий этап питомца.",12,false);
            deathPreviewHint.setTextColor(settingsInk());deathPreviewHint.setPadding(0,dp(8),0,0);
            devBox.addView(deathPreviewHint);
            View rewardsSpace=new View(this);devBox.addView(rewardsSpace,new LinearLayout.LayoutParams(-1,dp(12)));
            android.widget.Switch rewardsPreview=new android.widget.Switch(this);
            rewardsPreview.setText("Показать все награды (тест)");
            rewardsPreview.setTextColor(settingsInk());
            rewardsPreview.setTextSize(15);
            rewardsPreview.setPadding(dp(4),dp(9),dp(4),dp(9));
            rewardsPreview.setChecked(game.getBoolean("dev_show_all_rewards",false));
            rewardsPreview.setOnCheckedChangeListener((button,on)->
                game.edit().putBoolean("dev_show_all_rewards",on).apply());
            devBox.addView(rewardsPreview);
            TextView rewardsHint=text("Только предпросмотр. Реальные достижения и статистика не меняются.",12,false);
            rewardsHint.setTextColor(settingsInk());
            devBox.addView(rewardsHint);
            android.widget.Switch alwaysShimmer=new android.widget.Switch(this);
            alwaysShimmer.setText("Всегда мерцающие рыбы");alwaysShimmer.setTextColor(settingsInk());alwaysShimmer.setTextSize(15);
            alwaysShimmer.setPadding(dp(4),dp(9),dp(4),dp(9));alwaysShimmer.setChecked(ChteicoStore.developerAlwaysShimmer(this));
            alwaysShimmer.setOnCheckedChangeListener((button,on)->ChteicoStore.setDeveloperAlwaysShimmer(this,on));devBox.addView(alwaysShimmer);
            TextView shimmerHint=text("Выключено — обычная вероятность мерцания. Включено — все рыбы мерцают; случайные находки не меняются.",12,false);
            shimmerHint.setTextColor(settingsInk());devBox.addView(shimmerHint);
            list.addView(devBox);gap(12);
        }
        if(ChteicoStore.canName(this)){
            list.addView(action("✎  Назвать питомца",()->{
                android.widget.EditText input=new android.widget.EditText(this);input.setSingleLine(true);input.setHint("Имя питомца");
                input.setText(ChteicoStore.petName(this));input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(18)});
                LinearLayout wrap=col();wrap.setPadding(dp(16),0,dp(16),0);wrap.addView(input);
                new SwipeDialogs.Builder(this).setTitle("Имя питомца")
                    .setMessage("Имя выбирается только один раз и остаётся после взросления.")
                    .setView(wrap).setNegativeButton("Отмена",null)
                    .setPositiveButton("Сохранить",(dialog,which)->{
                        if(ChteicoStore.setPetName(this,input.getText().toString()))draw();
                        else android.widget.Toast.makeText(this,"Введите имя до 18 символов",android.widget.Toast.LENGTH_SHORT).show();
                    }).show();
            }));
        }else list.addView(action("Имя питомца: "+ChteicoStore.petName(this),()->{}));
        // Notification controls live together in a dedicated card below rewards.
        gap(14);
        LinearLayout noticeBox=col();noticeBox.setBackground(rounded(cardColor(),16));
        noticeBox.setPadding(dp(14),dp(11),dp(14),dp(11));
        TextView noticeTitle=text("Напоминания и оповещения",18,true);
        noticeBox.addView(noticeTitle);
        list.addView(noticeBox);

        chteicoSwitch(noticeBox,"Ежедневное напоминание","daily");
        chteicoSwitch(noticeBox,"Напомнить при неактивности","inactive");
        chteicoSwitch(noticeBox,"Оповещать о голоде питомца","hungry_notice");
        chteicoSwitch(noticeBox,"Автокормление","auto_feed");
        LinearLayout daysRow=new LinearLayout(this);daysRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView daysLabel=text("Дней без чтения или аудио",15,false);
        daysRow.addView(daysLabel,new LinearLayout.LayoutParams(0,-2,1));
        EditText days=new EditText(this);days.setSingleLine(true);days.setGravity(Gravity.CENTER);
        days.setInputType(InputType.TYPE_CLASS_NUMBER);days.setText(String.valueOf(game.getInt("inactive_days",3)));
        days.setSelectAllOnFocus(true);daysRow.addView(days,new LinearLayout.LayoutParams(dp(80),dp(52)));
        days.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence seq,int start,int count,int after){}
            public void onTextChanged(CharSequence seq,int start,int before,int count){
                try{long n=Long.parseLong(seq.toString().trim());if(n>=1&&n<=36500){
                    game.edit().putInt("inactive_days",(int)n).apply();ChteicoNotifications.schedule(SettingsActivity.this);
                }}catch(NumberFormatException ignored){}
            }
            public void afterTextChanged(android.text.Editable e){}
        });
        days.setOnFocusChangeListener((v,focus)->{if(!focus)saveInactiveDays(days);});
        days.setOnEditorActionListener((v,action,event)->{saveInactiveDays(days);days.clearFocus();return false;});
        noticeBox.addView(daysRow);
        chteicoSwitch(noticeBox,"Уведомления о достижениях","achievements_notice");
        noticeBox.addView(action("Время напоминаний: "+game.getInt("reminder_hour",19)+":00",()->{
            android.widget.TimePicker picker=new android.widget.TimePicker(this);
            picker.setIs24HourView(true);picker.setHour(game.getInt("reminder_hour",19));picker.setMinute(0);
            new SwipeDialogs.Builder(this).setTitle("Время напоминаний").setView(picker)
                .setNegativeButton("Отмена",null)
                .setPositiveButton("Сохранить",(d,w)->{game.edit().putInt("reminder_hour",picker.getHour()).apply();ChteicoNotifications.schedule(this);draw();}).show();
        }));
        if(!ChteicoStore.dead(this)){
            gap(16);
            TextView resetPet=action("Полностью сбросить Чтейцо",R.drawable.ic_download_action_trash,()->new SwipeDialogs.Builder(this)
                .setTitle("Сбросить Чтейцо?")
                .setMessage("Будут сброшены игровая стадия, имя и выбранная ветка питомца. Книжная статистика, заработанные награды, книги и позиции чтения останутся нетронутыми.")
                .setNegativeButton("Отмена",null).setPositiveButton("Сбросить",(dialog,which)->{ChteicoStore.resetPet(this);draw();}).show());
            final int destructiveColor=0xffba4840;
            resetPet.setTextColor(destructiveColor);
            for(android.graphics.drawable.Drawable icon:resetPet.getCompoundDrawables())if(icon!=null)icon.mutate().setTint(destructiveColor);
            list.addView(resetPet);
        }
        gap(18);
    }
    void saveInactiveDays(EditText input){
        try{
            long value=Long.parseLong(input.getText().toString().trim());
            if(value<1)throw new NumberFormatException();
            int days=(int)Math.min(value,36500L);
            ChteicoStore.prefs(this).edit().putInt("inactive_days",days).apply();
            ChteicoNotifications.schedule(this);
            input.setText(String.valueOf(days));
        }catch(NumberFormatException ignored){
            input.setText(String.valueOf(ChteicoStore.prefs(this).getInt("inactive_days",3)));
            android.widget.Toast.makeText(this,"Укажите целое число дней больше нуля",android.widget.Toast.LENGTH_SHORT).show();
        }
    }
    void chteicoSwitch(LinearLayout host,String label,String key){
        final android.content.SharedPreferences game=ChteicoStore.prefs(this);
        android.widget.Switch sw=new android.widget.Switch(this);sw.setText(label);sw.setTextColor(settingsInk());sw.setTextSize(15);
        sw.setPadding(dp(4),dp(9),dp(4),dp(9));sw.setChecked(game.getBoolean(key,false));host.addView(sw);
        sw.setOnCheckedChangeListener((view,on)->{
            game.edit().putBoolean(key,on).apply();if("auto_feed".equals(key)&&on)ChteicoStore.tryAutoFeed(this);ChteicoNotifications.schedule(this);
            if(on&&!"auto_feed".equals(key)&&android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS)!=android.content.pm.PackageManager.PERMISSION_GRANTED){
                requestPermissions(new String[]{android.Manifest.permission.POST_NOTIFICATIONS},721);
            }
        });
    }
    /** Native Spinner selected rows otherwise inherit black text from Android's light layout. */
    android.widget.ArrayAdapter<String> contrastSpinnerAdapter(String[] labels){
        android.widget.ArrayAdapter<String> adapter=new android.widget.ArrayAdapter<String>(this,
                android.R.layout.simple_spinner_item,labels){
            @Override public View getView(int position,View convertView,android.view.ViewGroup parent){
                TextView item=(TextView)super.getView(position,convertView,parent);
                item.setTextColor(contrast(cardColor()));
                return item;
            }
            @Override public View getDropDownView(int position,View convertView,android.view.ViewGroup parent){
                TextView item=(TextView)super.getDropDownView(position,convertView,parent);
                item.setTextColor(contrast(cardColor()));
                item.setBackgroundColor(cardColor());
                item.setPadding(dp(13),dp(12),dp(13),dp(12));
                return item;
            }
        };
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        return adapter;
    }
    void styleSpinner(android.widget.Spinner spinner){
        spinner.setPopupBackgroundDrawable(rounded(cardColor(),10));
        spinner.setBackground(rounded(cardColor(),12));
    }
    void drawRsvpSettings(){
        drawTypographySettings();
        drawAnnotationSettings();
        header("Постраничное чтение");
        android.widget.Switch fullscreenToggle=new android.widget.Switch(this);
        fullscreenToggle.setChecked(prefs.getBoolean(ReaderFullscreen.ENABLED,false));
        fullscreenToggle.setOnCheckedChangeListener((button,enabled)->prefs.edit().putBoolean(ReaderFullscreen.ENABLED,enabled).apply());
        audioCard(R.drawable.ic_reader_fullscreen,"Полноэкранный режим","Вся площадь экрана. Чтение: касание центра или верхней зоны. Курсор и Скорочтение: свайп пальцем снизу вверх скрывает панели, сверху вниз показывает.",fullscreenToggle,null);
        View pageEffect=new ColorPickerUi(this,cardColor()).textSelector("Эффект перелистывания",
            new String[]{"Сдвиг","Раскрытие","Загиб страницы"},
            ReaderPageMath.effect(prefs.getInt(ReaderPageMath.EFFECT,ReaderPageMath.REVEAL)),
            position->prefs.edit().putInt(ReaderPageMath.EFFECT,position).apply());
        android.widget.Switch pageToggle=new android.widget.Switch(this);pageToggle.setChecked(prefs.getBoolean(ReaderPageMath.ANIMATE,true));
        pageEffect.setEnabled(pageToggle.isChecked());pageEffect.setAlpha(pageToggle.isChecked()?1f:.5f);
        pageToggle.setOnCheckedChangeListener((button,enabled)->{prefs.edit().putBoolean(ReaderPageMath.ANIMATE,enabled).apply();pageEffect.setEnabled(enabled);pageEffect.setAlpha(enabled?1f:.5f);});
        audioCard(R.drawable.ic_reading_page_turn,"Анимация перелистывания","Для режима «Страницы», кроме озвучивания",pageToggle,null);
        addColorRow(pageEffect);
        header("Скрывать при прокрутке");
        settingSwitch("Кнопку воспроизведения",ReaderScrollControls.HIDE_PLAY,false);
        settingSwitch("Кнопку таймера сна",ReaderScrollControls.HIDE_SLEEP,false);
        readingSectionDivider();
        int current=Math.max(0,Math.min(3,prefs.getInt("reading_mode",prefs.getBoolean("rsvp",true)?1:0)));
        modeSelector=col();list.addView(modeSelector,new LinearLayout.LayoutParams(-1,-2));
        gap(10);
        modeSettings=col();list.addView(modeSettings,new LinearLayout.LayoutParams(-1,-2));
        renderModeSelector(current);renderModeSettings(current);
    }
    private void renderModeSelector(int current){
        if(modeSelector==null)return;
        modeSelector.removeAllViews();
        String[] labels={"Обычный","Скорочтение","Курсор","Озвучка"};
        java.util.ArrayList<ColorPickerUi.Choice> options=new java.util.ArrayList<>();
        for(int i=0;i<4;i++){final int mode=i;options.add(new ColorPickerUi.Choice(labels[i],0,modeIconFor(i),current==i,false,()->{
            if(mode==current)return;
            prefs.edit().putInt("reading_mode",mode).putBoolean("rsvp",mode==RSVP).apply();
            renderModeSelector(mode);renderModeSettings(mode);
        }));}
        modeSelector.addView(new ColorPickerUi(this,cardColor()).selector("Режим чтения",labels[current],0,modeIconFor(current),false,options),new LinearLayout.LayoutParams(-1,-2));
    }
    private void renderModeSettings(int current){
        if(modeSettings==null)return;
        LinearLayout outer=list;list=modeSettings;list.removeAllViews();
        ttsWordPreview=null;rsvpPreview=null;rsvpPausedPreview=null;cursorPreview=null;rsvpPreviewLines=null;rsvpPreviewFrame=null;
        try{
            if(current==3){drawHighlightSettings();return;}
            if(current==NORMAL){drawNormalModeSettings();return;}
            addStartDelaySetting(current);
            if(current==CURSOR){drawCursorSettings();return;}
            drawSpeedReadingSettings();
        }finally{list=outer;}
    }
    /** One palette and opacity for the sentence background in both reader TTS screens. */
    void drawHighlightSettings(){
        headerWithHelp("Подсветка текста");
        colorSection("Цвет подсветки предложения","sentence_highlight_color",0xffedca43,true);
        transparencySlider("Прозрачность фона предложения","sentence_highlight_opacity",50);
        gap(8);
        header("Подсветка текущего слова TTS");
        android.widget.Switch wordToggle=new android.widget.Switch(this);
        wordToggle.setText("Выделять произносимое слово");wordToggle.setTextColor(settingsInk());
        wordToggle.setChecked(prefs.getBoolean("tts_word_highlight_enabled",true));list.addView(wordToggle);
        wordToggle.setOnCheckedChangeListener((button,on)->{prefs.edit().putBoolean("tts_word_highlight_enabled",on).apply();draw();});
        colorSection("Цвет подсветки слова TTS","tts_word_highlight_color",0xffffda00,true);
        transparencySlider("Прозрачность подсветки слова TTS","tts_word_highlight_opacity",100);
        ttsWordPreview=highlightPreview(15,false);
        updateWordHighlightPreview();
        ttsWordPreview.setPadding(dp(8),dp(12),dp(8),dp(12));list.addView(ttsWordPreview);
        list.addView(action("Сбросить подсветку слова TTS",()->{
            prefs.edit().remove("tts_word_highlight_color").remove("tts_word_highlight_opacity").remove("tts_word_highlight_enabled").apply();draw();
        }));
    }
    private TextView highlightPreview(int sp,boolean bold){TextView v=new ReaderHighlightTextView(this);v.setTextSize(sp);v.setTextColor(settingsInk());v.setTypeface(Typeface.DEFAULT,bold?Typeface.BOLD:Typeface.NORMAL);return v;}
    /** Live preview: paint-only changes, no book position changes. */
    private void updateWordHighlightPreview(){
        if(ttsWordPreview==null)return;
        android.text.SpannableString sample=new android.text.SpannableString("Пример: озвучиваемое слово выделено цветом");
        int from=sample.toString().indexOf("слово");
        int sentence=ColorValue.opacity(prefs.getInt("sentence_highlight_color",0xffedca43),prefs.getInt("sentence_highlight_opacity",50));
        if(sentence!=0)sample.setSpan(new ReaderBackgroundSpan(sentence),0,sample.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if(prefs.getBoolean("tts_word_highlight_enabled",true)&&prefs.getInt("tts_word_highlight_color",0xffffda00)!=NO_COLOR&&from>=0){
            ReaderWordHighlightSpan word=new ReaderWordHighlightSpan(prefs.getInt("tts_word_highlight_color",0xffffda00),prefs.getInt("tts_word_highlight_opacity",100));word.useCanvas();sample.setSpan(word,from,from+5,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        ttsWordPreview.setText(sample);
    }
    /** Text notes and user color marks do not share the temporary TTS word highlight. */
    void drawAnnotationSettings(){
        headerWithHelp("Выделения и заметки в книге","Выделения и заметки");
        final int[] defaults={0xffe8d46b,0xff8ccba4,0xff8ab4ec,0xffe3a6c8};
        int columns=getResources().getConfiguration().screenWidthDp<340||getResources().getConfiguration().fontScale>1.3f?2:4;
        for(int start=0;start<4;start+=columns){
            LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.TOP);
            for(int i=start;i<Math.min(4,start+columns);i++){
                final String key="annotation_color_"+i;final int fallback=defaults[i];
                View slot=new ColorPickerUi(this,cardColor()).color("Цвет "+(i+1),prefs.getInt(key,fallback),fallback,null,defaults,true,color->{put(key,color);draw();});
                LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1);lp.setMargins(dp(2),dp(2),dp(2),dp(2));row.addView(slot,lp);
            }
            list.addView(row,new LinearLayout.LayoutParams(-1,-2));
        }
        transparencySlider("Прозрачность выделений","annotation_opacity",38);
        annotationPreview=highlightPreview(16,false);annotationPreview.setPadding(dp(9),dp(10),dp(9),dp(10));list.addView(annotationPreview);updateAnnotationPreview();
    }
    private void updateAnnotationPreview(){
        if(annotationPreview==null)return;
        String[] parts={"Выделение","цитата","заметка","важное"};int[] defaults={0xffe8d46b,0xff8ccba4,0xff8ab4ec,0xffe3a6c8};
        android.text.SpannableStringBuilder sample=new android.text.SpannableStringBuilder();
        for(int i=0;i<4;i++){if(i>0)sample.append("  ");int start=sample.length();sample.append(parts[i]);sample.setSpan(new ReaderBackgroundSpan(ColorValue.opacity(prefs.getInt("annotation_color_"+i,defaults[i]),prefs.getInt("annotation_opacity",38))),start,sample.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);}
        annotationPreview.setText(sample);
    }
    void addStartDelaySetting(int mode){
        final String suffix=mode==RSVP?"rsvp":"cursor";
        final String enabledKey="reading_start_delay_"+suffix+"_enabled";
        final String secondsKey="reading_start_delay_"+suffix+"_seconds";
        headerWithHelp("Задержка перед стартом","Задержка старта");
        android.widget.Switch toggle=new android.widget.Switch(this);
        toggle.setTextSize(16);
        toggle.setTextColor(settingsInk());toggle.setPadding(dp(6),dp(5),dp(6),dp(5));
        boolean enabled=prefs.getBoolean(enabledKey,false);
        toggle.setText(enabled?"Включена":"Выключена");toggle.setChecked(enabled);list.addView(toggle);
        final int seconds=Math.max(1,Math.min(10,prefs.getInt(secondsKey,2)));
        TextView value=text("Длительность задержки: "+seconds+" сек",15,false);
        value.setPadding(dp(4),dp(7),0,dp(2));list.addView(value);
        SeekBar seek=new SeekBar(this);seek.setMax(9);seek.setProgress(seconds-1);
        seek.setEnabled(enabled);list.addView(seek);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int progress,boolean fromUser){
                int updated=progress+1;value.setText("Длительность задержки: "+updated+" сек");
                put(secondsKey,updated);
            }
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
        });

        NumericSettingInput.bind(value,seek,"Длительность задержки, сек",1,1,1);
        toggle.setOnCheckedChangeListener((b,checked)->{
            prefs.edit().putBoolean(enabledKey,checked).apply();seek.setEnabled(checked);toggle.setText(checked?"Включена":"Выключена");
        });
        gap(8);
    }
    int modeIconFor(int mode){
        return mode==NORMAL?R.drawable.ic_book:mode==RSVP?R.drawable.ic_mode_speedreading:mode==CURSOR?R.drawable.ic_mode_cursor:R.drawable.ic_microphone;
    }
    void drawNormalModeSettings(){
        headerWithHelp("Выбор слова в обычном режиме","Выбор слова");

        colorSection("Цвет слова","normal_select_text",0xff915439,true);
        percentSlider("Увеличение выбранного слова","normal_select_scale",100,180,110,1);
        gap(18);
    }
    void drawCursorSettings(){
        headerWithHelp("Выделение режима «Курсор»","Режим Курсор");
        colorSection("Цвет фона","cursor_background",0xff96583f,true);
        colorSection("Цвет текста","cursor_text",NO_COLOR,true);
        percentSlider("Размер выделенного слова","cursor_scale",100,180,100,1);
        cursorPreview=highlightPreview(16,false);cursorPreview.setPadding(dp(6),dp(10),dp(6),dp(10));list.addView(cursorPreview);updateCursorPreview();
        gap(8);list.addView(action("Дополнительные паузы",()->cursorPauses()));

        gap(18);
    }
    void drawSpeedReadingSettings(){
        gap(8);headerWithHelp("Размер порции","Скоростное чтение — порции");
        int currentPortion=ReadingWordMap.portion(prefs.getInt("rsvp_portion",1));
        TextView portionLabel=text("Слов за один показ: "+currentPortion+" из 4",15,false);list.addView(portionLabel);
        SeekBar portionSlider=new SeekBar(this);portionSlider.setMax(3);portionSlider.setProgress(currentPortion-1);list.addView(portionSlider);
        portionSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int v,boolean user){portionLabel.setText("Слов за один показ: "+(v+1)+" из 4");put("rsvp_portion",v+1);}            public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}
        });

        NumericSettingInput.bind(portionLabel,portionSlider,"Слов за один показ",1,1,1);
        gap(8);list.addView(action("Дополнительные паузы",this::pauses));gap(12);
        header("Оформление слова");
        colorSection("Цвет текста слова",RsvpAppearance.WORD_TEXT,NO_COLOR,true);
        colorSection("Фон слова",RsvpAppearance.WORD_BG,NO_COLOR,true);
        headerWithHelp("Точка фокусировки","Скоростное чтение — фокус");
        addFocusSwitch("Выделять опорную букву слова", "rsvp_focus_point",true);

        colorSection("Цвет точки фокусировки","rsvp_focus_color",0xffed3030,true);
        gap(12);headerWithHelp("Линии фокусировки","Скоростное чтение — фокус");
        addFocusSwitch("Показывать две линии и вертикальные засечки", "rsvp_focus_lines",true);
        colorSection("Цвет линий","rsvp_line_color",0xff915439,true);
        final int initial=Math.max(0,Math.min(100,prefs.getInt("rsvp_line_position",50)));
        TextView positionLabel=text("Горизонтальная позиция: "+initial+"%",15,false);positionLabel.setPadding(0,dp(12),0,0);list.addView(positionLabel);
        SeekBar position=new SeekBar(this);position.setMax(100);position.setProgress(initial);list.addView(position);
        position.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int v,boolean user){positionLabel.setText("Горизонтальная позиция: "+v+"%");put("rsvp_line_position",v);updateRsvpPreview();}            public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}
        });
        NumericSettingInput.bind(positionLabel,position,"Горизонтальная позиция, %",0,1,1);
        rsvpPreviewFrame=new android.widget.FrameLayout(this);rsvpPreviewFrame.setBackground(rounded(bg,12));
        rsvpPreview=highlightPreview(26,true);rsvpPreview.setGravity(Gravity.CENTER);rsvpPreview.setSingleLine(true);rsvpPreview.setPadding(0,0,0,0);
        rsvpPreviewFrame.addView(rsvpPreview,new android.widget.FrameLayout.LayoutParams(-1,-1));
        rsvpPreviewLines=new FocusLinesView(this);rsvpPreviewFrame.addView(rsvpPreviewLines,new android.widget.FrameLayout.LayoutParams(-1,-1));
        list.addView(rsvpPreviewFrame,new LinearLayout.LayoutParams(-1,dp(126)));
        header("Выбранное слово на паузе");
        colorSection("Цвет текста на паузе",RsvpAppearance.PAUSE_TEXT,0xff915439,true);
        colorSection("Фон слова на паузе",RsvpAppearance.PAUSE_BG,0xffffc94e,true);
        transparencySlider("Прозрачность фона",RsvpAppearance.PAUSE_OPACITY,40);
        percentSlider("Увеличение слова",RsvpAppearance.PAUSE_SCALE,100,180,110,1);
        rsvpPausedPreview=highlightPreview(16,false);rsvpPausedPreview.setPadding(dp(6),dp(10),dp(6),dp(10));list.addView(rsvpPausedPreview);updateRsvpPreview();

        addFocusSwitch("Выбирать слово прокруткой вместо касания", "rsvp_scroll_words",false);

        gap(18);
    }
    void addFocusSwitch(String caption,String key,boolean defaultValue){
        android.widget.Switch sw=new android.widget.Switch(this);sw.setText(caption);sw.setTextSize(15);
        sw.setTextColor(settingsInk());sw.setChecked(prefs.getBoolean(key,defaultValue));
        sw.setPadding(dp(4),dp(8),dp(4),dp(8));list.addView(sw);
        sw.setOnCheckedChangeListener((button,checked)->{prefs.edit().putBoolean(key,checked).apply();updateRsvpPreview();});
    }
    private void updateRsvpPreview(){
        if(rsvpPreview==null)return;
        RsvpAppearance a=new RsvpAppearance(prefs);String word="скорость";
        android.text.SpannableString active=new android.text.SpannableString(word);
        if(a.wordBg!=NO_COLOR)active.setSpan(new ReaderBackgroundSpan(a.wordBg),0,word.length(),android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        int focus=prefs.getInt("rsvp_focus_color",0xffed3030);int orp=ReadingWordMap.orp(word.length());
        if(prefs.getBoolean("rsvp_focus_point",true)&&focus!=NO_COLOR&&orp>=0&&orp<word.length())active.setSpan(new android.text.style.ForegroundColorSpan(focus),orp,orp+1,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        rsvpPreview.setTypeface(ReaderFontLibrary.rsvp(this,prefs));rsvpPreview.setTextSize(size);rsvpPreview.setTextColor(a.wordText==NO_COLOR?fg:a.wordText);rsvpPreview.setText(active);
        if(rsvpPreviewLines!=null)rsvpPreviewLines.configure(prefs.getBoolean("rsvp_focus_lines",true),prefs.getInt("rsvp_line_color",0xff915439),fg,prefs.getInt("rsvp_line_position",50));
        if(rsvpPausedPreview==null)return;
        android.text.SpannableString paused=new android.text.SpannableString("Он продолжил чтение с прежнего места.");int start=paused.toString().indexOf("чтение"),end=start+6;
        if(a.pauseBg!=NO_COLOR&&a.pauseOpacity>0)paused.setSpan(new ReaderBackgroundSpan(ColorValue.opacity(a.pauseBg,a.pauseOpacity)),start,end,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if(a.pauseText!=NO_COLOR)paused.setSpan(new android.text.style.ForegroundColorSpan(a.pauseText),start,end,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if(a.pauseScale>100)paused.setSpan(new android.text.style.RelativeSizeSpan(a.pauseScale/100f),start,end,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        rsvpPausedPreview.setTypeface(face());rsvpPausedPreview.setTextSize(ReaderTypography.textSize(size));ReaderTypography.apply(rsvpPausedPreview,size,prefs.getInt("reading_line_spacing_percent",50));rsvpPausedPreview.setTextColor(fg);rsvpPausedPreview.setText(paused);
    }
    private void updateCursorPreview(){
        if(cursorPreview==null)return;
        android.text.SpannableString sample=new android.text.SpannableString("Он продолжил чтение с прежнего места.");int start=sample.toString().indexOf("чтение"),end=start+6;
        int background=prefs.getInt("cursor_background",0xff96583f),color=prefs.getInt("cursor_text",NO_COLOR),scale=Math.max(100,Math.min(180,prefs.getInt("cursor_scale",100)));
        if(background!=NO_COLOR)sample.setSpan(new ReaderBackgroundSpan(background),start,end,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if(color!=NO_COLOR)sample.setSpan(new android.text.style.ForegroundColorSpan(color),start,end,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if(scale>100)sample.setSpan(new android.text.style.RelativeSizeSpan(scale/100f),start,end,android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        cursorPreview.setTextColor(fg);cursorPreview.setTypeface(face());cursorPreview.setTextSize(ReaderTypography.textSize(size));ReaderTypography.apply(cursorPreview,size,prefs.getInt("reading_line_spacing_percent",50));cursorPreview.setText(sample);
    }
    private void addColorRow(View control){LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(3),0,dp(3));list.addView(control,lp);}
    void colorSection(String caption,String key,int fallback,boolean allowNone){
        int selected=prefs.getInt(key,fallback);
        int[] old={0xffff1212,0xffff9100,0xffffdf00,0xff00dd28,0xff1150e8,0xffe000e0,0xff915439,0xff30221e,fallback};
        addColorRow(new ColorPickerUi(this,cardColor()).color(caption,selected,fallback,allowNone?("rsvp_line_color".equals(key)?"Цвет темы":"Без цвета"):null,old,false,color->{put(key,color);draw();}));
    }
    private void transparencySlider(String title,String key,int fallback){
        int initial=ReaderTypography.complement(prefs.getInt(key,fallback));
        TextView label=text(title+": "+initial+"%",15,false);label.setPadding(0,dp(4),0,0);list.addView(label);
        SeekBar seek=new SeekBar(this);seek.setMax(100);seek.setProgress(initial);list.addView(seek);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int value,boolean user){
                label.setText(title+": "+value+"%");
                put(key,ReaderTypography.complement(value)); // retain old persisted opacity values
                if("tts_word_highlight_opacity".equals(key)||"sentence_highlight_opacity".equals(key))updateWordHighlightPreview();
                if("annotation_opacity".equals(key))updateAnnotationPreview();
                if(RsvpAppearance.PAUSE_OPACITY.equals(key))updateRsvpPreview();
            }
            public void onStartTrackingTouch(SeekBar bar){}public void onStopTrackingTouch(SeekBar bar){}
        });
        NumericSettingInput.bind(label,seek,title+", %",0,1,1);
    }
    void percentSlider(String title,String key,int min,int max,int fallback,int step){
        final int initial=Math.max(min,Math.min(max,prefs.getInt(key,fallback)));
        TextView label=text(title+": "+initial+"%",15,false);label.setPadding(0,dp(4),0,0);list.addView(label);
        SeekBar seek=new SeekBar(this);seek.setMax((max-min)/Math.max(1,step));seek.setProgress((initial-min)/Math.max(1,step));list.addView(seek);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int v,boolean user){int value=min+v*Math.max(1,step);label.setText(title+": "+value+"%");put(key,value);if("tts_word_highlight_opacity".equals(key))updateWordHighlightPreview();if("annotation_opacity".equals(key))updateAnnotationPreview();if(RsvpAppearance.PAUSE_OPACITY.equals(key)||RsvpAppearance.PAUSE_SCALE.equals(key))updateRsvpPreview();if("cursor_scale".equals(key))updateCursorPreview();}            public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}
        });
        NumericSettingInput.bind(label,seek,title+", %",min,Math.max(1,step),1);
    }

    private void settingSwitch(String title,String key,boolean fallback){
        android.widget.Switch toggle=new android.widget.Switch(this);
        toggle.setText(title);toggle.setTextColor(settingsInk());toggle.setTextSize(15);
        toggle.setChecked(prefs.getBoolean(key,fallback));
        toggle.setPadding(dp(4),dp(12),dp(4),dp(12));
        toggle.setOnCheckedChangeListener((button,enabled)->prefs.edit().putBoolean(key,enabled).apply());
        LinearLayout.LayoutParams spacing=new LinearLayout.LayoutParams(-1,-2);
        spacing.setMargins(0,dp(5),0,dp(5));
        list.addView(toggle,spacing);
    }
    // Matching minimal, outlined 24dp icons with the supplied Audio screen mockup.
    private LinearLayout audioCard(int icon,String title,String subtitle,View accessory,Runnable action){
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(6),dp(9),dp(6),dp(9)); // explanatory text stays on the common background
        android.widget.ImageView image=new android.widget.ImageView(this);
        image.setImageResource(icon);image.setColorFilter(settingsInk());
        image.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        image.setBackground(rounded(cardColor(),10));image.setPadding(dp(6),dp(6),dp(6),dp(6));
        row.addView(image,new LinearLayout.LayoutParams(dp(36),dp(36)));
        LinearLayout words=new LinearLayout(this);words.setOrientation(LinearLayout.VERTICAL);
        words.setPadding(dp(13),0,dp(4),0);
        TextView h=text(title,15,true);words.addView(h);
        if(subtitle!=null&&!subtitle.isEmpty()){
            TextView caption=text(subtitle,12,false);caption.setAlpha(.75f);
            // Allow an optional second line for a long selected value, while still
            // preventing a verbose setting from expanding the row indefinitely.
            caption.setMaxLines(5);caption.setEllipsize(android.text.TextUtils.TruncateAt.END);
            words.addView(caption);
        }
        row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        if(accessory!=null){
            LinearLayout.LayoutParams accessoryParams=new LinearLayout.LayoutParams(-2,-2);
            accessoryParams.leftMargin=dp(6);
            row.addView(accessory,accessoryParams);
        }
        if(action!=null){row.setOnClickListener(v->action.run());row.setContentDescription(title);}
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin=dp(5);lp.bottomMargin=dp(6);list.addView(row,lp);
        return row;
    }
    private void addInlineHelp(LinearLayout row,String title,String explanation){
        if(explanation==null||explanation.trim().isEmpty())return;
        ImageView info=new ImageView(this);
        info.setImageResource(R.drawable.ic_info_help);info.setColorFilter(settingsInk());
        info.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        info.setPadding(dp(12),dp(12),dp(12),dp(12));
        info.setContentDescription("Справка: "+title);
        row.addView(info,new LinearLayout.LayoutParams(dp(48),dp(48)));
        info.setOnClickListener(v->startActivity(new Intent(this,ActivityInfo.class)
            .putExtra("help_section",title).putExtra("help_body",explanation)));
    }
    private TextView settingValue(String value){
        TextView label=text(value,14,false);
        label.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);
        // A trailing action must never consume the width of the setting title.
        label.setSingleLine(true);
        label.setEllipsize(android.text.TextUtils.TruncateAt.END);
        label.setMaxWidth(dp(108));
        return label;
    }
    private void audioLink(int icon,String title,String info,String value,Runnable action){
        String selection=value==null?"":value.trim();
        // Long summaries belong below the setting title, not in the trailing
        // accessory. Otherwise LinearLayout measures the accessory first and
        // compresses the weighted title to a 1-character-wide column.
        if(selection.length()>18){
            String details=selection;
            TextView chevron=settingValue("›");
            chevron.setTextSize(22);
            chevron.setMinWidth(dp(24));
            LinearLayout row=audioCard(icon,title,details,chevron,action);
            addInlineHelp(row,title,info);
        }else{
            TextView tail=settingValue(selection+"  ›");
            LinearLayout row=audioCard(icon,title,null,tail,action);
            addInlineHelp(row,title,info);
        }
    }
    private void audioToggle(int icon,String title,String info,String key,boolean initial){
        android.widget.Switch sw=new android.widget.Switch(this);sw.setShowText(false);
        sw.setChecked(prefs.getBoolean(key,initial));
        sw.setOnCheckedChangeListener((v,on)->{
            prefs.edit().putBoolean(key,on).apply();
            if("edge_backup_tts_enabled".equals(key))draw();
        });
        LinearLayout row=audioCard(icon,title,null,sw,()->sw.setChecked(!sw.isChecked()));
        addInlineHelp(row,title,info);
    }
    private void audioDivider(){
        gap(13);
        View line=new View(this);line.setBackgroundColor(settingsInk()==Color.WHITE?0x55ffffff:0x55866d5c);
        list.addView(line,new LinearLayout.LayoutParams(-1,dp(1)));
        gap(7);
    }
    private void ttsResumeChoiceDialog(){
        final String[] options={"С начала предыдущего предложения","С начала текущего предложения"};
        int selected=TtsResumeChoice.previous(this)?0:1;
        // Use the same themed, animated, swipe-dismissible sheet as reading modes
        // and chapter selection.  It inherits the user's accent and selection colors.
        UiNavigationSheet.showTopChoices(this,"Продолжение TTS после паузы",options,selected,which->{
            TtsResumeChoice.set(this,which==0?TtsResumeChoice.PREVIOUS:TtsResumeChoice.CURRENT);
            draw();
        });
    }
    void drawAudioSettings(){
        header("Воспроизведение в фоне");
        audioToggle(R.drawable.ic_audio_timer,"Автопауза при других звуках","При звонке пауза всегда; при выключении будильники и другие приложения не ставят паузу",PlaybackAudioFocus.AUTO_PAUSE_KEY,true);
        audioDivider();
        header("TTS");
        audioLink(R.drawable.ic_audio_timer,"Продолжение TTS после паузы",
            "",TtsResumeChoice.summary(this),this::ttsResumeChoiceDialog);
        audioLink(R.drawable.ic_tts_engine,"Локальный голос","Установленные русские голоса Samsung, Google и других движков","Выбрать",()->startActivity(new Intent(this,TtsVoiceActivity.class)));
        audioToggle(R.drawable.ic_tts_engine,"Резервный способ озвучивания",
            "При недоступности Edge TTS автоматически продолжать через установленный TTS-движок",
            "edge_backup_tts_enabled",false);
        if(prefs.getBoolean("edge_backup_tts_enabled",false)){
            backupTtsSettingRow();
        }
        audioToggle(R.drawable.ic_tts_autoplay,"Автовоспроизведение при касании","Начинать озвучку сразу после выбора предложения","tts_tap_autoplay",false);
        audioToggle(R.drawable.ic_audio_timer,"Обрезка краевой тишины",
            "Edge TTS: удалять только краевую тишину и рассчитывать паузы между предложениями. Для новых и скачанных глав; действует со следующего сеанса, без повторного синтеза.",
            EdgeReadestPolicy.TRIM,false);
        audioLink(R.drawable.ic_edge_dictionary,"Словарь TTS",
            "", "",()->startActivity(new android.content.Intent(this,EdgeDictionaryActivity.class)));
        audioDivider();
        header("Аудиокниги MP3 / M4A");
        audioLink(R.drawable.ic_equalizer,"Эквалайзер","Настройка звучания аудиокниг",equalizerLabel(),this::equalizerDialog);
        audioLink(R.drawable.ic_audio_timer,"Автоотмотка после паузы","Вернуться к ранее прослушанному месту",autoRewindLabel(),this::autoRewindDialog);
        audioLink(R.drawable.ic_rewind,"Перемотка секундами","Интервал шагов плеера",AudioPlaybackPrefs.seekSeconds(this)+" сек",()->seekStepDialog(false));
        audioLink(R.drawable.ic_rewind,"Перемотка минутами","Интервал шагов плеера",AudioPlaybackPrefs.seekMinutes(this)+" мин",()->seekStepDialog(true));
        gap(18);
    }
    private void backupTtsSettingRow(){
        String chosen=prefs.getString("edge_backup_tts_engine","");
        LinearLayout accessory=new LinearLayout(this);accessory.setGravity(Gravity.CENTER_VERTICAL);
        ImageView engine=new ImageView(this);
        engine.setImageDrawable(chosen.isEmpty()?
            androidx.core.content.ContextCompat.getDrawable(this,R.drawable.ic_android_tts):
            TtsEngineIcons.load(this,chosen));
        engine.setScaleType(ImageView.ScaleType.FIT_CENTER);
        accessory.addView(engine,new LinearLayout.LayoutParams(dp(31),dp(31)));
        TextView arrow=settingValue("›");arrow.setTextSize(22);arrow.setPadding(dp(5),0,0,0);
        accessory.addView(arrow);
        LinearLayout row=audioCard(R.drawable.ic_tts_engine,"Резервный TTS",null,accessory,this::backupTtsEngineDialog);
        addInlineHelp(row,"Резервный TTS","Движок для автоматического переключения при недоступности Edge TTS");
    }
    private String shortTtsLabel(String packageId,String systemLabel){
        if(packageId==null||packageId.isEmpty())return "Системный Android TTS";
        if("com.google.android.tts".equals(packageId))return "Google";
        if("ru.kost.ruvoice".equals(packageId))return "RuVoice TTS";
        String name=systemLabel==null?"":systemLabel.trim();
        if(name.isEmpty())return packageId;
        if(name.toLowerCase(java.util.Locale.ROOT).contains("google"))return "Google";
        return name;
    }
    private void backupTtsEngineDialog(){
        final android.speech.tts.TextToSpeech[] holder=new android.speech.tts.TextToSpeech[1];
        holder[0]=new android.speech.tts.TextToSpeech(this,status->{
            runOnUiThread(()->{
                if(isFinishing()||isDestroyed()){
                    if(holder[0]!=null)holder[0].shutdown();return;
                }
                java.util.ArrayList<String> labels=new java.util.ArrayList<>();
                java.util.ArrayList<String> ids=new java.util.ArrayList<>();
                labels.add("Системный Android TTS");ids.add("");
                if(holder[0]!=null&&status==android.speech.tts.TextToSpeech.SUCCESS){
                    for(android.speech.tts.TextToSpeech.EngineInfo engine:holder[0].getEngines()){
                        if(engine!=null&&engine.name!=null&&!ids.contains(engine.name)){
                            labels.add(shortTtsLabel(engine.name,engine.label));ids.add(engine.name);
                        }
                    }
                }
                if(holder[0]!=null){holder[0].shutdown();holder[0]=null;}
                String selected=prefs.getString("edge_backup_tts_engine","");
                UiNavigationSheet.showTopCustom(this,"Резервный TTS",(choices,dialog)->{
                    ScrollView scroll=new ScrollView(this);
                    LinearLayout items=new LinearLayout(this);items.setOrientation(LinearLayout.VERTICAL);
                    scroll.addView(items);
                    LinearLayout.LayoutParams scrollLp=new LinearLayout.LayoutParams(-1,-2);
                    scrollLp.height=Math.min(dp(410),(int)(getResources().getDisplayMetrics().heightPixels*.58f));
                    choices.addView(scroll,scrollLp);
                    for(int n=0;n<ids.size();n++){
                        final String packageId=ids.get(n);
                        boolean isDefault=n==0;
                        if(n==1){View separator=new View(this);
                            separator.setBackgroundColor(settingsInk()==Color.WHITE?0x55ffffff:0x55866d5c);
                            LinearLayout.LayoutParams sepLp=new LinearLayout.LayoutParams(-1,dp(1));sepLp.setMargins(dp(8),dp(8),dp(8),dp(8));
                            items.addView(separator,sepLp);
                        }
                        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);
                        row.setPadding(dp(12),dp(10),dp(12),dp(10));
                        row.setBackground(outlined(cardColor(),14));
                        LinearLayout.LayoutParams rowLp=new LinearLayout.LayoutParams(-1,-2);
                        rowLp.bottomMargin=dp(6);items.addView(row,rowLp);
                        ImageView icon=new ImageView(this);
                        if(isDefault){icon.setImageResource(R.drawable.ic_android_tts);icon.setColorFilter(settingsInk());}
                        else icon.setImageDrawable(TtsEngineIcons.load(this,packageId));
                        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
                        row.addView(icon,new LinearLayout.LayoutParams(dp(36),dp(36)));
                        LinearLayout words=new LinearLayout(this);words.setOrientation(LinearLayout.VERTICAL);
                        words.setPadding(dp(11),0,dp(6),0);
                        TextView title=text(labels.get(n),15,true);title.setMaxLines(2);
                        words.addView(title);
                        if(!isDefault){TextView packageName=text(packageId,11,false);
                            packageName.setAlpha(.74f);packageName.setSingleLine(true);
                            packageName.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
                            words.addView(packageName);
                        }
                        row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
                        ImageView selectedMark=TtsSelectionMark.view(this,selected.equals(packageId));
                        row.addView(selectedMark,new LinearLayout.LayoutParams(dp(24),dp(24)));
                        row.setMinimumHeight(dp(62));
                        row.setOnClickListener(view->{prefs.edit().putString("edge_backup_tts_engine",packageId).apply();
                            dialog.dismiss();draw();});
                    }
                    TextView cancel=text("ОТМЕНА",14,true);cancel.setTextColor(settingsInk());
                    cancel.setGravity(Gravity.RIGHT|Gravity.CENTER_VERTICAL);
                    cancel.setPadding(dp(12),dp(12),dp(12),dp(12));
                    choices.addView(cancel,new LinearLayout.LayoutParams(-1,dp(52)));
                    cancel.setOnClickListener(v->dialog.dismiss());
                });
            });
        });
    }
    private void edgeDictionaryDialog(){
        // The old 8 KB SharedPreferences text editor would overwrite migrated rules.
        // Always use the SQLite editor for every entry point.
        startActivity(new android.content.Intent(this,EdgeDictionaryActivity.class));
    }
    private void audioSpeedDialog(){
        final float[] rates={.5f,.75f,1f,1.1f,1.25f,1.5f,1.75f,2f,2.5f,3f};
        final String[] labels={"0.5×","0.75×","1×","1.1×","1.25×","1.5×","1.75×","2×","2.5×","3×"};
        float saved=prefs.getFloat("audio_speed",1f);int selected=2;
        for(int i=0;i<rates.length;i++)if(Math.abs(saved-rates[i])<.01f)selected=i;
        new SwipeDialogs.Builder(this).setTitle("Скорость аудиокниг")
            .setSingleChoiceItems(labels,selected,(dialog,n)->{
                prefs.edit().putFloat("audio_speed",rates[n]).apply();
                startService(new Intent(this,AudioPlaybackService.class)
                    .setAction(AudioPlaybackService.SPEED).putExtra("speed",rates[n]));
                dialog.dismiss();draw();
            }).setNegativeButton("Отмена",null).show();
    }
    private void audioSleepDialog(){
        final int[] minutes={0,5,10,15,30,60};
        final String[] items={"Выключить","5 минут","10 минут","15 минут","30 минут","60 минут"};
        new SwipeDialogs.Builder(this).setTitle("Таймер сна")
            .setItems(items,(dialog,n)->startService(new Intent(this,AudioPlaybackService.class)
                .setAction(AudioPlaybackService.SLEEP).putExtra("minutes",minutes[n])))
            .setNegativeButton("Отмена",null).show();
    }
    String autoRewindLabel(){int sec=AudioPlaybackPrefs.pauseRewindSeconds(this);
        return sec==0?"выключена":sec==60?"1 мин":sec+" сек";
    }
    void autoRewindDialog(){
        final int[] values={0,5,10,15,30,60};
        final String[] names={"Выключено","5 секунд","10 секунд","15 секунд","30 секунд","1 минута"};
        int selected=0,stored=AudioPlaybackPrefs.pauseRewindSeconds(this);
        for(int i=0;i<values.length;i++)if(stored==values[i])selected=i;
        new SwipeDialogs.Builder(this).setTitle("Автоотмотка после паузы")
            .setSingleChoiceItems(names,selected,(d,n)->{prefs.edit().putInt(AudioPlaybackPrefs.REWIND_ON_RESUME,values[n]).apply();d.dismiss();draw();})
            .setNegativeButton("Отмена",null).show();
    }
    void seekStepDialog(boolean minutes){
        int current=minutes?AudioPlaybackPrefs.seekMinutes(this):AudioPlaybackPrefs.seekSeconds(this);
        int maximum=minutes?120:3600;
        EditText field=new EditText(this);field.setInputType(InputType.TYPE_CLASS_NUMBER);
        field.setSingleLine(true);field.setText(String.valueOf(current));field.selectAll();
        LinearLayout panel=col();panel.setPadding(dp(22),dp(5),dp(22),0);
        panel.addView(text("Интервал от 1 до "+maximum+(minutes?" минут":" секунд"),14,false));
        panel.addView(field);
        new SwipeDialogs.Builder(this).setTitle(minutes?"Интервал перемотки в минутах":"Интервал перемотки в секундах")
            .setView(panel).setNegativeButton("Отмена",null)
            .setPositiveButton("Сохранить",(d,w)->{
                try{int value=Integer.parseInt(field.getText().toString().trim());
                    int bounded=AudioPlaybackPrefs.clamp(value,1,maximum);
                    prefs.edit().putInt(minutes?AudioPlaybackPrefs.SEEK_MINUTES:AudioPlaybackPrefs.SEEK_SECONDS,bounded).apply();
                }catch(NumberFormatException ignored){}
                draw();
            }).show();
    }
    String equalizerLabel(){
        String current=prefs.getString("audio_equalizer","off");
        for(int i=0;i<AudioEqualizer.KEYS.length;i++)if(AudioEqualizer.KEYS[i].equals(current))
            return "custom".equals(current)?prefs.getString("eq_custom_name","Пользовательский"):AudioEqualizer.LABELS[i];
        return "Выключен";
    }
    void equalizerDialog(){
        java.util.ArrayList<String> labels=new java.util.ArrayList<>(java.util.Arrays.asList(AudioEqualizer.LABELS));
        java.util.ArrayList<String> values=new java.util.ArrayList<>(java.util.Arrays.asList(AudioEqualizer.KEYS));
        try{
            org.json.JSONObject saved=new org.json.JSONObject(prefs.getString("eq_saved_profiles","{}"));
            java.util.Iterator<String> keys=saved.keys();
            while(keys.hasNext()){
                String key=keys.next();labels.add("Сохранённый · "+key);values.add("saved:"+key);
            }
        }catch(Exception ignored){}
        new SwipeDialogs.Builder(this).setTitle("Эквалайзер")
            .setItems(labels.toArray(new String[0]),(d,which)->{
                String choice=values.get(which);
                if("custom".equals(choice)){customEqualizerDialog();return;}
                if(choice.startsWith("saved:")){
                    try{org.json.JSONObject saved=new org.json.JSONObject(prefs.getString("eq_saved_profiles","{}"));
                        String key=choice.substring(6);org.json.JSONArray arr=saved.getJSONArray(key);
                        float[] curve=new float[5];for(int i=0;i<5;i++)curve[i]=(float)arr.optDouble(i,0);
                        saveCustomCurve(curve,key);
                    }catch(Exception ignored){}
                }else prefs.edit().putString("audio_equalizer",choice).apply();
                AudioEqualizer.apply(this);draw();
            }).setNegativeButton("Отмена",null).show();
    }
    void saveCustomCurve(float[] curve,String name){
        StringBuilder csv=new StringBuilder();for(int i=0;i<5;i++){if(i>0)csv.append(',');csv.append(curve[i]);}
        prefs.edit().putString("audio_equalizer","custom")
            .putString("eq_custom_bands",csv.toString()).putString("eq_custom_name",name).apply();
        AudioEqualizer.apply(this);
    }
    void customEqualizerDialog(){
        float[] initial=AudioEqualizer.gains(this);
        LinearLayout panel=col();panel.setPadding(dp(16),0,dp(16),dp(2));
        int[] freq={60,230,910,3600,14000};
        final SeekBar[] sliders=new SeekBar[5];final TextView[] indicators=new TextView[5];
        for(int i=0;i<5;i++){
            LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);panel.addView(row);
            TextView name=text(freq[i]>=1000?String.format(java.util.Locale.ROOT,"%.1f кГц",freq[i]/1000f):freq[i]+" Гц",12,false);
            row.addView(name,new LinearLayout.LayoutParams(dp(71),-2));
            SeekBar slider=new SeekBar(this);slider.setMax(24);
            slider.setProgress(Math.max(0,Math.min(24,Math.round(initial[i])+12)));
            row.addView(slider,new LinearLayout.LayoutParams(0,dp(56),1));
            final int index=i;
            TextView val=text(String.valueOf(slider.getProgress()-12)+" дБ",12,false);
            row.addView(val,new LinearLayout.LayoutParams(dp(55),-2));sliders[i]=slider;indicators[i]=val;
            slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
                public void onProgressChanged(SeekBar s,int v,boolean user){indicators[index].setText((v-12)+" дБ");}
                public void onStartTrackingTouch(SeekBar s){}public void onStopTrackingTouch(SeekBar s){}
            });
            NumericSettingInput.bind(val,slider,"Эквалайзер, дБ",-12,1,1);
        }
        android.widget.EditText profile=new android.widget.EditText(this);
        profile.setSingleLine(true);profile.setHint("Название профиля");
        profile.setText(prefs.getString("eq_custom_name","Мой профиль"));panel.addView(profile);
        new SwipeDialogs.Builder(this).setTitle("Пользовательский эквалайзер")
            .setView(panel).setNeutralButton("Сброс",(d,w)->{saveCustomCurve(new float[5],"Пользовательский");draw();})
            .setNegativeButton("Отмена",null)
            .setPositiveButton("Сохранить",(d,w)->{
                float[] curve=new float[5];for(int i=0;i<5;i++)curve[i]=sliders[i].getProgress()-12;
                String label=profile.getText().toString().trim();if(label.isEmpty())label="Пользовательский";
                if(label.length()>40)label=label.substring(0,40);
                saveCustomCurve(curve,label);
                try{org.json.JSONObject saved=new org.json.JSONObject(prefs.getString("eq_saved_profiles","{}"));
                    org.json.JSONArray data=new org.json.JSONArray();for(float v:curve)data.put(v);
                    saved.put(label,data);prefs.edit().putString("eq_saved_profiles",saved.toString()).apply();
                }catch(Exception ignored){}
                draw();
            }).show();
    }
    void ttsEngineDialog(){
        String[] actions={"com.android.settings.TTS_SETTINGS","android.settings.TTS_SETTINGS",
                android.provider.Settings.ACTION_VOICE_INPUT_SETTINGS,android.provider.Settings.ACTION_SETTINGS};
        for(String action:actions){
            try {startActivity(new Intent(action));return;}
            catch(android.content.ActivityNotFoundException ignored){}
            catch(SecurityException ignored){}
        }
        new SwipeDialogs.Builder(this).setMessage("Системные настройки синтеза речи недоступны на этом устройстве.")
                .setPositiveButton("OK",null).show();
    }
    private void addDownloadFolder(String menuId,int request,String key){
        String name=DrawerMenuStore.name(this,menuId);boolean granted=DownloadFolderPicker.granted(this,key);
        String path=DownloadFolderPicker.displayTreePath(this,key);LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);
        int fill=buttonFill(),ink=contrast(fill);row.setBackground(rounded(fill,15));row.setPadding(dp(12),dp(9),dp(12),dp(9));row.setMinimumHeight(dp(48));
        ImageView icon=new ImageView(this);icon.setImageResource(DrawerMenuStore.icon(menuId,this));icon.setColorFilter(ink);icon.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        LinearLayout.LayoutParams iconLp=new LinearLayout.LayoutParams(dp(28),dp(28));iconLp.rightMargin=dp(12);row.addView(icon,iconLp);
        LinearLayout words=col();TextView label=text(name+":",16,true);label.setTextColor(ink);words.addView(label);
        TextView directory=text(path,13,false);directory.setTextColor(ink);directory.setMaxLines(2);directory.setEllipsize(android.text.TextUtils.TruncateAt.END);words.addView(directory);
        row.addView(words,new LinearLayout.LayoutParams(0,-2,1));
        if(granted){row.addView(SelectionMark.view(this,UiColorScheme.success(this),"Доступ предоставлен"));}
        else if(DownloadFolderPicker.selected(this,key)!=null){TextView warning=text("!",20,true);warning.setTextColor(UiColorScheme.error(this));warning.setContentDescription("Требуется доступ");row.addView(warning,new LinearLayout.LayoutParams(dp(24),-2));}
        row.setContentDescription(name+": "+path+(granted?". Доступ предоставлен":". Требуется выбрать папку или разрешить доступ"));row.setFocusable(true);row.setOnClickListener(v->DownloadFolderPicker.choose(this,request,key));
        row.setOnLongClickListener(v->{new RoundedDialogs.Builder(this).setTitle(name).setMessage(directory.getText()).setPositiveButton("Закрыть",null).show();return true;});
        DownloadFolderPicker.resolveDisplayTreePath(this,key,resolved->{if(row.isAttachedToWindow()){directory.setText(resolved);row.setContentDescription(name+": "+resolved+(granted?". Доступ предоставлен":". Требуется доступ"));}});
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.setMargins(0,dp(3),0,dp(3));list.addView(row,lp);
        String error=DownloadFolderPicker.lastIssue(this,key);if(!error.isEmpty())list.addView(text("Ошибка "+name+": "+error,12,false));
    }
    private View downloadFoldersAnchor;
    private boolean revealDownloadFolders;
    private void drawDownloadFoldersSection(){
        gap(12);
        View separator=new View(this);
        separator.setBackgroundColor(settingsInk()==Color.WHITE?0x55ffffff:0x55866d5c);
        list.addView(separator,new LinearLayout.LayoutParams(-1,dp(1)));
        gap(5);
        header("Папки загрузок");
        downloadFoldersAnchor=list.getChildAt(list.getChildCount()-1);
        addDownloadFolder("reading",DownloadFolderPicker.BOOK_REQUEST,DownloadFolderPicker.BOOK);
        addDownloadFolder("comic",DownloadFolderPicker.MANGA_REQUEST,DownloadFolderPicker.MANGA);
        addDownloadFolder("audio",DownloadFolderPicker.AUDIO_REQUEST,DownloadFolderPicker.AUDIO);
        list.addView(action("Повторить сохранение готовых файлов",R.drawable.ic_save_local,()->{
            new SwipeDialogs.Builder(this).setTitle("Повторное сохранение")
                .setMessage("Перепроверить готовые MP3, CBZ и HTML-книги и сохранить их в выбранные папки книг, комиксов и аудиокниг? Исходники не удаляются. Большая библиотека потребует времени и свободного места.")
                .setNegativeButton("Отмена",null)
                .setPositiveButton("Сохранить",(dialog,which)->{
                    android.widget.Toast.makeText(this,"Проверяем готовые файлы…",android.widget.Toast.LENGTH_SHORT).show();
                    new Thread(()->{
                        CategorySafRecovery.Report report=CategorySafRecovery.restore(this);
                        runOnUiThread(()->{
                            if(isFinishing())return;
                            new SwipeDialogs.Builder(this).setTitle("Сохранение в SAF")
                                .setMessage(report.summary()).setPositiveButton("Понятно",null).show();
                            draw();
                        });
                    },"saf-recovery-v165").start();
                }).show();
        }));
        list.addView(action("Проверить и очистить дубликаты",R.drawable.ic_log_refresh,()->{
            android.widget.Toast.makeText(this,"Проверяем аудиофайлы…",android.widget.Toast.LENGTH_SHORT).show();
            new Thread(()->{
                AudioSafDuplicates.Report scan=AudioSafDuplicates.inspect(getApplicationContext(),false);
                runOnUiThread(()->{
                    if(isFinishing()||isDestroyed())return;
                    new SwipeDialogs.Builder(this).setTitle("Безопасная очистка MP3")
                        .setMessage(scan.summary()+"\n\nУдалим только проверенные полные копии из Android/data. SAF-файлы и незавершённые загрузки не затрагиваются.")
                        .setNegativeButton("Отмена",null)
                        .setPositiveButton("Очистить",(d,w)->{
                            new Thread(()->{
                                AudioSafDuplicates.Report result=AudioSafDuplicates.inspect(getApplicationContext(),true);
                                runOnUiThread(()->{
                                    if(!isFinishing())new SwipeDialogs.Builder(this)
                                        .setTitle("Очистка завершена").setMessage(result.summary())
                                        .setPositiveButton("Закрыть",null).show();
                                });
                            },"audio-saf-duplicate-clean").start();
                        }).show();
                });
            },"audio-saf-duplicate-scan").start();
        }));
        gap(12);
    }
    private boolean webTransferStopped(){if(WebTransferService.current()==null)return true;android.widget.Toast.makeText(this,"Сначала остановите сервер Wi-Fi",android.widget.Toast.LENGTH_SHORT).show();return false;}
    void drawOnlineSettings(){
        header("Переводчик");list.addView(action("Настройки переводчика",R.drawable.ic_translate,()->startActivity(new Intent(this,TranslationSettingsActivity.class))));
        headerWithHelp("Wi-Fi облако");
        list.addView(action("Открыть передачу по Wi-Fi",R.drawable.ic_wifi_transfer,
            ()->startActivity(new Intent(this,WebTransferActivity.class))));
        android.widget.Switch dynamic=new android.widget.Switch(this);dynamic.setText("Динамический порт");dynamic.setTextColor(settingsInk());dynamic.setChecked(WebTransferPrefs.dynamic(this));
        dynamic.setEnabled(WebTransferService.current()==null);list.addView(dynamic);
        dynamic.setOnCheckedChangeListener((button,checked)->{if(WebTransferService.current()==null){prefs.edit().putBoolean(WebTransferPrefs.DYNAMIC,checked).apply();draw();}});
        int configured=WebTransferPrefs.fixedPort(this);
        if(!WebTransferPrefs.dynamic(this))list.addView(action("Порт сервера: "+configured,()->{
            if(!webTransferStopped())return;
            EditText port=new EditText(this);port.setSingleLine(true);port.setInputType(InputType.TYPE_CLASS_NUMBER);
            port.setHint("1024–65535");port.setText(String.valueOf(configured));
            new SwipeDialogs.Builder(this).setTitle("Порт Wi-Fi облако").setView(port)
                .setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(dialog,which)->{
                    if(!webTransferStopped())return;
                    try{int value=Integer.parseInt(port.getText().toString().trim());if(value<1024||value>65535)throw new NumberFormatException();
                        prefs.edit().putInt(WebTransferPrefs.PORT,value).apply();draw();
                    }catch(Exception ignored){android.widget.Toast.makeText(this,"Введите порт от 1024 до 65535",android.widget.Toast.LENGTH_LONG).show();}
                }).show();
        }));
        list.addView(action("Изменить пароль",()->{
            if(!webTransferStopped())return;
            EditText value=new EditText(this);value.setSingleLine(true);value.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_PASSWORD);
            value.setHint("8–64 символа");
            new SwipeDialogs.Builder(this).setTitle("Пароль Wi-Fi облако").setView(value).setNegativeButton("Отмена",null).setPositiveButton("Сохранить",(dialog,which)->{
                if(!webTransferStopped())return;
                try{WebTransferAuth.setPassword(this,value.getText().toString());android.widget.Toast.makeText(this,"Пароль изменён",android.widget.Toast.LENGTH_SHORT).show();}
                catch(Exception ex){android.widget.Toast.makeText(this,ex.getMessage(),android.widget.Toast.LENGTH_LONG).show();}
            }).show();
        }));
        list.addView(action("Сбросить авторизации",()->{if(webTransferStopped()){WebTransferAuth.reset(this);android.widget.Toast.makeText(this,"Авторизации сброшены",android.widget.Toast.LENGTH_SHORT).show();}}));
        list.addView(action("Остановка при простое: "+(WebTransferPrefs.idleMinutes(this)==0?"Только вручную":WebTransferPrefs.idleMinutes(this)+" мин"),()->{
            String[] labels={"5 минут","15 минут","30 минут","Только вручную"};int[] values={5,15,30,0};
            new SwipeDialogs.Builder(this).setTitle("Таймер простоя Wi-Fi облако")
                .setItems(labels,(dialog,n)->{prefs.edit().putInt(WebTransferPrefs.TIMEOUT,values[n]).apply();draw();})
                .setNegativeButton("Отмена",null).show();
        }));
        String duplicate=WebTransferPrefs.duplicate(this);
        list.addView(action("Дубликаты: "+("rename".equals(duplicate)?"С новым именем":"skip".equals(duplicate)?"Пропускать":"Спрашивать"),()->{
            String[] labels={"Спрашивать (без перезаписи)","Пропускать","Сохранять с новым именем"};
            String[] values={"ask","skip","rename"};
            new SwipeDialogs.Builder(this).setTitle("Если файл уже существует")
                .setItems(labels,(dialog,n)->{prefs.edit().putString(WebTransferPrefs.DUPLICATE,values[n]).apply();draw();})
                .setNegativeButton("Отмена",null).show();
        }));
        settingSwitch("Уведомлять о завершении передачи",WebTransferPrefs.NOTIFY,true);
        drawDownloadFoldersSection();
        gap(14);
        header("Версия и обновления");
        TextView installed=text("Установлена: v"+installedVersion()+" (сборка "+installedCode()+")",14,false);
        installed.setPadding(dp(4),0,0,dp(9));list.addView(installed);
        list.addView(action("Проверить версию в GitHub",R.drawable.ic_web_update,
                ()->new UpdateManager(this).checkVersion()));
        gap(14);
        header("Кэш веб-страниц");
        settingSwitch("Предлагать сохранение при выходе","web_save_prompt_enabled",true);
        settingSwitch("Автоматическая очистка","web_cache_auto",true);
        list.addView(action("Срок хранения: "+prefs.getInt("web_cache_days",7)+" дн.",()->new SwipeDialogs.Builder(this).setTitle("Срок хранения").setItems(new String[]{"1 день","3 дня","7 дней","30 дней"},(d,w)->{prefs.edit().putInt("web_cache_days",new int[]{1,3,7,30}[w]).apply();draw();}).show()));
        list.addView(action("Размер кэша: "+prefs.getInt("web_cache_mb",250)+" МБ",()->new SwipeDialogs.Builder(this).setTitle("Размер кэша").setItems(new String[]{"100 МБ","250 МБ","500 МБ","1 ГБ"},(d,w)->{prefs.edit().putInt("web_cache_mb",new int[]{100,250,500,1024}[w]).apply();draw();}).show()));
        TextView clearWeb=action("Очистить кэш веб-страниц",R.drawable.ic_download_action_trash,()->new SwipeDialogs.Builder(this).setTitle("Очистить кэш веб-страниц?").setMessage("Сохранённые страницы и активные задания не затрагиваются.").setNegativeButton("Отмена",null).setPositiveButton("Очистить",(d,w)->new Thread(()->{WebPageImporter.cleanCache(getApplicationContext(),true);runOnUiThread(()->android.widget.Toast.makeText(this,"Очистка завершена. Активные задания сохранены.",android.widget.Toast.LENGTH_SHORT).show());},"web-cache-clean").start()).show());
        clearWeb.setTextColor(UiColorScheme.error(this));
        for(android.graphics.drawable.Drawable icon:clearWeb.getCompoundDrawables())if(icon!=null)icon.mutate().setTint(UiColorScheme.error(this));
        list.addView(clearWeb);
        gap(12);
    }
    private void drawThemePicker(){
        int selected=ReadingThemeCycle.current(prefs);java.util.ArrayList<ColorPickerUi.Choice> options=new java.util.ArrayList<>();
        for(int i=0;i<5;i++){final int theme=i;options.add(new ColorPickerUi.Choice(ReadingThemeCycle.nameFor(i),0,ReadingThemeCycle.iconFor(i),selected==i,false,()->{
            if(ReadingThemeCycle.current(prefs)==ReadingThemeCycle.CUSTOM)ReadingThemeCycle.saveCustom(prefs,bg,fg);
            ReadingThemeCycle.apply(prefs,theme);load();draw();
        }));}
        addColorRow(new ColorPickerUi(this,cardColor()).selector("Тема чтения",ReadingThemeCycle.name(prefs),0,ReadingThemeCycle.icon(prefs),false,options));
    }
    private void appearanceColor(String caption,String key,int selected,int initial,String none,int[] palette){
        addColorRow(new ColorPickerUi(this,cardColor()).color(caption,selected,initial,none,palette,false,color->{
            if("bg".equals(key)){bg=color;put(key,color);}
            else if("fg".equals(key)){fg=color;put(key,color);}
            else if("panel_color".equals(key)&&color==NO_COLOR)prefs.edit().remove(key).apply();
            else put(key,color);
            load();draw();
        }));
    }
    void drawUiColorScheme(){
        String mode=prefs.getString(UiColorScheme.KEY_MODE,"theme");int accent=UiColorScheme.accent(this);
        java.util.ArrayList<ColorPickerUi.Choice> choices=new java.util.ArrayList<>();
        String[] keys={"theme","warm","green","violet"};String[] labels={"Из текущей темы","Тёплая","Зелёная","Сиреневая"};int[] colors={0,0xffa26949,0xff39845b,0xff7551a6};
        for(int i=0;i<keys.length;i++){final String key=keys[i];choices.add(new ColorPickerUi.Choice(labels[i],colors[i],0,key.equals(mode),i!=0,()->{prefs.edit().putString(UiColorScheme.KEY_MODE,key).apply();draw();}));}
        // Same preset colors and RGB editor as every other palette, with existing scheme choices preserved.
        ColorPickerUi picker=new ColorPickerUi(this,cardColor());
        picker.appendColorChoices(choices,"custom".equals(mode)?accent:0,accent,color->{prefs.edit().putInt(UiColorScheme.KEY_CUSTOM,color).putString(UiColorScheme.KEY_MODE,"custom").apply();draw();});
        addColorRow(picker.selector("Схема выделения",UiColorScheme.displayName(this)+" · "+ColorValue.hex(accent),accent,0,false,choices));
        TextView selected=text("Выбранная глава — образец",15,true);int surface=UiColorScheme.neutral(this);
        SelectionMark.attach(selected,accent,true);selected.setTextColor(contrast(surface));GradientDrawable selectedOutline=rounded(surface,10);selectedOutline.setStroke(dp(4),accent);selected.setBackground(selectedOutline);
        selected.setPadding(dp(10),dp(8),dp(10),dp(8));addSampleWithHelp(selected,"Цвет выделения");
    }
    void buttonPalette(boolean primary){
        appearanceColor(primary?"Цвет акцентных кнопок":"Цвет обычных кнопок",primary?"button_accent_color":"button_color",primary?accentButtonColor:buttonColor,primary?ReaderButtonColors.accent(this,0xffa26949):cardColor(),"Стандартный",accentColors);
        int fill=primary?ReaderButtonColors.accent(this,0xffa26949):buttonFill();TextView sample=text(primary?"Акцентная кнопка":"Обычная кнопка",15,true);
        sample.setGravity(Gravity.CENTER);sample.setTextColor(contrast(fill));sample.setBackground(rounded(fill,10));sample.setPadding(dp(8),dp(8),dp(8),dp(8));
        addSampleWithHelp(sample,primary?"Цвет акцентных кнопок":"Цвет обычных кнопок");
    }
    private void addSampleWithHelp(View sample,String section){
        LinearLayout row=new LinearLayout(this);row.setGravity(Gravity.CENTER_VERTICAL);row.addView(sample,new LinearLayout.LayoutParams(0,-2,1));
        ImageView help=new ImageView(this);help.setImageResource(R.drawable.ic_info_help);help.setColorFilter(settingsInk());help.setScaleType(ImageView.ScaleType.CENTER_INSIDE);help.setPadding(dp(12),dp(12),dp(12),dp(12));
        help.setContentDescription("Справка: "+section);help.setFocusable(true);help.setOnClickListener(v->startActivity(new Intent(this,ActivityInfo.class).putExtra("help_section",section)));
        row.addView(help,new LinearLayout.LayoutParams(dp(48),dp(48)));list.addView(row,new LinearLayout.LayoutParams(-1,-2));
    }
    void applyPreview(){if(preview==null)return;preview.setTextColor(fg);preview.setTextSize(ReaderTypography.textSize(size));preview.setTypeface(face());preview.setBackground(rounded(bg,16));ReaderTypography.apply(preview,size,prefs.getInt("reading_line_spacing_percent",50));updateRsvpPreview();updateCursorPreview();}
    void changeSize(int delta){size=Math.max(16,Math.min(76,size+delta));put("size",size);sizeValue.setText(String.valueOf(size));applyPreview();}
    void cursorPauses(){
        int[] values=CursorReadingPolicy.pauses(prefs);
        LinearLayout panel=col();panel.setPadding(dp(14),dp(8),dp(14),0);
        String[] captions={"После знаков пунктуации","На длинных словах (12+ букв)","В конце предложения","Между абзацами"};
        for(int i=0;i<4;i++)addPauseSlider(panel,captions[i],CursorReadingPolicy.PAUSE_KEYS[i],values[i],CursorReadingPolicy.MAX[i]);
        new SwipeDialogs.Builder(this).setTitle("Паузы в режиме «Курсор»").setView(panel).setPositiveButton("Готово",null).show();
    }
    void pauses(){
        LinearLayout panel=col();panel.setPadding(dp(14),dp(8),dp(14),0);
        addPauseSlider(panel,"После знаков пунктуации","pausePunctuationPercent",60,300);
        addPauseSlider(panel,"На длинных словах (12+ букв)","pauseLongPercent",50,300);
        addPauseSlider(panel,"В конце предложения","pauseSentencePercent",120,400);
        addPauseSlider(panel,"Между абзацами","pauseParagraphPercent",150,400);
        new SwipeDialogs.Builder(this).setTitle("Паузы в скорочтении")
            .setView(panel).setPositiveButton("Сохранить",(d,w)->draw())
            .setNegativeButton("Отмена",null).show();
    }
    void addPauseSlider(LinearLayout panel,String caption,String key,int fallback,int max){
        int initial=Math.max(0,Math.min(max,prefs.getInt(key,fallback)));
        TextView label=text(caption+": "+initial+"%",14,true);panel.addView(label);
        SeekBar slider=new SeekBar(this);slider.setMax(max);slider.setProgress(initial);panel.addView(slider);
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int n,boolean user){label.setText(caption+": "+n+"%");put(key,n);}            public void onStartTrackingTouch(SeekBar b){}public void onStopTrackingTouch(SeekBar b){}
        });
        NumericSettingInput.bind(label,slider,caption+", %",0,1,1);
        TextView desc=text("0% — пауза отключена.",12,false);desc.setPadding(0,0,0,dp(10));panel.addView(desc);
    }
    @Override public void onBackPressed(){BackNavigation.back(this);}
}
