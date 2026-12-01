package ru.reader.rsvp;

import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.recyclerview.widget.RecyclerView;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.ItemTouchHelper;
import java.util.ArrayList;

/** Native drag handles, immediate visibility and a live themed preview. */
public final class SelectionMenuEditorActivity extends NavigationActivity {
    private ArrayList<SelectionMenuStore.Item> items;
    private LinearLayout preview;
    private TextView count;
    private RecyclerView list;
    private ItemTouchHelper helper;
    private MenuAdapter adapter;
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView text(String value,int sp){TextView t=new TextView(this);t.setText(value);t.setTextSize(sp);t.setTextColor(UiColorScheme.foreground(this));return t;}
    private LinearLayout column(){LinearLayout l=new LinearLayout(this);l.setOrientation(1);return l;}
    @Override public void onCreate(Bundle state){super.onCreate(state);items=SelectionMenuStore.load(this);
        LinearLayout root=column();root.setPadding(dp(12),dp(6),dp(12),dp(8));root.setBackgroundColor(UiColorScheme.neutral(this));setContentView(root);SafeSystemBars.matchBackground(this,UiColorScheme.neutral(this));
        AppToolbar.add(this,root,"Контекстное меню");
        Button back=new Button(this);back.setText("Назад");back.setOnClickListener(v->finish());root.addView(back);
        root.addView(text("Предварительный просмотр",16));
        LinearLayout sample=column();sample.setPadding(dp(9),dp(9),dp(9),dp(9));sample.setBackgroundColor(getSharedPreferences("reader",0).getInt("bg",0xfff3e7d5));root.addView(sample);
        sample.addView(text("Он внимательно посмотрел на загадочную карту.",15));
        HorizontalScrollView strip=new HorizontalScrollView(this);strip.setHorizontalScrollBarEnabled(false);preview=new LinearLayout(this);strip.addView(preview);sample.addView(strip);
        TextView selected=text("В этот момент он понял, что всё изменилось.",16);selected.setBackgroundColor(0x447fa7da);sample.addView(selected);
        count=text("",14);root.addView(count);root.addView(text("Удерживайте значок слева, чтобы изменить порядок.",13));
        list=new RecyclerView(this);list.setLayoutManager(new LinearLayoutManager(this));adapter=new MenuAdapter();list.setAdapter(adapter);root.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        helper=new ItemTouchHelper(new ItemTouchHelper.SimpleCallback(ItemTouchHelper.UP|ItemTouchHelper.DOWN,0){
            @Override public boolean isLongPressDragEnabled(){return false;}
            @Override public boolean onMove(RecyclerView rv,RecyclerView.ViewHolder a,RecyclerView.ViewHolder b){int from=a.getBindingAdapterPosition(),to=b.getBindingAdapterPosition();if(from<0||to<0)return false;items.add(to,items.remove(from));adapter.notifyItemMoved(from,to);persist();return true;}
            @Override public void onSwiped(RecyclerView.ViewHolder holder,int direction){}
        });helper.attachToRecyclerView(list);
        Button reset=new Button(this);reset.setText("Восстановить по умолчанию");reset.setOnClickListener(v->{items=SelectionMenuStore.decode("");adapter.notifyDataSetChanged();persist();});root.addView(reset);refreshPreview();
    }
    private void persist(){SelectionMenuStore.save(this,items);refreshPreview();}
    private ImageView image(int id){ImageView v=new ImageView(this);v.setImageResource(id);v.setColorFilter(UiColorScheme.foreground(this));v.setPadding(dp(10),dp(10),dp(10),dp(10));v.setScaleType(ImageView.ScaleType.CENTER_INSIDE);return v;}
    private void refreshPreview(){preview.removeAllViews();int n=0;for(SelectionMenuStore.Item item:items)if(item.enabled){ImageView icon=image(SelectionMenuStore.ICONS[item.id]);icon.setContentDescription(SelectionMenuStore.NAMES[item.id]);preview.addView(icon,new LinearLayout.LayoutParams(dp(45),dp(45)));n++;}count.setText("Включено "+n+" из "+items.size());preview.setVisibility(n==0?View.GONE:View.VISIBLE);}
    private final class Holder extends RecyclerView.ViewHolder {final TextView name,handle;final Switch toggle;final ImageView icon;
        Holder(LinearLayout row){super(row);handle=text("☰",24);handle.setGravity(Gravity.CENTER);handle.setContentDescription("Перетащить");row.addView(handle,new LinearLayout.LayoutParams(dp(44),dp(54)));icon=image(SelectionMenuStore.ICONS[0]);row.addView(icon,new LinearLayout.LayoutParams(dp(43),dp(43)));name=text("",16);row.addView(name,new LinearLayout.LayoutParams(0,-2,1));toggle=new Switch(SelectionMenuEditorActivity.this);row.addView(toggle);}
    }
    private final class MenuAdapter extends RecyclerView.Adapter<Holder>{
        @Override public Holder onCreateViewHolder(ViewGroup parent,int type){LinearLayout row=new LinearLayout(SelectionMenuEditorActivity.this);row.setGravity(Gravity.CENTER_VERTICAL);row.setLayoutParams(new RecyclerView.LayoutParams(-1,dp(60)));Holder h=new Holder(row);h.handle.setOnTouchListener((v,e)->{if(e.getActionMasked()==MotionEvent.ACTION_DOWN&&helper!=null){helper.startDrag(h);return true;}return false;});return h;}
        @Override public int getItemCount(){return items.size();}
        @Override public void onBindViewHolder(Holder h,int position){SelectionMenuStore.Item item=items.get(position);h.name.setText(SelectionMenuStore.NAMES[item.id]);h.icon.setImageResource(SelectionMenuStore.ICONS[item.id]);h.toggle.setContentDescription(SelectionMenuStore.NAMES[item.id]);h.toggle.setOnCheckedChangeListener(null);h.toggle.setChecked(item.enabled);h.toggle.setOnCheckedChangeListener((v,checked)->{item.enabled=checked;persist();});}
    }
}
