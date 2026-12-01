#!/usr/bin/env python3
"""Compile actual store against in-memory Android preference doubles and exercise life/fishing."""
from pathlib import Path
import tempfile,subprocess
root=Path(__file__).resolve().parents[1]; src=root/'app/src/main/java/ru/reader/rsvp'
files={
'ru/reader/rsvp/ReaderDiagnosticLog.java':'package ru.reader.rsvp; class ReaderDiagnosticLog {static boolean enabled;static void setEnabled(boolean v){enabled=v;}}',
'android/content/Context.java':'''package android.content; public class Context {public static final int MODE_PRIVATE=0;private final SharedPreferences p=new SharedPreferences();public Context getApplicationContext(){return this;}public SharedPreferences getSharedPreferences(String k,int m){return p;}}''',
'android/content/SharedPreferences.java':'''package android.content; import java.util.*; public class SharedPreferences {private final Map<String,Object> m=new HashMap<>();public boolean contains(String k){return m.containsKey(k);}public Map<String,?> getAll(){return new HashMap<>(m);}public boolean getBoolean(String k,boolean d){return (Boolean)m.getOrDefault(k,d);}public int getInt(String k,int d){return (Integer)m.getOrDefault(k,d);}public long getLong(String k,long d){return (Long)m.getOrDefault(k,d);}public String getString(String k,String d){return (String)m.getOrDefault(k,d);}public Set<String> getStringSet(String k,Set<String>d){return (Set<String>)m.getOrDefault(k,d);}public Editor edit(){return new Editor();}public class Editor {private final Map<String,Object> u=new HashMap<>();public Editor putBoolean(String k,boolean v){u.put(k,v);return this;}public Editor putInt(String k,int v){u.put(k,v);return this;}public Editor putLong(String k,long v){u.put(k,v);return this;}public Editor putString(String k,String v){u.put(k,v);return this;}public Editor putStringSet(String k,Set<String>v){u.put(k,new HashSet<>(v));return this;}public Editor remove(String k){u.put(k,null);return this;}public boolean commit(){u.forEach((k,v)->{if(v==null)m.remove(k);else m.put(k,v);});return true;}public void apply(){commit();}}}''',
'org/json/JSONArray.java':'''package org.json; import java.util.*;public class JSONArray {private final List<String> a=new ArrayList<>();public JSONArray(){} public JSONArray(String s){} public int length(){return a.size();}public String optString(int i){return a.get(i);}public JSONArray put(String s){a.add(s);return this;}public String toString(){return "[]";}}''',
'ru/reader/rsvp/ChteicoNotifications.java':'''package ru.reader.rsvp;import android.content.Context;public class ChteicoNotifications{public static void schedule(Context c){}public static void cancelHunger(Context c){}}''',
'ru/reader/rsvp/TestLife196.java':'''package ru.reader.rsvp;import android.content.*;public class TestLife196{
static void eq(boolean b,String s){if(!b)throw new AssertionError(s);}
public static void main(String[] args){long now=System.currentTimeMillis(),h=ChteicoLifeCycle.HOUR,d=ChteicoLifeCycle.DAY,m=ChteicoLifeCycle.MONTH;
for(int i=0;i<4;i++){long[] ages={0,6*h,12*h,24*h};eq(ChteicoLifeCycle.mood(now,now-ages[i]).ordinal()==i,"mood "+i);}
eq(ChteicoLifeCycle.mood(now,now-6*h+1)==ChteicoLifeCycle.Mood.EXCELLENT,"6h boundary");eq(!ChteicoLifeCycle.dies(now,now-m,now-m+1),"both conditions");eq(ChteicoLifeCycle.dies(now,now-m,now-m),"30d inclusive");eq(ChteicoLifeCycle.reminderInterval(now,now-d+1)==0,"no early hunger");eq(ChteicoLifeCycle.reminderInterval(now,now-d)==d,"one per day");eq(ChteicoLifeCycle.reminderInterval(now,now-3*d)==12*h,"increased frequency");
Context c=new Context();SharedPreferences p=ChteicoStore.prefs(c);p.edit().putBoolean("enabled",true).putInt("stage",ChteicoStore.READER).putString("custom_name","Pet").putInt("fishing_gold",100).putInt("fishing_xp",20).putLong("food_words",250).putLong("pet_food_xp",400).putLong("seconds_classic",500).apply();
ChteicoStore.checkLife(c,false);eq(!ChteicoStore.dead(c)&&ChteicoStore.mood(c)==ChteicoLifeCycle.Mood.EXCELLENT,"migration");eq(ChteicoStore.feed(c)==1&&p.getInt("feeding_count",0)==1,"feeding");
p.edit().putLong("last_fed_at",now-m-1000).putLong("last_app_visit_at",now-m-1000).apply();ChteicoStore.checkLife(c,true);eq(ChteicoStore.dead(c)&&ChteicoStore.fishingChoicePending(c),"death before visit");eq(ChteicoStore.petName(c).equals("Pet"),"name preserved");
ChteicoStore.recordWords(c,250);ChteicoStore.tickAudio(c,"a",60);ChteicoStore.recordFishingCatch(c,100,10,5,0);eq(ChteicoStore.foodPages(c)==0&&ChteicoStore.foodMinutes(c)==0&&ChteicoStore.fishingGold(c)==105,"dead pet fishing independent");eq(ChteicoStore.feed(c)==0,"dead feeding blocked");
p.edit().putInt("finished_books_count",10).putInt("finished_audio_count",4).putInt("best_streak",30).putInt("fishing_comic_unique_pages",7).putLong("words_advanced",1200).apply();
ChteicoStore.resetPet(c);eq(ChteicoStore.stage(c)==ChteicoStore.EGG&&ChteicoStore.fishingChoicePending(c)&&ChteicoStore.fishingGold(c)==105&&p.getLong("seconds_classic",0)==500,"farewell preserves game and reading");eq(p.getInt("finished_books_count",0)==10&&p.getInt("finished_audio_count",0)==4&&p.getInt("best_streak",0)==30&&p.getLong("words_advanced",0)==1200&&ChteicoStore.comicPages(c)==7,"farewell preserves lifetime counters and rewards");
eq(ChteicoStore.resolveFishingChoice(c,false)&&ChteicoStore.fishingGold(c)==105&&!ChteicoStore.fishingChoicePending(c),"continue preserves");p.edit().putInt("fishing_comic_unique_pages",7).putInt("finished_books_count",10).putInt("finished_audio_count",4).putInt("best_streak",30).apply();eq(ChteicoStore.comicPages(c)==7,"legacy comic count");ChteicoStore.recordComicPage(c,"manga",0,0);eq(ChteicoStore.comicPages(c)==8,"new comic count");p.edit().putBoolean("fishing_death_choice_pending",true).putBoolean("fishing_rod_owned_2",true).putBoolean("fishing_page_test",true).apply();eq(ChteicoStore.resolveFishingChoice(c,true)&&ChteicoStore.fishingGold(c)==0&&ChteicoStore.fishingBait(c)==10&&!p.contains("fishing_page_test")&&!ChteicoStore.hasFishingRod(c,2),"reset fishing only");eq(p.getLong("seconds_classic",0)==500&&p.getInt("finished_books_count",0)==10&&p.getInt("finished_audio_count",0)==4&&p.getInt("best_streak",0)==30,"reading and awards preserved");eq(ChteicoStore.comicPages(c)==8&&p.getBoolean("reading_page_test",false),"legacy comic migration");ChteicoStore.recordComicPage(c,"manga",0,0);eq(ChteicoStore.comicPages(c)==8,"replay does not increment lifetime pages");ChteicoStore.recordComicPage(c,"manga",0,1);eq(ChteicoStore.comicPages(c)==9,"new page after game reset");eq(p.getLong("daily_stats_since",0)>0,"daily stats initialized");eq(!ChteicoStore.resolveFishingChoice(c,true),"choice cannot be repeated without death");
p.edit().putLong("last_fed_at",now-m-1000).putLong("last_app_visit_at",now-m-1000).apply();ChteicoStore.checkLife(c,true);eq(!ChteicoStore.dead(c),"egg immortal");
ChteicoStore.setEnabled(c,false);eq(ChteicoStore.useFishingBait(c),"disabled fishing");
Context c2=new Context();SharedPreferences p2=ChteicoStore.prefs(c2);p2.edit().putBoolean("enabled",true).putInt("stage",ChteicoStore.CHICK).putLong("pet_created_at",now-10*h).putLong("last_fed_at",now-10*h).putLong("last_app_visit_at",now).apply();ChteicoStore.setEnabled(c2,false);p2.edit().putLong("life_paused_at",now-40*d).putLong("last_fed_at",now-40*d-10*h).putLong("last_app_visit_at",now-40*d).apply();ChteicoStore.setEnabled(c2,true);eq(!ChteicoStore.dead(c2)&&ChteicoStore.mood(c2)==ChteicoLifeCycle.Mood.GOOD,"paused lifecycle");p2.edit().putBoolean("auto_feed",true).putLong("last_fed_at",now-d-1000).putLong("food_words",500).apply();eq(ChteicoStore.tryAutoFeed(c2)==2,"automatic feeding");eq(ChteicoStore.foodPages(c2)==0&&ChteicoStore.mood(c2)==ChteicoLifeCycle.Mood.EXCELLENT,"auto feed updates mood and resources");eq(ChteicoStore.tryAutoFeed(c2)==0&&ChteicoStore.consumeAutoFeedNotice(c2)==2&&ChteicoStore.consumeAutoFeedNotice(c2)==0,"no duplicate XP");p2.edit().putLong("last_fed_at",now-d-1000).apply();ChteicoStore.recordWords(c2,249);eq(ChteicoStore.mood(c2)==ChteicoLifeCycle.Mood.SAD,"no food yet");ChteicoStore.recordWords(c2,1);eq(ChteicoStore.mood(c2)==ChteicoLifeCycle.Mood.EXCELLENT&&ChteicoStore.consumeAutoFeedNotice(c2)==1,"feed when first resource is earned");System.out.println("PASS: actual store migration, mood boundaries, death, feeding guard, farewell and independent fishing choices");
// A developer grave preview changes exactly one presentation key, not the pet state.
Context c3=new Context();SharedPreferences p3=ChteicoStore.prefs(c3);
p3.edit().putBoolean("enabled",true).putInt("stage",ChteicoStore.READER).putInt("branch",ChteicoStore.AUDIO).putString("custom_name","PreviewPet").putInt("egg_units",8).putLong("pet_food_xp",420).putLong("food_words",500).putLong("food_seconds",120).putInt("fishing_gold",100).putInt("fishing_xp",20).putInt("finished_books_count",10).putLong("last_fed_at",now).putLong("last_app_visit_at",now).putLong("pet_created_at",now-h).putLong("pet_hatched_at",now-h).apply();
java.util.Map<String,?> locked=p3.getAll();ChteicoStore.setDeveloperDeathPreview(c3,true);eq(p3.getAll().equals(locked),"locked preview ignored");
ChteicoStore.unlockDeveloper(c3);eq(ReaderDiagnosticLog.enabled,"developer activates logging");java.util.Map<String,?> before=p3.getAll();
ChteicoStore.setDeveloperState(c3,ChteicoStore.DEAD,ChteicoStore.CLASSIC);
eq(ChteicoStore.developerDeathPreview(c3)&&ChteicoStore.visualStage(c3)==ChteicoStore.DEAD,"grave visual stage");
eq(ChteicoStore.stage(c3)==ChteicoStore.READER&&!ChteicoStore.dead(c3)&&!ChteicoStore.fishingChoicePending(c3)&&ChteicoStore.branch(c3)==ChteicoStore.AUDIO,"actual state unchanged");
java.util.Map<String,Object> during=new java.util.HashMap<>(p3.getAll());during.remove("dev_death_preview");eq(during.equals(before),"all existing preferences preserved on entry");
ChteicoStore.setDeveloperState(c3,ChteicoStore.EGG,ChteicoStore.SPEED);eq(p3.getAll().equals(before)&&ChteicoStore.visualStage(c3)==ChteicoStore.READER,"leaving preview restores original state without applying another stage");
ChteicoStore.setDeveloperDeathPreview(c3,true);eq(ChteicoStore.feed(c3)>0,"feeding still works during preview");
eq(!ChteicoStore.dead(c3)&&!ChteicoStore.fishingChoicePending(c3),"no simulated death");
ChteicoStore.toggleDeveloper(c3);eq(!ReaderDiagnosticLog.enabled,"developer disables logging");eq(!ChteicoStore.developerDeathPreview(c3)&&!p3.contains("dev_death_preview")&&ChteicoStore.visualStage(c3)==ChteicoStore.stage(c3),"developer off clears preview");
ChteicoStore.unlockDeveloper(c3);ChteicoStore.setDeveloperDeathPreview(c3,true);
p3.edit().putLong("last_fed_at",now-m-1000).putLong("last_app_visit_at",now-m-1000).apply();ChteicoStore.checkLife(c3,true);
eq(ChteicoStore.dead(c3)&&ChteicoStore.fishingChoicePending(c3)&&!ChteicoStore.developerDeathPreview(c3),"real death still works");
ChteicoStore.resetPet(c3);eq(!p3.contains("dev_death_preview")&&ChteicoStore.visualStage(c3)==ChteicoStore.EGG,"real reset clears preview");
Context c4=new Context();ChteicoStore.setDeveloperAlwaysShimmer(c4,true);eq(!ChteicoStore.developerAlwaysShimmer(c4),"locked shimmer ignored");
ChteicoStore.unlockDeveloper(c4);eq(!ChteicoStore.developerAlwaysShimmer(c4),"default normal chances");ChteicoStore.setDeveloperAlwaysShimmer(c4,true);eq(ChteicoStore.developerAlwaysShimmer(c4),"opt-in persists");ChteicoStore.setDeveloperAlwaysShimmer(c4,false);eq(!ChteicoStore.developerAlwaysShimmer(c4),"disable override");ChteicoStore.setDeveloperAlwaysShimmer(c4,true);ChteicoStore.toggleDeveloper(c4);eq(!ChteicoStore.developerAlwaysShimmer(c4),"developer locked");ChteicoStore.unlockDeveloper(c4);eq(!ChteicoStore.developerAlwaysShimmer(c4),"unlock does not force shimmer");System.out.println("PASS: independently gated developer shimmer toggle");
System.out.println("PASS: developer grave preview preserves all existing keys, restores true stage, allows feeding, clears on disable/reset, real death unchanged");}}
'''}
with tempfile.TemporaryDirectory() as tmp:
 t=Path(tmp)
 for name,body in files.items():
  p=t/name;p.parent.mkdir(parents=True,exist_ok=True);p.write_text(body)
 subprocess.run(['javac','-encoding','UTF-8','-d',str(t),*[str(t/n) for n in files],*[str(src/n) for n in ['ChteicoLifeCycle.java','ChteicoStore.java','ChteicoPhrases.java']]],check=True)
 subprocess.run(['java','-cp',str(t),'ru.reader.rsvp.TestLife196'],check=True)
