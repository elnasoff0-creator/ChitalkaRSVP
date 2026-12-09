package ru.reader.rsvp;

/** Actual transaction and whole-line policy, pure JVM. */
public final class Test229 {
    static int checks;
    static void yes(boolean condition,String message){checks++;if(!condition)throw new AssertionError(message);}
    public static void main(String[] args){
        ReaderPositionController c=new ReaderPositionController();
        for(int i=0;i<1000;i++){
            long epoch=i*3L, now=i*2000L;
            long first=c.begin(epoch,now,500);
            yes(c.blocksDraw(epoch,now),"initial draw gated");
            yes(c.owns(epoch,first),"first owner");
            long second=c.begin(epoch,now+1,500);
            yes(!c.owns(epoch,first),"same epoch request superseded");
            yes(!c.finish(epoch,first),"obsolete callback cannot reveal");
            yes(c.blocksDraw(epoch,now+2),"new gate remains active");
            yes(!c.blocksDraw(epoch+1,now+2),"epoch invalidates prior gate");
            yes(!c.finish(epoch+1,second),"wrong epoch cannot finish");
            yes(c.finish(epoch,second),"current commit");
            yes(!c.blocksDraw(epoch,now+3),"committed draw allowed");
            long third=c.begin(epoch+1,now+4,500);c.cancel();
            yes(!c.owns(epoch+1,third),"manual cancellation");
            long fourth=c.begin(epoch+2,now+5,500);
            yes(c.blocksDraw(epoch+2,now+504),"bounded wait before deadline");
            yes(!c.blocksDraw(epoch+2,now+505),"deadline permits rendering");
            yes(c.finish(epoch+2,fourth),"timeout cleanup");
        }
        for(int h=1;h<=80;h++)for(int top=-80;top<=160;top++){
            int end=top+h;
            boolean expected=top>=10&&end<=100;
            yes(ReaderPositionController.fullyVisible(top,end,10,100)==expected,"full line, not centre");
        }
        yes(!ReaderPositionController.fullyVisible(20,20,0,100),"zero height");
        yes(!ReaderPositionController.fullyVisible(20,25,30,30),"empty viewport");
        System.out.println("PASS: "+checks+" navigation transaction and full-line geometry assertions (JVM)");
    }
}
