package ru.reader.rsvp;

import android.app.Activity;
import android.graphics.Color;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;

import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

/**
 * Edge-to-edge background that continues behind BOTH Android system bars.
 * The content receives safe insets; the background never receives them.
 */
public final class SafeSystemBars {
    private SafeSystemBars() {}

    public static void matchBackground(Activity activity, int color) {
        Window window = activity.getWindow();
        View decor = window.getDecorView();
        View content = activity.findViewById(android.R.id.content);
        // Paint the entire window, including the inset strips outside the activity root.
        decor.setBackgroundColor(color);
        if (content != null) content.setBackgroundColor(color);
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
        window.setStatusBarColor(Color.TRANSPARENT);
        window.setNavigationBarColor(Color.TRANSPARENT);
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            window.setStatusBarContrastEnforced(false);
            window.setNavigationBarContrastEnforced(false);
        }
        final boolean darkIcons = (Color.red(color) * 299L + Color.green(color) * 587L
                + Color.blue(color) * 114L) >= 150000;
        WindowInsetsControllerCompat controller = WindowCompat.getInsetsController(window, decor);
        controller.setAppearanceLightStatusBars(darkIcons);
        controller.setAppearanceLightNavigationBars(darkIcons);
    }

    private static final class InsetsState {
        final int left,top,right,bottom;
        boolean reader,immersive;
        InsetsState(View view){left=view.getPaddingLeft();top=view.getPaddingTop();right=view.getPaddingRight();bottom=view.getPaddingBottom();}
        void apply(View view,WindowInsetsCompat insets){
            int mask=immersive?WindowInsetsCompat.Type.displayCutout():WindowInsetsCompat.Type.systemBars()|WindowInsetsCompat.Type.displayCutout();
            androidx.core.graphics.Insets safe=reader?insets.getInsetsIgnoringVisibility(mask):insets.getInsets(mask);
            int l=left+safe.left,t=top+safe.top,r=right+safe.right,b=bottom+safe.bottom;
            if(view.getPaddingLeft()!=l||view.getPaddingTop()!=t||view.getPaddingRight()!=r||view.getPaddingBottom()!=b)view.setPadding(l,t,r,b);
        }
    }
    /** Reader geometry uses cutout-only insets in immersive mode, even while the
     * OS temporarily reveals its bars. Background screens can show bars without reflow. */
    static void readerFullscreen(Activity activity,boolean immersive,boolean foreground){
        View content=activity.findViewById(android.R.id.content);
        if(content==null)return;
        if(!(content.getTag(R.id.safe_system_bars_state) instanceof InsetsState))install(activity);
        Object stored=content.getTag(R.id.safe_system_bars_state);
        if(stored instanceof InsetsState){
            InsetsState state=(InsetsState)stored;state.reader=true;state.immersive=immersive;
            WindowInsetsCompat insets=ViewCompat.getRootWindowInsets(content);
            if(insets!=null)state.apply(content,insets);
            ViewCompat.requestApplyInsets(content);
        }
        WindowInsetsControllerCompat controller=WindowCompat.getInsetsController(activity.getWindow(),activity.getWindow().getDecorView());
        if(immersive&&foreground){
            controller.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            controller.hide(WindowInsetsCompat.Type.systemBars());
        }else{
            controller.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_DEFAULT);
            controller.show(WindowInsetsCompat.Type.systemBars());
        }
    }
    /** Called once, after an Activity has attached its content view. */
    public static void install(Activity activity) {
        Window window = activity.getWindow();
        WindowCompat.setDecorFitsSystemWindows(window, false);
        View content = activity.findViewById(android.R.id.content);
        if (content == null) return;
        // ReaderActivity and ComicReaderActivity also invoke install explicitly.
        // Never capture already inset-adjusted padding as the new base padding.
        if (Boolean.TRUE.equals(content.getTag(R.id.safe_system_bars_installed))) {
            matchBackground(activity, activity.getSharedPreferences("reader", 0)
                .getInt("bg", 0xfff3e7d5));
            return;
        }
        content.setTag(R.id.safe_system_bars_installed, Boolean.TRUE);
        final InsetsState state=new InsetsState(content);
        content.setTag(R.id.safe_system_bars_state,state);
        ViewCompat.setOnApplyWindowInsetsListener(content, (view, insets) -> {
            state.apply(view,insets);
            return insets;
        });
        matchBackground(activity, activity.getSharedPreferences("reader", 0)
                .getInt("bg", 0xfff3e7d5));
        ViewCompat.requestApplyInsets(content);
    }
}
