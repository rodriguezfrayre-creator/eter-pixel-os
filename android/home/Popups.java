package os.eter.home;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.content.res.ColorStateList;
import android.graphics.*;
import android.graphics.drawable.*;
import android.os.*;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;

/** NotificationPopup.qml translated to a non-focusable, content-sized Android window. */
final class Popups implements SharedPreferences.OnSharedPreferenceChangeListener {
    private final Notices service;
    private final WindowManager window;
    private final SharedPreferences prefs;
    private final Handler main=new Handler(Looper.getMainLooper());
    private final ArrayList<Card> stack=new ArrayList<>(3);
    private final LinearLayout column;
    private final Typeface ui,bold,display,symbol;
    private final int fallback;
    private Paper paper;
    private final BroadcastReceiver screen=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent intent){
            if(!Intent.ACTION_CONFIGURATION_CHANGED.equals(intent.getAction())||!unlocked()){
                clear();return;
            }
            // A night-mode switch is also a configuration change. Keep each timer intact.
            if(column.getParent()!=null){
                try{window.updateViewLayout(column,placement());}
                catch(RuntimeException gone){clear();}
            }
        }
    };

    Popups(Notices context){
        service=context;
        window=context.getSystemService(WindowManager.class);
        prefs=context.getSharedPreferences("notebook",Context.MODE_PRIVATE);
        ui=Typeface.createFromAsset(context.getAssets(),"ReadexPro-Regular.ttf");
        bold=Typeface.createFromAsset(context.getAssets(),"ReadexPro-SemiBold.ttf");
        display=Typeface.createFromAsset(context.getAssets(),"SpaceGrotesk-Bold.otf");
        symbol=Typeface.createFromAsset(context.getAssets(),"MaterialSymbolsRounded.ttf");
        fallback=Paper.baseColor(context);
        column=new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        IntentFilter filter=new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_USER_BACKGROUND);
        filter.addAction(Intent.ACTION_CONFIGURATION_CHANGED);
        context.registerReceiver(screen,filter);
        prefs.registerOnSharedPreferenceChangeListener(this);
        colors();
    }
    private void colors(){
        paper=Paper.selected(prefs,prefs.getInt("wall",0),fallback,prefs.getInt("mode",0));
        for(Card card:stack)card.tint();
    }
    @Override public void onSharedPreferenceChanged(SharedPreferences source,String key){
        if(key==null||key.equals("mode")||key.equals("wall")||key.equals("raw"+source.getInt("wall",0))
            ||key.equals("dark"+source.getInt("wall",0)))colors();
    }
    private boolean unlocked(){
        return service.getSystemService(PowerManager.class).isInteractive()
            &&!service.getSystemService(KeyguardManager.class).isKeyguardLocked();
    }
    private int dp(float n){return Math.round(n*service.getResources().getDisplayMetrics().density);}
    private GradientDrawable shape(int fill,int edge,int radius){
        GradientDrawable result=new GradientDrawable();
        result.setColor(fill);result.setCornerRadius(dp(radius));
        if(edge!=0)result.setStroke(dp(1),edge);
        return result;
    }
    private TextView label(Typeface face,int size,int lines){
        TextView v=new TextView(service);v.setTypeface(face);
        v.setTextSize(TypedValue.COMPLEX_UNIT_DIP,size);
        v.setMaxLines(lines);v.setEllipsize(TextUtils.TruncateAt.END);
        v.setIncludeFontPadding(false);v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }
    private WindowManager.LayoutParams placement(){
        Point area=new Point();window.getDefaultDisplay().getRealSize(area);
        WindowManager.LayoutParams lp=new WindowManager.LayoutParams(
            Math.min(dp(354),area.x-dp(24)),WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL|
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT);
        lp.gravity=Gravity.TOP|Gravity.END;
        lp.x=dp(13);lp.y=dp(area.y>area.x?72:30);
        lp.setTitle(".eter Pocket");
        return lp;
    }
    void post(StatusBarNotification item,boolean alert){
        if(!unlocked()||!Settings.canDrawOverlays(service)){clear();return;}
        try{
            Card existing=find(item.getKey());
            if(existing!=null){
                if(existing.leaving){
                    if(!alert)return;
                    remove(existing);existing=null;
                }
            }
            if(existing!=null){
                boolean changed=existing.bind(item);
                if(!changed||!alert)return;
                column.removeView(existing);stack.remove(existing);
            }else if(!alert)return;
            Card card=existing==null?new Card(item):existing;
            if(stack.size()==3)remove(stack.get(2));
            stack.add(0,card);column.addView(card,0,new LinearLayout.LayoutParams(-1,-2));
            if(column.getParent()==null)window.addView(column,placement());
            card.animate().cancel();card.setTranslationX(0);card.swipe=false;
            Motion.enter(card,-dp(36),Motion.TURN);
            card.arm();
        }catch(RuntimeException denied){
            // Access can be withdrawn between canDrawOverlays() and addView().
            clear();
        }
    }
    private Card find(String key){
        for(Card card:stack)if(card.key.equals(key))return card;
        return null;
    }
    void hide(String key){
        Card card=find(key);
        if(card==null||card.leaving)return;
        if(!unlocked()||!Motion.enabled()){remove(card);return;}
        card.leaving=true;main.removeCallbacks(card.timeout);card.animate().cancel();
        float dx=card.getTranslationX();
        ViewPropertyAnimator exit=card.animate().alpha(0).setDuration(220).setInterpolator(Motion.OUT);
        if(Math.abs(dx)>dp(10))exit.translationX(Math.copySign(card.getWidth(),dx));
        else exit.translationYBy(-dp(22));
        exit.withEndAction(()->remove(card)).start();
    }
    private void remove(Card card){
        stack.remove(card);main.removeCallbacks(card.timeout);card.animate().cancel();column.removeView(card);
        if(stack.isEmpty()&&column.getParent()!=null){
            try{window.removeViewImmediate(column);}catch(IllegalArgumentException gone){}
        }
    }
    void clear(){while(!stack.isEmpty())remove(stack.get(0));}
    void destroy(){
        clear();service.unregisterReceiver(screen);prefs.unregisterOnSharedPreferenceChangeListener(this);
    }

    private final class Card extends FrameLayout {
        final String key;
        final Runnable timeout;
        final Paint shadow=new Paint(Paint.ANTI_ALIAS_FLAG);
        final LinearLayout row;
        final FrameLayout badge;
        final TextView app,title,body,close;
        PendingIntent action;
        boolean auto;
        float start;
        boolean swipe,leaving;
        Card(StatusBarNotification item){
            super(service);key=item.getKey();timeout=()->hide(key);
            addOnLayoutChangeListener((v,l,y,r,b,ol,ot,or,ob)->{
                if(!leaving&&ob>ot&&ot!=y){
                    setTranslationY(getTranslationY()+ot-y);
                    Motion.to(this,Motion.TURN).translationY(0).start();
                }
            });
            setPadding(0,0,0,dp(10));
            row=new LinearLayout(service);row.setGravity(Gravity.TOP);
            row.setPadding(dp(12),dp(12),dp(2),dp(12));addView(row,-1,-2);
            badge=new FrameLayout(service);row.addView(badge,dp(36),dp(36));
            LinearLayout text=new LinearLayout(service);text.setOrientation(LinearLayout.VERTICAL);
            text.setPadding(dp(10),0,0,0);
            row.addView(text,new LinearLayout.LayoutParams(0,-2,1));
            app=label(bold,12,1);text.addView(app,-1,dp(17));
            title=label(display,17,1);text.addView(title,-1,dp(24));
            body=label(ui,14,3);body.setPadding(0,dp(2),0,0);text.addView(body,-1,-2);
            close=label(symbol,20,1);close.setText("\ue5cd");close.setGravity(Gravity.CENTER);
            close.setContentDescription("Descartar notificación");
            row.addView(close,dp(46),dp(46));close.setTranslationY(-dp(5));
            String pkg=item.getPackageName();
            try{
                PackageManager manager=service.getPackageManager();
                ApplicationInfo info=manager.getApplicationInfo(pkg,0);
                app.setText(info.loadLabel(manager).toString());
                ImageView icon=new ImageView(service);icon.setImageDrawable(info.loadIcon(manager));
                badge.addView(icon,new FrameLayout.LayoutParams(dp(24),dp(24),Gravity.CENTER));
            }catch(PackageManager.NameNotFoundException|RuntimeException e){
                app.setText(pkg);TextView bell=label(symbol,21,1);bell.setText("\ue7f5");
                bell.setGravity(Gravity.CENTER);badge.addView(bell,-1,-1);
            }
            bind(item);tint();
            row.setOnClickListener(v->activate());
            close.setOnClickListener(v->{
                hide(key);
                if(unlocked())cancel();
            });
        }
        @Override protected void dispatchDraw(Canvas c){
            c.drawRoundRect(0,dp(3),getWidth(),row.getHeight()+dp(3),dp(14),dp(14),shadow);
            super.dispatchDraw(c);
        }
        void tint(){
            shadow.setColor((paper.shadow&0xffffff)|0x61000000);invalidate();
            row.setBackground(shape(paper.paper,paper.accent,14));
            badge.setBackground(shape(paper.soft,0,10));
            if(badge.getChildAt(0) instanceof TextView)((TextView)badge.getChildAt(0)).setTextColor(paper.onSoft);
            app.setTextColor(paper.muted);title.setTextColor(paper.ink);
            body.setTextColor(paper.muted);close.setTextColor(paper.muted);
            ColorStateList ripple=ColorStateList.valueOf((paper.accent&0xffffff)|0x48000000);
            row.setForeground(new RippleDrawable(ripple,null,shape(Color.WHITE,0,14)));
            close.setBackground(new RippleDrawable(ripple,null,shape(Color.WHITE,0,24)));
        }
        boolean bind(StatusBarNotification item){
            Notification note=item.getNotification();
            String heading=Inbox.extra(note.extras,Notification.EXTRA_TITLE,Notification.EXTRA_TITLE_BIG);
            String detail=Inbox.extra(note.extras,Notification.EXTRA_BIG_TEXT,Notification.EXTRA_TEXT,Notification.EXTRA_SUB_TEXT);
            if(detail.equals(heading))detail="";
            boolean changed=!TextUtils.equals(title.getText(),heading)||!TextUtils.equals(body.getText(),detail);
            title.setText(heading);title.setVisibility(heading.isEmpty()?GONE:VISIBLE);
            body.setText(detail);body.setVisibility(detail.isEmpty()?GONE:VISIBLE);
            action=note.contentIntent;auto=(note.flags&Notification.FLAG_AUTO_CANCEL)!=0;
            return changed;
        }
        void arm(){main.removeCallbacks(timeout);main.postDelayed(timeout,5000);}
        void cancel(){
            try{service.cancelNotification(key);}catch(RuntimeException ignored){}
        }
        void activate(){
            if(!unlocked()){clear();return;}
            clear();
            if(action!=null){
                try{action.send();if(auto)cancel();return;}
                catch(PendingIntent.CanceledException|SecurityException expired){}
            }
            try{
                service.startActivity(new Intent(service,ShadeActivity.class)
                    .putExtra("notifications",true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            }catch(RuntimeException ignored){}
        }
        @Override public boolean dispatchTouchEvent(MotionEvent event){
            if(leaving)return true;
            int what=event.getActionMasked();
            if(what==MotionEvent.ACTION_DOWN){
                if(event.getY()>row.getHeight())return false;
                start=event.getRawX();swipe=false;main.removeCallbacks(timeout);
            }
            float dx=event.getRawX()-start;
            if(what==MotionEvent.ACTION_MOVE&&!swipe&&Math.abs(dx)>dp(14)){
                MotionEvent cancel=MotionEvent.obtain(event);cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);cancel.recycle();swipe=true;
            }
            if(what==MotionEvent.ACTION_UP||what==MotionEvent.ACTION_CANCEL){
                if(swipe&&what==MotionEvent.ACTION_UP&&Math.abs(dx)>dp(54)){hide(key);return true;}
                arm();
                if(swipe){Motion.to(this,Motion.CLOSE).translationX(0).start();return true;}
            }
            if(swipe){setTranslationX(dx);return true;}
            return super.dispatchTouchEvent(event);
        }
    }
}