activity=(src/'ChteicoActivity.java').read_text(); main=(src/'MainActivity.java').read_text(); emotions=(src/'ChteicoEmotions.java').read_text()
assert activity.index('hero.addView(food')<activity.index('progressBar=new ProgressBar',activity.index('hero.addView(food'))
assert 'setNegativeButton("Продолжить"' in activity and 'setPositiveButton("Начать заново"' in activity
assert 'if(ChteicoStore.dead(this))' in main and 'FACES[ChteicoStore.mood(c).ordinal()]' in emotions
print('PASS: UI source wiring (not Android rendering)')

# Visual override belongs only to the settings selector and sprite renderer, not lifecycle screens.
settings=(src/'SettingsActivity.java').read_text();pet_view=(src/'ChteicoPetView.java').read_text()
assert '"Чтейцо","Чтенчик","Чтенец","Чтун","Погиб"' in settings
assert 'ChteicoStore.setDeveloperDeathPreview(SettingsActivity.this,true)' in settings
assert 'ChteicoStore.setDeveloperDeathPreview(SettingsActivity.this,false)' in settings
assert 'stageSpinner.setSelection(selectedStage[0],false)' in settings
assert 'ChteicoStore.visualStage(getContext())' in pet_view
assert 'stage==ChteicoStore.DEAD){clearColorFilter();setImageResource(R.drawable.ic_chteico_grave);return;}' in pet_view
assert 'registerOnSharedPreferenceChangeListener(previewListener)' in pet_view
assert 'unregisterOnSharedPreferenceChangeListener(previewListener)' in pet_view
assert 'visualStage(' not in activity and 'visualStage(' not in main
print('PASS: developer preview selector, grave drawable, live refresh, lifecycle UI still uses real stage (structural)')
