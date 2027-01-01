package ru.reader.rsvp;

import android.content.Context;
import android.app.Dialog;
import android.view.Window;
import android.view.WindowManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.TextView;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;

/** PopupMenu-compatible, runtime-palette surface. Native XML popup backgrounds cannot
 * follow a user-selected color; this window resolves background/foreground on every show.
 */
final class PalettePopupMenu extends PopupMenu {
    private final Context context;
    private final View anchor;
    private Menu delegated;
    private int nextAutoId=2000000;
    private AnchoredActionDialog surface;
    private OnDismissListener dismissListener;
    @Override public void setOnDismissListener(OnDismissListener listener){dismissListener=listener;}
    private boolean downloadIcons;
    PalettePopupMenu downloadIcons(){downloadIcons=true;return this;}
    private int actionIcon(String label){
        switch(label){
            case "Избранное": return R.drawable.ic_favorite;
            case "Читать позже": return R.drawable.ic_read_later;
            case "Главы и загрузка": case "Подробнее / главы": case "Управление главами": case "Тома и главы":
            case "Управление загрузками": case "Список файлов": case "Мета, файлы и обложка": return R.drawable.ic_downloads;
            case "Найти другие главы": return R.drawable.ic_search;
            case "Открыть / Продолжить": case "Слушать": return R.drawable.ic_play;
            case "Перенести готовые аудиоглавы едиными файлами в аудиотеку": return R.drawable.ic_download_action_folder_input;
            case "Подробнее": return R.drawable.ic_download_action_info;
            case "Копировать": return R.drawable.ic_reader_selection_copy;
            case "Продолжить перевод": return R.drawable.ic_translate;
            case "Продолжить полную подготовку": case "Продолжить / повторить ошибки":
            case "Продолжить загрузку": case "Продолжить загрузку манги": case "Продолжить": return R.drawable.ic_downloads;
            case "Пауза": case "Пауза загрузки манги": case "Пауза полной подготовки": case "Приостановить": return R.drawable.ic_pause;
            case "Читать HTML": case "Открыть перевод": case "Открыть оригинал": return R.drawable.ic_tts_document;
            case "Отменить очередь": case "Отменить очередь этой манги": case "Отменить передачу": return R.drawable.ic_reader_collection_close;
            case "Пересобрать единую книгу": return R.drawable.ic_log_refresh;
            case "Сохранение файла…": return R.drawable.ic_save_local;
            case "Добавить MP3 в библиотеку": return R.drawable.ic_audiotheque;
            case "Выбрать папку ранобэ": return R.drawable.ic_download_action_folder_tree;
            case "Перенести файлы в папку": return R.drawable.ic_download_action_folder_input;
            case "Удалить задание (сохранить перевод)": case "Удалить из библиотеки/аудиотеки": return R.drawable.ic_download_action_list_minus;
            case "Удалить задание и все переводы": case "Удалить скачанную книгу и задания": return R.drawable.ic_download_action_trash;
            case "Изменить": case "Переименовать": return R.drawable.ic_edit_name;
            case "В архив": return R.drawable.ic_download_archive;
            case "Путь к файлам": return R.drawable.ic_download_action_folder_tree;
            case "Открыть папку": case "Открыть файлы": return R.drawable.ic_folder_audio;
            case "Экспортировать CBZ главы": case "Перенести в папку": case "Перенести файлы": return R.drawable.ic_download_action_folder_input;
            case "Убрать из библиотеки": case "Убрать из списка": return R.drawable.ic_download_action_list_minus;
            case "Удалить": case "Удалить перевод": case "Удалить файл": case "Удалить полностью": case "Удалить скачанные файлы": return R.drawable.ic_download_action_trash;
            case "Изменить обложку": return R.drawable.ic_drawer_comic;
            case "В очередь / повторить": return R.drawable.ic_downloads;
            case "Открыть готовое": return R.drawable.ic_play;
            case "Переозвучить главу": return R.drawable.ic_log_refresh;
            case "Сохранить готовые MP3": case "Сохранить локально": return R.drawable.ic_save_local;
            case "Открыть оригинал в браузере": return R.drawable.ic_import_link;
            case "Wi-Fi облако": return R.drawable.ic_wifi_transfer;
            default:return 0;
        }
    }
    PalettePopupMenu(Context c,View anchor){super(c,anchor);this.context=c;this.anchor=anchor;}
    @Override public Menu getMenu(){
        if(delegated!=null)return delegated;
        final Menu original=super.getMenu();
        delegated=(Menu)Proxy.newProxyInstance(context.getClassLoader(),new Class<?>[]{Menu.class},
            (proxy,method,args)->{
                if("add".equals(method.getName())&&args!=null){
                    if(args.length==1){
                        CharSequence title=args[0] instanceof Integer?
                            context.getText((Integer)args[0]):(CharSequence)args[0];
                        return original.add(0,nextAutoId++,Menu.NONE,title);
                    }
                    if(args.length==4){
                        int group=(Integer)args[0],itemId=(Integer)args[1],order=(Integer)args[2];
                        CharSequence title=args[3] instanceof Integer?
                            context.getText((Integer)args[3]):(CharSequence)args[3];
                        return original.add(group,itemId==0?nextAutoId++:itemId,order,title);
                    }
                }
                try{return method.invoke(original,args);}
                catch(InvocationTargetException wrapped){throw wrapped.getTargetException();}
            });
        return delegated;
    }
    private int dp(float n){return (int)(context.getResources().getDisplayMetrics().density*n+.5f);}
    @Override public void show(){
        final Menu menu=super.getMenu();
        if(menu.size()==0||anchor.getWindowToken()==null)return;
        if(surface!=null)surface.dismiss();
        int bg=UiColorScheme.neutral(context),fg=UiColorScheme.foreground(context);
        int edge=UiColorScheme.blend(bg,fg,.16f);
        GradientDrawable rounded=new GradientDrawable();rounded.setColor(bg);
        rounded.setCornerRadius(dp(16));rounded.setStroke(dp(1),edge);
        LinearLayout actions=new LinearLayout(context);actions.setOrientation(LinearLayout.VERTICAL);
        int oldGroup=Integer.MIN_VALUE;
        for(int i=0;i<menu.size();i++){
            MenuItem item=menu.getItem(i);if(!item.isVisible())continue;
            if(oldGroup!=Integer.MIN_VALUE&&oldGroup!=item.getGroupId()){
                View divider=new View(context);divider.setBackgroundColor(edge);
                LinearLayout.LayoutParams line=new LinearLayout.LayoutParams(-1,dp(1));
                line.setMargins(dp(10),dp(5),dp(10),dp(5));actions.addView(divider,line);
            }
            oldGroup=item.getGroupId();
            TextView entry=new TextView(context);entry.setText(item.getTitle());entry.setTextColor(fg);
            if(downloadIcons||item.getIcon()!=null){int iconId=actionIcon(item.getTitle().toString());
                if(iconId!=0){android.graphics.drawable.Drawable icon=context.getDrawable(iconId).mutate();
                    int color=iconId==R.drawable.ic_download_action_trash?0xffba4840:iconId==R.drawable.ic_save_local?UiColorScheme.success(context):fg;
                    icon.setTint(color);icon.setBounds(0,0,dp(CompactActionMenu.ICON),dp(CompactActionMenu.ICON));entry.setCompoundDrawables(icon,null,null,null);entry.setCompoundDrawablePadding(dp(12));entry.setTextColor(color);}}
            entry.setTextSize(CompactActionMenu.TEXT);entry.setGravity(Gravity.CENTER_VERTICAL);
            entry.setPadding(dp(11),dp(7),dp(11),dp(7));
            entry.setMinHeight(dp(CompactActionMenu.ROW));entry.setEnabled(item.isEnabled());
            if(item.isChecked()){entry.setTypeface(Typeface.DEFAULT,Typeface.BOLD);entry.setTextColor(UiColorScheme.accent(context));entry.setText(item.getTitle()+"  ✓");}
            if(!item.isEnabled())entry.setAlpha(.42f);
            GradientDrawable hit=new GradientDrawable();
            hit.setColor(UiColorScheme.blend(bg,UiColorScheme.accent(context),.08f));
            hit.setCornerRadius(dp(10));
            android.graphics.drawable.StateListDrawable states=new android.graphics.drawable.StateListDrawable();
            states.addState(new int[]{android.R.attr.state_pressed},hit);
            states.addState(new int[]{},CompactActionMenu.background(context,UiColorScheme.blend(bg,fg,.045f),10));
            entry.setBackground(states);
            entry.setOnClickListener(v->{
                if(surface!=null)surface.closeThen(()->menu.performIdentifierAction(item.getItemId(),0));
            });
            LinearLayout.LayoutParams rowLp=new LinearLayout.LayoutParams(-1,-2);rowLp.bottomMargin=dp(CompactActionMenu.GAP);actions.addView(entry,rowLp);
        }
        SheetDragLayout card=new SheetDragLayout(context);card.setBackground(rounded);card.setPadding(dp(8),dp(7),dp(8),dp(8));
        View handle=new View(context);handle.setBackground(CompactActionMenu.background(context,edge,4));LinearLayout.LayoutParams hp=new LinearLayout.LayoutParams(dp(34),dp(4));hp.gravity=Gravity.CENTER_HORIZONTAL;hp.bottomMargin=dp(6);card.addView(handle,hp);
        ScrollView scroll=CompactActionMenu.scroll(context,actions);card.addView(scroll,new LinearLayout.LayoutParams(-1,0));
        AnchoredActionDialog dialog=new AnchoredActionDialog(context,anchor,card,scroll,actions);surface=dialog;handle.setOnClickListener(v->dialog.dismiss());
        dialog.setOnDismissListener(d->{if(surface==dialog)surface=null;if(dismissListener!=null)dismissListener.onDismiss(this);});dialog.show();
    }
    @Override public void dismiss(){if(surface!=null){surface.dismiss();surface=null;}else super.dismiss();}
}
