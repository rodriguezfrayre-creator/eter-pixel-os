package os.eter.home;

import android.app.KeyguardManager;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.view.*;
import android.animation.ObjectAnimator;
import android.widget.*;

/** One temporary task. Back, swipe up and tapping the wallpaper all reveal the previous task. */
public final class ShadeActivity extends NotebookActivity {
    private float originX,originY;
    private ObjectAnimator dim;
    private void dimTo(int alpha,int duration){
        if(dim!=null)dim.cancel();
        dim=ObjectAnimator.ofInt(root.getBackground(),"alpha",alpha);
        dim.setDuration(duration);dim.setInterpolator(Motion.EASE);dim.start();
    }
    private boolean dragging,skip,closing,entered;
    private ScrollView scroll;
    private FrameLayout surface;
    private Inbox inbox;
    private boolean reading;
    private TextView noticeCount;
    private LinearLayout notes;
    @Override protected void onResume(){
        super.onResume();
        if(!isFinishing())inbox.attach();
    }
    @Override protected void onPause(){surface.getOverlay().clear();inbox.detach();super.onPause();}
    @Override protected void onNewIntent(Intent intent){
        super.onNewIntent(intent);
        if(intent.getBooleanExtra("notifications",false))showNotes(true);
    }
    @Override boolean panel(){return true;}
    @Override public void onCreate(Bundle saved){
        inbox=new Inbox(this);
        reading=getIntent().getBooleanExtra("notifications",false);
        super.onCreate(saved);
        if(getSystemService(KeyguardManager.class).isKeyguardLocked())finish();
    }
    @Override void go(int target){
        startActivity(new Intent(this,HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            .putExtra("notebookPage",target));
        finish();
    }
    @Override public void onBackPressed(){
        if(!reading)dismiss();
        else if(!inbox.clearFilter())showNotes(false);
    }
    void showNotes(boolean show){
        if(closing||reading==show)return;
        reading=show;inbox.reset();build();
    }
    void renderNotices(){
        if(notes==null||closing)return;
        inbox.render(notes,reading,noticeCount);
    }
    void clearNotices(){if(notes!=null)notes.removeAllViews();}
    @Override protected void onDestroy(){inbox.destroy();super.onDestroy();}
    void resetScroll(){scroll.scrollTo(0,0);}
    private void dismiss(){
        if(closing)return;
        closing=true;
        dimTo(0,Motion.CLOSE);
        surface.animate().cancel();
        surface.animate().translationY(-surface.getBottom()).setInterpolator(Motion.OUT)
            .setDuration(Motion.CLOSE).withEndAction(()->{
            finish();overridePendingTransition(0,0);
        }).start();
    }
    @Override void build(){
        if(closing)return;
        if(surface==null){
            root.setBackgroundColor(0xff0b0810);root.getBackground().setAlpha(0);
            root.setOnClickListener(v->dismiss());
            surface=new FrameLayout(this);
            surface.setClipChildren(false);
            // Only the notebook contributes to the wrap-content height. FrameLayout
            // measures this background again with the final exact dimensions.
            View paper=new View(this){
                @Override protected void onMeasure(int w,int h){
                    setMeasuredDimension(MeasureSpec.getSize(w),
                        MeasureSpec.getMode(h)==MeasureSpec.EXACTLY?MeasureSpec.getSize(h):0);
                }
            };
            surface.addView(paper,-1,-1);
            paper.addOnLayoutChangeListener((v,l,y,r,b,ol,ot,or,ob)->{
                if(!entered){
                    entered=true;
                    Motion.enter(surface,-surface.getBottom(),Motion.OPEN);
                    dimTo(0x39,Motion.OPEN);
                }else if(ob>ot&&b>y&&b!=ob){
                    v.setPivotY(0);v.setScaleY(v.getScaleY()*(ob-ot)/(b-y));
                    Motion.to(v,Motion.TURN).scaleY(1).start();
                }
            });
            place(surface,Gravity.TOP,11,31,12,-2);
        }
        surface.getOverlay().clear();
        if(book!=null){
            surface.removeView(book);
            if(Motion.enabled())Motion.leave(surface,book,dp(reading?-20:20),0,215);
        }
        surface.getChildAt(0).setBackground(new Frame(false));fields.clear();
        book=line(true);book.setClickable(true);
        book.setPadding(dp(20),dp(17),dp(22),dp(12));
        surface.addView(book,-1,-2);
        LinearLayout head=line(false);
        TextView brand=text("✦ .eter",display,23,t.ink);
        tap(brand,"Inicio",()->go(0));add(head,brand,84,44);divider(head,17);space(head,10);
        if(reading){
            TextView back=text("‹  Control",bold,15,t.em);
            tap(back,"Volver a Control",()->showNotes(false));add(head,back,0,44,1);
        }else add(head,text("•  Control",bold,15,t.em),0,44,1);
        add(head,field("cell",icon("\uf0a0",20,t.ink)),25,44);
        add(head,field("pct",center(text("",mono,14,t.ink))),42,44);
        button(head,"\ue5cd","Cerrar",this::dismiss,39);
        add(book,head,-1,46);rule(book);
        scroll=new ScrollView(this);scroll.setVerticalScrollBarEnabled(false);
        body=line(true);body.setGravity(Gravity.TOP);
        scroll.addView(body,-1,-2);add(book,scroll,-1,-2,1);
        noticeCount=null;
        if(!reading)controls();
        notes=line(true);add(body,notes,-1,-2);
        renderNotices();
        FrameLayout grip=new FrameLayout(this);
        View handle=new View(this);handle.setBackground(bg(t.em,0,3));
        grip.addView(handle,new FrameLayout.LayoutParams(dp(52),dp(4),Gravity.CENTER));
        tap(grip,"Recoger cuaderno",this::dismiss);add(book,grip,-1,30);
        update();
        if(entered){
            book.setTranslationX(dp(reading?28:-28));book.setAlpha(0);
            Motion.to(book,Motion.TURN).translationX(0).alpha(1).start();
        }
    }
    private void controls(){
        mast();space(body,4);
        LinearLayout quick=line(false);
        String[] glyph={"\uf8c7","\ue51c","\ueb37","\ue1bc","\ue8b8"};
        String[] labels={"Energía","No molestar","Apariencia","Fondos","Ajustes"};
        Runnable[] actions={()->go(5),()->open(new Intent("android.settings.ZEN_MODE_SETTINGS")),
            this::cycle,()->go(4),()->open(new Intent(Settings.ACTION_SETTINGS))};
        for(int i=0;i<actions.length;i++){
            if(i!=0)add(quick,new Space(this),0,1,1);
            boolean active=i==1&&Settings.Global.getInt(getContentResolver(),"zen_mode",0)!=0;
            TextView b=icon(glyph[i],24,active?t.onSoft:t.ink);
            b.setBackground(bg(active?t.soft:t.paper,active?t.em:t.rule,28));
            b.setElevation(dp(2));b.setOutlineSpotShadowColor(t.shadow);
            tap(b,labels[i],actions[i]);add(quick,b,50,50);
        }
        add(body,quick,-1,58);space(body,10);rule(body);space(body,12);
        connectivity();
        rule(body);space(body,11);add(body,player(),-1,76);space(body,11);
        LinearLayout links=line(false);
        LinearLayout bell=line(false);bell.setGravity(Gravity.CENTER);
        bell.setBackground(bg(t.soft,t.line,12));
        add(bell,icon("\ue7f5",21,t.onSoft),27,44);space(bell,4);
        add(bell,text("Notificaciones",ui,15,t.onSoft),-2,44);space(bell,7);
        noticeCount=center(text("",mono,12,t.onAccent));noticeCount.setBackground(bg(t.accent,0,16));
        add(bell,noticeCount,30,24);
        tap(bell,"Notificaciones",()->showNotes(true));add(links,bell,0,46,1.57f);
        space(links,8);
        LinearLayout row=line(false);row.setGravity(Gravity.CENTER);
        row.setBackground(bg(t.wash,t.line,12));
        add(row,icon("\uf387",21,t.em),27,44);space(row,5);add(row,text("Swarm",ui,15,t.ink),-2,44);
        tap(row,"Swarm",()->go(3));add(links,row,0,46,1);
        add(body,links,-1,48);
    }
    @Override public boolean dispatchTouchEvent(MotionEvent event){
        if(closing)return true;
        int action=event.getActionMasked();
        float x=event.getRawX(),y=event.getRawY();
        if(action==MotionEvent.ACTION_DOWN){
            originY=y;originX=x;dragging=false;
            int[] pos=new int[2];scroll.getLocationOnScreen(pos);
            skip=y>=pos[1]&&y<pos[1]+scroll.getHeight()&&scroll.canScrollVertically(1);
        }
        if(tracking||event.getPointerCount()>1)skip=true;
        float dy=y-originY;
        if(action==MotionEvent.ACTION_MOVE&&!skip&&!dragging&&dy<-dp(14)&&-dy>Math.abs(x-originX)*1.5){
            MotionEvent cancel=MotionEvent.obtain(event);cancel.setAction(MotionEvent.ACTION_CANCEL);
            super.dispatchTouchEvent(cancel);cancel.recycle();dragging=true;
            surface.animate().cancel();
            if(dim!=null)dim.cancel();
            originY-=surface.getTranslationY();
            dy=y-originY;
        }
        if(dragging){
            surface.setTranslationY(Math.min(0,dy));
            root.getBackground().setAlpha(Math.round(57*Math.max(0,1+surface.getTranslationY()/Math.max(1,surface.getHeight()))));
            if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
                if(action==MotionEvent.ACTION_UP&&dy<-dp(48))dismiss();
                else{dimTo(0x39,Motion.CLOSE);Motion.to(surface,Motion.CLOSE).translationY(0).start();}
                dragging=false;
            }
            return true;
        }
        return super.dispatchTouchEvent(event);
    }
}
