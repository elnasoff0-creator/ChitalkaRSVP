"""Compile the actual alignment and resume-card handlers against narrow JVM doubles.
Not an Android instrumentation test: simulated layout commits between frames.
"""
from pathlib import Path
import subprocess, tempfile
root=Path(__file__).resolve().parents[1]; j=root/'app/src/main/java/ru/reader/rsvp'
r=(j/'ReaderActivity.java').read_text(); m=(j/'MainActivity.java').read_text()
align='    private void alignPosition('+r.split('    private void alignPosition(',1)[1].split('    /** Shared frame controller',1)[0]
hold='    private void bindResumeHold('+m.split('    private void bindResumeHold(',1)[1].split('    /** All three resume cards',1)[0]
code='''package ru.reader.rsvp;
import java.util.*;
public class Navigation229 {
 static int checks;
 static void yes(boolean condition,String name){checks++;if(!condition)throw new AssertionError(name);}
 static class SystemClock {static long now;static long uptimeMillis(){return now;}}
 static class ReaderDiagnosticLog {static boolean enabled(){return false;}static void event(String a,String b){}}
 static class RecyclerView {static class ViewHolder {View itemView=new View();}}
 static class ChunkAdapter {static class Holder extends RecyclerView.ViewHolder {}}
 static class View {int top;int getTop(){return top;}interface OnClickListener{void onClick(View v);}interface OnLongClickListener{boolean onLongClick(View v);}OnLongClickListener hold;void setOnLongClickListener(OnLongClickListener h){hold=h;}}
 static class MenuEditPrefs {static boolean enabled;static boolean longPress(Navigation229 c){return enabled;}}
 static class WordMap {int clamp(int x){return Math.max(0,Math.min(x,99));}}
 static class Chunks {int chunkForWord(int w){return w/10;}Chunk get(int n){return new Chunk(n*10);}}
 static class Chunk {int startWord;Chunk(int w){startWord=w;}}
 final ReaderPositionController positionController=new ReaderPositionController();
 final WordMap map=new WordMap();final Chunks chunks=new Chunks();final Map<Integer,Object> imagesBeforeChunk=new HashMap<>();
 ReaderPageList textList=new ReaderPageList();final LayoutManager layoutManager=new LayoutManager();
 long viewportNavigationEpoch=4;boolean userScrolling,viewPages=true,translationOpening,homeEditing;Object liveTranslation;int finished,committedWord,scrolls,edits,menus;
 boolean isFinishing(){return false;}boolean isDestroyed(){return false;}int dp(int n){return n;}int readerOffset(int n){return n-88;}int defaultPositionAnchor(){return 88;}
 class ReaderPageList {int row=1,pendingRow=-1,pendingTop;boolean requested,unavailable;ChunkAdapter.Holder holder=new ChunkAdapter.Holder();ArrayList<Runnable> queued=new ArrayList<>();ReaderPageList(){holder.itemView.top=88;}
   int getHeight(){return 600;}int getPaddingTop(){return 88;}int getPaddingBottom(){return 96;}int pageBottom(){return 504;}boolean isComputingLayout(){return false;}boolean isLayoutRequested(){return requested;}boolean canScrollVertically(int direction){return true;}
   RecyclerView.ViewHolder findViewHolderForAdapterPosition(int p){return !unavailable&&row==p?holder:null;}
   void postOnAnimation(Runnable f){queued.add(f);}
   void frame(){if(requested&&!unavailable){row=pendingRow;holder.itemView.top=pendingTop;}requested=false;ArrayList<Runnable> old=new ArrayList<>(queued);queued.clear();SystemClock.now+=16;for(Runnable f:old)f.run();}
 }
 class LayoutManager {void scrollToPositionWithOffset(int row,int offset){scrolls++;textList.pendingRow=row;textList.pendingTop=88+offset;textList.requested=true;}}
 int[] wordLineBounds(int word){if(textList.unavailable||textList.row!=chunks.chunkForWord(word)+1)return null;int top=textList.holder.itemView.top+12+(word%10/2)*20+(imagesBeforeChunk.containsKey(chunks.chunkForWord(word))?180:0);return new int[]{top,top+20};}
 void finishPosition(long epoch,long token){if(epoch==viewportNavigationEpoch&&positionController.finish(epoch,token))finished++;}
 void enterHomeEditing(){edits++;homeEditing=true;}
 void start(int word,int anchor,boolean leading){long token=positionController.begin(viewportNavigationEpoch,SystemClock.now,500);alignPosition(word,viewportNavigationEpoch,token,0,anchor,leading,true);}
 void drain(){for(int i=0;i<20&&!textList.queued.isEmpty();i++)textList.frame();}
'''+align+hold+'''
 public static void main(String[] args){
  Navigation229 a=new Navigation229();a.imagesBeforeChunk.put(6,new Object());a.start(67,Integer.MIN_VALUE,false);
  yes(a.positionController.blocksDraw(a.viewportNavigationEpoch,SystemClock.now),"unmeasured row is gated");a.drain();
  yes(a.wordLineBounds(67)[0]==88&&a.finished==1,"exact later word after an illustration");
  yes(!a.positionController.blocksDraw(a.viewportNavigationEpoch,SystemClock.now),"reveal after commit");
  a.start(20,Integer.MIN_VALUE,false);a.start(93,Integer.MIN_VALUE,false);a.drain();
  yes(a.wordLineBounds(93)[0]==88&&a.finished==2,"latest same-epoch target wins");
  a.start(60,88,true);a.drain();yes(a.textList.holder.itemView.top==88&&a.wordLineBounds(60)[0]>88,"chapter retains leading illustration");
  a.start(61,Integer.MIN_VALUE,false);a.drain();yes(a.wordLineBounds(61)[0]==88,"word does not land above illustration");
  a.start(62,173,false);a.drain();yes(a.wordLineBounds(62)[0]==173,"preserved screen Y on reindex");
  int before=a.finished;a.start(20,Integer.MIN_VALUE,false);a.viewportNavigationEpoch++;a.drain();yes(a.finished==before,"obsolete epoch cannot finish");
  a=new Navigation229();a.textList.unavailable=true;a.start(99,Integer.MIN_VALUE,false);a.drain();yes(a.finished==1&&!a.positionController.blocksDraw(a.viewportNavigationEpoch,SystemClock.now),"unavailable row eventually reveals");
  for(int kind=0;kind<3;kind++){a=new Navigation229();View card=new View();final Navigation229 target=a;a.bindResumeHold(card,v->target.menus++);
    MenuEditPrefs.enabled=false;yes(card.hold.onLongClick(card)&&a.menus==1&&a.edits==0,"disabled routes to existing menu");
    MenuEditPrefs.enabled=true;yes(card.hold.onLongClick(card)&&a.menus==1&&a.edits==1,"enabled routes to home edit");
    yes(card.hold.onLongClick(card)&&a.menus==1&&a.edits==1,"already editing consumes hold");
  }
  System.out.println("PASS: "+checks+" actual alignment and card-handler assertions with JVM layout doubles");
 }
}
'''
with tempfile.TemporaryDirectory() as t:
 t=Path(t); f=t/'Navigation229.java';f.write_text(code,encoding='utf-8')
 subprocess.run(['javac','-encoding','UTF-8','-d',str(t),str(j/'ReaderPositionController.java'),str(f)],check=True)
 subprocess.run(['java','-cp',str(t),'ru.reader.rsvp.Navigation229'],check=True)
