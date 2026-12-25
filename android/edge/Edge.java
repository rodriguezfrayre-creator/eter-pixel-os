import android.app.KeyguardManager;
import android.content.Context;
import android.graphics.PixelFormat;
import android.hardware.display.DisplayManager;
import android.os.*;
import android.view.*;

/** Pixel API 29. One non-focusable strip, confined to the status bar.
 * The window belongs to this process, so Android removes it on exit. */
public final class Edge {
    private final WindowManager wm;
    private final KeyguardManager guard;
    private final View strip;
    private final WindowManager.LayoutParams lp;
    private final Handler main=new Handler(Looper.getMainLooper());
    private float startX,startY;
    private boolean ready;
    private final float density;
    private static final String PANEL="os.eter.home/.ShadeActivity";

    public static void main(String[] args) throws Exception {
        Looper.prepareMainLooper();
        Class<?> thread=Class.forName("android.app.ActivityThread");
        Object app=thread.getMethod("systemMain").invoke(null);
        new Edge((Context)thread.getMethod("getSystemContext").invoke(app));
        Looper.loop();
    }
    Edge(Context c){
        wm=c.getSystemService(WindowManager.class);
        guard=c.getSystemService(KeyguardManager.class);
        density=c.getResources().getDisplayMetrics().density;
        strip=new View(c);
        strip.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        // TYPE_STATUS_BAR_SUB_PANEL in Android Q. Android still owns the corners.
        lp=new WindowManager.LayoutParams(-1,Math.round(18*density),2017,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN|
            WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,PixelFormat.TRANSLUCENT);
        lp.gravity=Gravity.TOP|Gravity.CENTER_HORIZONTAL;
        lp.setTitle(".eter Edge");
        strip.setOnTouchListener(this::drag);
        c.getSystemService(DisplayManager.class).registerDisplayListener(new DisplayManager.DisplayListener(){
            public void onDisplayAdded(int id){}
            public void onDisplayRemoved(int id){}
            public void onDisplayChanged(int id){if(id==Display.DEFAULT_DISPLAY)update();}
        },main);
        update();
    }
    void update(){
        ready=false;
        boolean show=wm.getDefaultDisplay().getState()==Display.STATE_ON;
        if(show){
            android.graphics.Point area=new android.graphics.Point();
            wm.getDefaultDisplay().getRealSize(area);
            lp.width=area.x-Math.round(density*40);
            if(strip.getParent()==null)wm.addView(strip,lp);
            else wm.updateViewLayout(strip,lp);
        }else if(strip.getParent()!=null)wm.removeViewImmediate(strip);
    }
    boolean drag(View v, MotionEvent e){
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                startX=e.getRawX();startY=e.getRawY();ready=!guard.isKeyguardLocked();break;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:ready=false;break;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_MOVE:
                float dy=e.getRawY()-startY;
                if(ready&&dy>density*36&&dy>Math.abs(e.getRawX()-startX)&&!guard.isKeyguardLocked()){
                    ready=false;
                    try{
                        ProcessBuilder cmd=new ProcessBuilder("/system/bin/cmd","activity","start-activity",
                            "--user","0","-n",PANEL,"--activity-no-animation");
                        cmd.environment().remove("CLASSPATH");
                        cmd.inheritIO().start();
                    }catch(Exception ex){ex.printStackTrace();}
                }
        }
        return true;
    }
}
