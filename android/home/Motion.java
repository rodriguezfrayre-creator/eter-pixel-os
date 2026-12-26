package os.eter.home;

import android.animation.ValueAnimator;
import android.view.*;
import android.view.animation.PathInterpolator;

/** Durations are in Android animation time. The user's duration scale still applies. */
final class Motion {
    static final PathInterpolator EASE=new PathInterpolator(.22f,.04f,.18f,1);
    static final PathInterpolator OUT=new PathInterpolator(.38f,0,.82f,.64f);
    static final int TURN=360, OPEN=410, CLOSE=260;

    static ViewPropertyAnimator to(View v,int ms){
        return v.animate().setDuration(ms).setInterpolator(EASE);
    }
    static void enter(View v,float dy,int duration){
        v.setTranslationY(dy);v.setAlpha(0);
        to(v,duration).translationY(0).alpha(1).start();
    }
    // Keep outgoing content alive for the fade, outside the touch and accessibility trees.
    static void leave(ViewGroup host,View v,float dx,float dy,int duration){
        if(v.getHeight()==0)return;
        v.animate().cancel();
        if(v.getParent() instanceof ViewGroup)((ViewGroup)v.getParent()).removeView(v);
        host.getOverlay().add(v);
        to(v,duration).translationXBy(dx).translationYBy(dy).alpha(0)
            .withEndAction(()->host.getOverlay().remove(v)).start();
    }
    static void onLayout(View view,Runnable action){
        view.addOnLayoutChangeListener(new View.OnLayoutChangeListener(){
            public void onLayoutChange(View v,int l,int t,int r,int b,int ol,int ot,int or,int ob){
                v.removeOnLayoutChangeListener(this);action.run();
            }
        });
    }
    static void press(View view){
        view.setOnTouchListener((v,e)->{
            int a=e.getActionMasked();
            if(a==MotionEvent.ACTION_DOWN||a==MotionEvent.ACTION_UP||a==MotionEvent.ACTION_CANCEL){
                boolean down=a==MotionEvent.ACTION_DOWN;
                float scale=down?(v.getWidth()>v.getHeight()*2?.98f:.94f):1;
                to(v,down?105:205).scaleX(scale).scaleY(scale).start();
            }
            return false;
        });
    }
    // Prepare the display list and upload the layer once the actual dimensions
    // are known. Offscreen leaves stay invisible and cannot receive touches.
    static void prepare(View v){
        if(!enabled()||!v.isAttachedToWindow()||!v.isHardwareAccelerated()||v.getWidth()==0||v.getHeight()==0)return;
        v.setLayerType(View.LAYER_TYPE_HARDWARE,null);
        v.buildLayer();
    }
    static boolean enabled(){return ValueAnimator.areAnimatorsEnabled();}
}
