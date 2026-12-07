package ru.reader.rsvp;
import android.app.Dialog;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;

/** Intercepts a directional drag over the actual dialog window, including native title/buttons.
 * Delegate receives CANCEL before drag takeover; scrolling and input widgets retain ownership. */
final class DialogSwipeRouter {
    private final Dialog dialog;private final boolean top;private final View decor;private final float density;
    private float x,y,movement;private long started;private boolean tracking,dragging,blocked;
    private DialogSwipeRouter(Dialog d,boolean top){dialog=d;this.top=top;decor=d.getWindow().getDecorView();density=decor.getResources().getDisplayMetrics().density;}
    static void install(Dialog d,boolean top){
        Window w=d.getWindow();if(w==null)return;Window.Callback original=w.getCallback();if(original==null)return;
        DialogSwipeRouter router=new DialogSwipeRouter(d,top);
        Window.Callback proxy=(Window.Callback)Proxy.newProxyInstance(DialogSwipeRouter.class.getClassLoader(),new Class<?>[]{Window.Callback.class},(p,m,args)->{
            if(m.getName().equals("dispatchTouchEvent")&&args!=null&&args.length==1)return router.dispatch(original,(MotionEvent)args[0]);
            try{return m.invoke(original,args);}catch(InvocationTargetException e){throw e.getCause();}
        });
        w.setCallback(proxy);
    }
    private boolean dispatch(Window.Callback original,MotionEvent e){
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                x=e.getRawX();y=e.getRawY();movement=0;started=android.os.SystemClock.uptimeMillis();tracking=true;dragging=false;
                blocked=SheetDragLayout.scrollableUnderFinger(decor,top?1:-1,x,y,true);
                return original.dispatchTouchEvent(e);
            case MotionEvent.ACTION_POINTER_DOWN:
                tracking=false;if(dragging){settle(false);dragging=false;return true;}return original.dispatchTouchEvent(e);
            case MotionEvent.ACTION_MOVE:
                float dy=e.getRawY()-y,dx=e.getRawX()-x;
                if(!dragging&&tracking&&!blocked&&e.getPointerCount()==1&&(top?dy<0:dy>0)&&Math.abs(dy)>24*density&&Math.abs(dy)>1.35f*Math.abs(dx)){
                    MotionEvent cancel=MotionEvent.obtain(e);cancel.setAction(MotionEvent.ACTION_CANCEL);try{original.dispatchTouchEvent(cancel);}finally{cancel.recycle();}dragging=true;
                }
                if(dragging){movement=top?Math.min(0,dy):Math.max(0,dy);decor.animate().cancel();decor.setTranslationY(movement);return true;}
                return original.dispatchTouchEvent(e);
            case MotionEvent.ACTION_UP:
                tracking=false;if(!dragging)return original.dispatchTouchEvent(e);dragging=false;
                float distance=Math.abs(movement),velocity=distance*1000f/Math.max(1,android.os.SystemClock.uptimeMillis()-started);
                settle(distance>Math.max(68*density,decor.getHeight()*.28f)||velocity>700*density);return true;
            case MotionEvent.ACTION_CANCEL:
                tracking=false;if(dragging){dragging=false;settle(false);return true;}return original.dispatchTouchEvent(e);
            default:return dragging||original.dispatchTouchEvent(e);
        }
    }
    private void settle(boolean dismiss){if(!dialog.isShowing())return;decor.animate().cancel();if(dismiss)decor.animate().translationY((top?-1:1)*Math.max(decor.getHeight(),200*density)).setDuration(155).withEndAction(()->{if(dialog.isShowing())dialog.dismiss();}).start();else decor.animate().translationY(0).setDuration(170).start();}
}
