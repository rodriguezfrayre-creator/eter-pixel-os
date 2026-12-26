package os.eter.home;

import android.app.Activity;
import android.content.*;
import android.content.pm.*;
import android.content.res.AssetManager;
import android.graphics.*;
import android.graphics.drawable.*;
import android.media.AudioManager;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.util.TypedValue;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;
import org.json.JSONObject;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.text.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;

public final class HomeActivity extends NotebookActivity {}

abstract class NotebookActivity extends Activity {
    final Handler main=new Handler(Looper.getMainLooper());
    private final ExecutorService io=Executors.newFixedThreadPool(3);
    private String[] ids,names;
    private static final String[] BUILTINS={"original","marea","neon","ocaso","aura","ruinas"};
    private static final String[] TITLES={"Sailfish","Marea","Neón","Ocaso","Aura","Ruinas"};
    private final String[] modes={"Auto","Claro","Oscuro","Más oscuro"};
    private final String[] pages={"Inicio","Apps","Control","Servicios"};
    final HashMap<String,TextView> fields=new HashMap<>();
    final HashMap<String,Bitmap> images=new HashMap<>();
    // Only the cropped portrait and a small record sleeve survive panel dismissal.
    private static Bitmap portrait,sleeve;
    private static int sleeveIndex=-1;
    private final Set<Integer> decoding=new HashSet<>();
    private final ArrayList<App> apps=new ArrayList<>();
    SharedPreferences prefs;
    private AssetManager art;
    Typeface ui,bold,display,mono,symbol;
    FrameLayout root;
    LinearLayout book,body;
    private Backdrop wall;
    private View cover,shortCover,tallCover;
    private final View[] marks=new View[4];
    private final TextView[] tabs=new TextView[4];
    private int homeHeight;
    private LinearLayout dock;
    private final Map<Integer,Sheet> sheets=new HashMap<>();
    private final Map<String,TextView> barFields=new HashMap<>();
    private static final int DOCK=-1;
    private long movingUntil;
    private static JSONObject recentStatus,recentMedia;
    private static final Map<String,Typeface> fonts=new HashMap<>();
    private boolean touching;
    private void warmUp(View v){
        if(v.isAttachedToWindow()&&v.getWidth()>0&&!touching&&active&&SystemClock.uptimeMillis()>=movingUntil)
            Motion.prepare(v);
    }
    private FrameLayout viewport;
    private LinearLayout leaf;
    private int shownPage=-1,shownTab,shownMode,shownPaper;
    private boolean shownFold;
    private ArtEditor shownEditor;
    private int dragAxis;
    private float drag;
    private final HashMap<String,View> cards=new HashMap<>();
    private final android.util.LruCache<String,Bitmap> previews=new android.util.LruCache<>(4);
    private final Set<String> pending=new HashSet<>();
    private int stride,step;
    private ImageView centerCard,avatarView,albumView;

    JSONObject status=new JSONObject(),media=new JSONObject();
    Paper t;
    int page=0,back=0,selected=0,choice=0,mode,raw;
    float density,downX,downY;
    boolean folded,active,tracking,ignoreSwipe,loading;
    private EditText search;
    private ListView results;
    SeekBar brightness,volume;
    AudioManager audio;
    private final Locale es=new Locale("es","MX");
    private final DateFormat timeFormat=new SimpleDateFormat("HH:mm",es);
    private final DateFormat dayFormat=new SimpleDateFormat("EEEE, dd 'de' MMMM",es);

    boolean panel(){return false;}
    int requestedPage(Intent i){
        int n=i.getIntExtra("notebookPage",0);
        return n>=0&&n<=6?n:0;
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        density=getResources().getDisplayMetrics().density;
        prefs=getSharedPreferences("notebook",MODE_PRIVATE);
        audio=getSystemService(AudioManager.class);
        ui=font("ReadexPro-Regular.ttf");bold=font("ReadexPro-SemiBold.ttf");
        display=font("SpaceGrotesk-Bold.otf");mono=font("mono.ttf");symbol=font("MaterialSymbolsRounded.ttf");
        try {
            art=createPackageContext("os.eter.wall",0).getAssets();
        }catch(PackageManager.NameNotFoundException ignored){}
        if(recentStatus!=null)status=recentStatus;
        if(recentMedia!=null)media=recentMedia;
        raw=Paper.baseColor(this);
        mode=prefs.getInt("mode",0);
        catalog();
        selected=prefs.getInt("wall",0);
        if(selected<0||selected>=ids.length)selected=0;
        root=new FrameLayout(this);
        setContentView(root);
        immersive();
        t=paper(selected);
        if(!panel())page=requestedPage(getIntent());
        choice=selected;
        if(portrait!=null)images.put("avatar",portrait);
        if(panel()&&selected==sleeveIndex&&sleeve!=null)images.put(ids[selected],sleeve);
        build();
        if(portrait==null)io.execute(()->{
            Artwork saved=savedAvatar();
            if(saved==null)return;
            Bitmap avatar=saved.crop(512,512);avatar.prepareToDraw();
            main.post(()->{
                if(isDestroyed())return;
                if(portrait==null)portrait=avatar;
                images.put("avatar",portrait);
                if(avatarView!=null)avatarView.setImageBitmap(portrait);
            });
        });
        if(panel()){
            if(images.containsKey(ids[selected]))return;
            io.execute(()->{
                Bitmap cover=decode(ids[selected],8);
                if(cover!=null)main.post(()->{
                    if(isDestroyed())return;
                    sleeve=cover;sleeveIndex=selected;images.put(ids[selected],cover);
                    if(albumView!=null)albumView.setImageBitmap(cover);
                });
            });
            return;
        }
        // Private imports are authoritative on the device. The LAN fallback only knows bundled art.
        if(selected<BUILTINS.length)request("wallpapers",null,j->{
            int i=Arrays.asList(ids).indexOf(j.optString("current"));
            if(i>=0&&page!=4&&selected<BUILTINS.length){selected=i;prefs.edit().putInt("wall",i).apply();}
            if(page!=4)loadWall(selected);
        });
        loadWall(selected);
        registerReceiver(packages,new IntentFilterBuilder().filter());
    }
    static class IntentFilterBuilder {
        IntentFilter filter(){
            IntentFilter f=new IntentFilter(Intent.ACTION_PACKAGE_ADDED);
            f.addAction(Intent.ACTION_PACKAGE_REMOVED);f.addAction(Intent.ACTION_PACKAGE_CHANGED);f.addDataScheme("package");
            return f;
        }
    }
    final BroadcastReceiver packages=new BroadcastReceiver(){
        @Override public void onReceive(Context c,Intent i){apps.clear();
            if(page!=1&&sheets.containsKey(1))viewport.removeView(sheets.remove(1).view);
            if(page==1)scan();}
    };
    void immersive(){getWindow().getDecorView().setSystemUiVisibility(
        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION|View.SYSTEM_UI_FLAG_FULLSCREEN|View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY|
        View.SYSTEM_UI_FLAG_LAYOUT_STABLE|View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN|View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);}
    @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);if(focus)immersive();}
    @Override protected void onResume(){
        super.onResume();
        if(!panel()&&mode!=prefs.getInt("mode",0)){
            mode=prefs.getInt("mode",0);t=paper(page==4?choice:selected);build();
        }
        active=true;tick.run();
        if(panel())main.postDelayed(poll,Motion.OPEN+180);else refresh();
        if(!panel()){schedulePages();if(nfc==null)nfc=new NfcBridge(this);nfc.enable();}
    }
    NfcBridge nfc;
    @Override protected void onPause(){if(nfc!=null)nfc.disable();active=false;main.removeCallbacks(preparePage);main.removeCallbacks(tick);main.removeCallbacks(poll);super.onPause();}
    @Override protected void onDestroy(){if(!panel())unregisterReceiver(packages);io.shutdown();main.removeCallbacksAndMessages(null);super.onDestroy();}
    @Override protected void onNewIntent(Intent i){
        super.onNewIntent(i);
        if(!panel()&&(page!=0||folded||requestedPage(i)!=0))go(requestedPage(i));
    }
    @Override public void onBackPressed(){
        if(editor!=null){cancelEdit();return;}
        if(page==1&&search!=null&&search.length()>0)search.setText("");
        else if(page>3)go(back);
        else if(page!=0||folded)go(0);
        else {folded=true;build();}
    }
    int dp(float n){return Math.round(density*n);}
    Typeface font(String file){
        return fonts.computeIfAbsent(file,key->Typeface.createFromAsset(getAssets(),key));
    }
    static String read(InputStream in)throws IOException{
        try(BufferedReader br=new BufferedReader(new InputStreamReader(in,StandardCharsets.UTF_8))){
            StringBuilder out=new StringBuilder();String line;
            while((line=br.readLine())!=null)out.append(line);
            return out.toString();
        }
    }
    void toast(String s){Toast.makeText(this,s,Toast.LENGTH_SHORT).show();}
    void request(String path,JSONObject data,Consumer<JSONObject> consume){
        io.execute(()->{
            HttpURLConnection c=null;
            try{
                c=(HttpURLConnection)new URL("http://127.0.0.1:8090/api/"+path).openConnection();
                c.setConnectTimeout(2000);c.setReadTimeout(path.equals("wallpaper")?30000:8000);
                if(data!=null){
                    c.setDoOutput(true);c.setRequestProperty("Content-Type","application/json");
                    try(OutputStream out=c.getOutputStream()){out.write(data.toString().getBytes(StandardCharsets.UTF_8));}
                }
                JSONObject j=new JSONObject(read(c.getResponseCode()==200?c.getInputStream():c.getErrorStream()));
                main.post(()->{if(isDestroyed())return;
                    if(j.has("error"))toast(j.optString("error"));else consume.accept(j);});
            }catch(Exception e){
                main.post(()->{
                    if(isDestroyed())return;
                    if(data!=null)toast("Sin respuesta del servicio .eter");
                    if(path.equals("status")&&active){put("context","Sin conexión");main.removeCallbacks(poll);main.postDelayed(poll,15000);}
                });
            }finally{if(c!=null)c.disconnect();}
        });
    }
    JSONObject json(Object... args){
        JSONObject j=new JSONObject();
        try{for(int i=0;i<args.length;i+=2)j.put((String)args[i],args[i+1]);}catch(Exception ignored){}
        return j;
    }
    void post(String path,Object...args){request(path,json(args),j->{});}
    final Runnable tick=new Runnable(){
        public void run(){if(!active)return;clock();main.postDelayed(this,60000-System.currentTimeMillis()%60000);}
    };
    final Runnable poll=this::refresh;
    private long refreshed;
    void refresh(){
        if(!active)return;
        refreshed=SystemClock.elapsedRealtime();
        main.removeCallbacks(poll);main.postDelayed(poll,60000);
        request("status",null,j->{recentStatus=status=j;update();});
        if(page==0||folded||panel()){
            request("media",null,j->{recentMedia=media=j;update();});
        }
    }
    void go(int n){
        if(editor!=null&&editor.busy)return;
        editor=null;removing=null;
        if(page==4&&n!=4)for(int i=0;i<ids.length;i++)if(i!=selected&&!(savingWallpaper&&i==choice))images.remove(ids[i]);
        if(search!=null){
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(search.getWindowToken(),0);
            search.clearFocus();
        }
        if(page<4)back=page;
        if(page==4&&n!=4)t=paper(selected);

        page=n;folded=false;
        if(n==4)choice=selected;
        build();
        if(n<4&&SystemClock.elapsedRealtime()-refreshed>5000)refresh();
    }
    LinearLayout line(boolean vertical){
        LinearLayout l=new LinearLayout(this);l.setOrientation(vertical?1:0);l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }
    int unit(int n){return n>0?dp(n):n;}
    void add(LinearLayout l,View v,int w,int h){add(l,v,w,h,0);}
    void add(LinearLayout l,View v,int w,int h,float weight){l.addView(v,new LinearLayout.LayoutParams(unit(w),unit(h),weight));}
    void space(LinearLayout l,int n){add(l,new Space(this),n,n);}
    TextView text(String value,Typeface f,float size,int color){
        TextView v=new TextView(this);v.setText(value);v.setTypeface(f);v.setTextColor(color);
        v.setTextSize(TypedValue.COMPLEX_UNIT_DIP,size);v.setSingleLine(true);v.setEllipsize(TextUtils.TruncateAt.END);
        v.setIncludeFontPadding(false);v.setGravity(Gravity.CENTER_VERTICAL);return v;
    }
    TextView center(TextView v){v.setGravity(Gravity.CENTER);return v;}
    TextView icon(String s,int size,int color){return center(text(s,symbol,size,color));}
    TextView field(String name,TextView v){fields.put(name,v);return v;}
    void put(String name,String s){TextView v=fields.get(name);if(v!=null&&!TextUtils.equals(v.getText(),s))v.setText(s);}
    GradientDrawable bg(int fill,int edge,int radius){
        GradientDrawable gd=new GradientDrawable();gd.setColor(fill);gd.setCornerRadius(dp(radius));
        if(edge!=0)gd.setStroke(Math.max(1,dp(.9f)),edge);
        return gd;
    }
    void tap(View v,String hint,Runnable click){
        Motion.press(v);v.setContentDescription(hint);v.setOnClickListener(b->click.run());
        v.setForeground(new RippleDrawable(android.content.res.ColorStateList.valueOf((t.accent&0xffffff)|0x44000000),null,bg(Color.WHITE,0,14)));
    }
    void button(LinearLayout l,String s,String hint,Runnable click,int width){
        TextView b=icon(s,23,t.ink);tap(b,hint,click);add(l,b,width,44);
    }
    void rule(LinearLayout l){View v=new View(this);v.setBackgroundColor(t.rule);add(l,v,-1,1);}
    void divider(LinearLayout l,int h){View v=new View(this);v.setBackgroundColor(t.rule);add(l,v,1,h);}
    class Frame extends Drawable {
        final Paper t=NotebookActivity.this.t;
        final boolean pill;
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        Frame(boolean pill){this.pill=pill;}
        Path outline(float w,float h){
            Path path=new Path();
            if(pill){path.addRoundRect(0,0,w,h,h/2,h/2,Path.Direction.CW);return path;}
            float s=w-86;
            path.moveTo(24,0);path.lineTo(s,0);path.quadTo(s+16,0,s+19,14);path.quadTo(s+21,20,s+29,20);
            path.lineTo(w-24,20);path.quadTo(w,20,w,44);path.lineTo(w,h-24);path.quadTo(w,h,w-24,h);
            path.lineTo(24,h);path.quadTo(0,h,0,h-24);path.lineTo(0,24);path.quadTo(0,0,24,0);path.close();return path;
        }
        public void draw(Canvas c){
            c.save();c.scale(density,density);c.translate(1,1);
            float w=getBounds().width()/density-(pill?2:5),h=getBounds().height()/density-6;
            Path path=outline(w,h);
            c.save();c.translate(pill?0:3,pill?3:4);p.setStyle(Paint.Style.FILL);p.setColor(t.shadow);c.drawPath(path,p);c.restore();
            p.setColor(t.paper);c.drawPath(path,p);p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(1.2f);p.setColor(pill?t.line:t.shadow);c.drawPath(path,p);
            int pad=pill?3:6;c.translate(pad,pad);c.scale((w-pad*2)/w,(h-pad*2)/h);
            p.setColor(pill?t.line:Paper.mix(t.paper,t.ink,.4));p.setStrokeWidth(pill?.8f:1.2f);c.drawPath(path,p);c.restore();
        }
        public int getOpacity(){return PixelFormat.TRANSLUCENT;}
        public void setAlpha(int a){}
        public void setColorFilter(ColorFilter cf){}
    }
    void place(View v,int gravity,int margin,int top,int bottom,int height){
        FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(-1,unit(height),gravity);
        p.setMargins(dp(margin),dp(top),dp(margin),dp(bottom));root.addView(v,p);
    }
    @Override public void onTrimMemory(int level){
        super.onTrimMemory(level);
        if((level>=TRIM_MEMORY_BACKGROUND||level==TRIM_MEMORY_RUNNING_CRITICAL)&&viewport!=null){
            leaf.setLayerType(View.LAYER_TYPE_NONE,null);
            for(int n:new ArrayList<>(sheets.keySet())){
                if(n==page||n==DOCK)continue;
                viewport.removeView(sheets.remove(n).view);
            }
        }
        if((level>=TRIM_MEMORY_BACKGROUND||level==TRIM_MEMORY_RUNNING_CRITICAL)&&page!=4){
            for(int i=0;i<ids.length;i++)if(i!=selected)images.remove(ids[i]);
            if(page!=1){apps.clear();}previews.evictAll();
        }
    }
    private void backdrop(){
        int i=page==4?choice:selected;
        Bitmap img=images.get(ids[i]);
        wall.show(img!=null?img:previews.get(ids[i]),i,!folded&&page==0,page==4);
    }
    void build(){
        if(viewport!=null&&sameBar()&&page!=6&&shownPage!=6){
            showSheet();
            return;
        }
        boolean animate=root.isLaidOut()&&Motion.enabled();
        int tab=page<4?page:back;
        boolean carousel=page==4&&editor==null;
        boolean slide=animate&&carousel&&step!=0;
        boolean swap=animate&&!slide&&(shownPage!=page||shownFold!=folded||
            shownEditor!=editor||shownMode!=mode||shownPaper!=t.paper);
        HashMap<String,View> previous=slide?new HashMap<>(cards):null;
        root.getOverlay().clear();
        if(wall==null){
            wall=new Backdrop(this);root.addView(wall,-1,-1);
            wall.setContentDescription("Fondos y apariencia");
            wall.setOnClickListener(v->{if(editor==null&&page!=4)go(folded?0:4);});
        }
        while(root.getChildCount()>1){
            View v=root.getChildAt(1);root.removeViewAt(1);
            if(swap&&v.getVisibility()==View.VISIBLE&&(!sameBar()||v!=barView))
                Motion.leave(root,v,0,folded?dp(100):dp(18),Motion.CLOSE);
        }
        sheets.clear();barFields.clear();viewport=null;
        dock=null;shortCover=null;tallCover=null;
        main.removeCallbacks(preparePage);
        fields.clear();body=null;brightness=null;volume=null;search=null;results=null;
        albumView=null;avatarView=null;
        leaf=null;cover=null;barView=null;centerCard=null;cards.clear();
        root.setBackgroundColor(t.paper);
        backdrop();
        render();
        if(swap||slide)movingUntil=SystemClock.uptimeMillis()+Motion.OPEN;
        if(slide){
            slideCards(previous);
        }else if(swap){
            for(int i=1;i<root.getChildCount();i++){
                View v=root.getChildAt(i);
                if(v.getVisibility()!=View.VISIBLE||(v==barView&&sameBar()))continue;
                float from=shownFold&&!folded?dp(135):v==barView?-dp(18):dp(26);
                Motion.enter(v,from,Motion.OPEN);
            }
        }
        shownPage=page;shownPaper=t.paper;shownTab=tab;shownFold=folded;shownEditor=editor;shownMode=mode;step=0;drag=0;
        if(viewport!=null&&active)schedulePages();
    }
    /** Draw the active kanji's disc behind the entire row so it can travel between slots. */
    private final class Tabs extends LinearLayout {
        final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paper colors=t;
        float index=page<4?page:back;
        android.animation.ValueAnimator slide;
        Tabs(){super(NotebookActivity.this);setGravity(Gravity.CENTER_VERTICAL);}
        void moveTo(int target){
            if(slide!=null)slide.cancel();
            for(int i=0;i<4;i++){
                FrameLayout slot=(FrameLayout)getChildAt(4+i);
                slot.setSelected(i==target);
                ((TextView)slot.getChildAt(0)).setTextColor(i==target?t.onAccent:t.ink);
            }
            slide=android.animation.ValueAnimator.ofFloat(index,target);
            slide.setInterpolator(Motion.EASE);slide.setDuration(Motion.TURN);
            slide.addUpdateListener(v->{index=(float)v.getAnimatedValue();invalidate();});
            slide.start();
        }
        @Override protected void dispatchDraw(Canvas canvas){
            View first=getChildAt(4),last=getChildAt(7);
            float x=first.getLeft()+first.getWidth()*.5f+index*(last.getLeft()-first.getLeft())/3;
            float y=first.getTop()+first.getHeight()*.5f;
            pen.setColor(colors.line);canvas.drawCircle(x,y,dp(15.5f),pen);
            pen.setColor(colors.accent);canvas.drawCircle(x,y,dp(14.6f),pen);
            super.dispatchDraw(canvas);
        }
    }
    private Tabs barView;
    private boolean sameBar(){
        return page!=4&&shownPage!=4&&editor==null&&shownEditor==null&&mode==shownMode&&shownPaper==t.paper;
    }
    private void render(){
        if(editor!=null){editor.show();return;}
        if(page==4){cones();return;}
        Tabs bar=new Tabs();barView=bar;
        bar.setPadding(dp(13),0,dp(13),dp(4));bar.setBackground(new Frame(true));
        TextView brand=center(text("✦ .eter",display,18,t.ink));
        tap(brand,"Mostrar u ocultar cuaderno",()->{folded=!folded;build();});add(bar,brand,69,44);
        space(bar,5);divider(bar,17);space(bar,4);
        int current=page<4?page:back;
        for(int i=0;i<4;i++){
            final int n=i;FrameLayout slot=new FrameLayout(this);
            TextView v=center(text("一二三四".substring(i,i+1),Typeface.DEFAULT,17,current==i?t.onAccent:t.ink));

            slot.addView(v,new FrameLayout.LayoutParams(dp(31),dp(31),Gravity.CENTER));
            tap(slot,pages[i],()->go(n));slot.setSelected(i==current);add(bar,slot,0,44,1);
        }
        space(bar,4);divider(bar,17);
        TextView clock=field("clock",center(text("",mono,14,t.ink)));tap(clock,"Inicio",()->go(0));add(bar,clock,60,44);
        LinearLayout bat=line(false);add(bat,field("wifi",icon("\ue63e",18,t.ink)),21,44);
        add(bat,field("cell",icon("\uf0a0",20,t.ink)),21,44);
        add(bat,field("pct",center(text("",mono,13,t.ink))),34,44);
        tap(bat,"Control",()->go(2));add(bar,bat,-2,44);
        place(bar,Gravity.TOP,11,11,0,53);
        barFields.putAll(fields);
        fields.clear();
        dock=player();dock.setBackground(bg(t.paper,t.shadow,18));
        place(dock,Gravity.BOTTOM,13,0,18,92);
        sheets.put(DOCK,new Sheet(dock));
        dock.setVisibility(folded?View.VISIBLE:View.INVISIBLE);
        homeHeight=Math.min(Math.round(getResources().getDisplayMetrics().heightPixels/density)-85,494);
        shortCover=new View(this);tallCover=new View(this);
        for(View paper:new View[]{shortCover,tallCover}){
            paper.setBackground(new Frame(false));paper.setClickable(true);
            boolean small=paper==shortCover;
            place(paper,Gravity.BOTTOM,11,small?0:77,12,small?homeHeight:-1);
            paper.setVisibility(!folded&&small==(page==0)?View.VISIBLE:View.INVISIBLE);
        }
        cover=page==0?shortCover:tallCover;
        book=line(true);book.setPadding(dp(20),dp(17),dp(22),dp(13));
        place(book,Gravity.BOTTOM,11,77,12,-1);
        book.setVisibility(folded?View.INVISIBLE:View.VISIBLE);
        viewport=new FrameLayout(this);add(book,viewport,-1,0,1);
        rule(book);LinearLayout nav=line(false);nav.setClipChildren(false);
        for(int i=0;i<4;i++){
            final int n=i;
            LinearLayout slot=line(true);slot.setGravity(Gravity.CENTER);slot.setClipChildren(false);
            tabs[i]=center(text(pages[i],current==i?bold:ui,16,current==i?t.em:t.ink));
            add(slot,tabs[i],-1,41);
            marks[i]=new View(this);marks[i].setBackground(bg(t.em,0,2));
            marks[i].setVisibility(current==i?View.VISIBLE:View.INVISIBLE);
            add(slot,marks[i],57,3);tap(slot,pages[i],()->go(n));slot.setSelected(i==current);add(nav,slot,0,48,1);
        }
        add(book,nav,-1,48);
        createSheet(page);
        sheets.get(folded?DOCK:page).bind();
        update();
    }

    // Keep the actual measured leaves attached. INVISIBLE excludes them from touch
    // and accessibility, but FrameLayout still measures them before a first tap.
    private final class Sheet {
        final LinearLayout view,rows=body;
        final Map<String,TextView> bindings=new HashMap<>(fields);
        final SeekBar light=brightness,sound=volume;
        final EditText query=search;
        final ListView list=results;
        final ImageView avatar=avatarView,album=albumView;
        Sheet(LinearLayout view){this.view=view;}
        void bind(){
            fields.clear();fields.putAll(barFields);fields.putAll(bindings);
            body=rows;brightness=light;volume=sound;search=query;results=list;
            avatarView=avatar;albumView=album;
            if(view!=dock)leaf=view;
            if(avatar!=null&&avatar.getDrawable()==null)avatar.setImageBitmap(images.get("avatar"));
            if(album!=null&&album.getDrawable()==null)album.setImageBitmap(images.get(ids[selected]));
        }
    }
    private void createSheet(int n){
        fields.clear();brightness=null;volume=null;search=null;results=null;avatarView=null;albumView=null;
        LinearLayout sheet=line(true);sheet.setClickable(true);
        sheet.setVisibility(n==page?View.VISIBLE:View.INVISIBLE);
        int h=n==0?dp(homeHeight)-dp(17)-dp(13)-dp(48)-dp(1):-1;
        viewport.addView(sheet,new FrameLayout.LayoutParams(-1,h,Gravity.BOTTOM));
        LinearLayout head=line(false);
        if(n>3)button(head,"\ue5c4","Volver",()->go(back),38);
        add(head,text("✦ .eter",display,23,t.ink),84,44);divider(head,17);space(head,10);
        TextView context=field("context",text("",ui,14,t.ink));tap(context,"Servicios",()->go(3));add(head,context,0,44,1);
        button(head,"\uf8c7","Energía",()->go(5),42);
        button(head,"\ue8b8","Ajustes",()->open(new Intent(Settings.ACTION_SETTINGS)),39);
        add(sheet,head,-1,46);rule(sheet);
        body=line(true);body.setGravity(Gravity.TOP);
        if(n==1)add(sheet,body,-1,0,1);
        else{
            ScrollView scroller=new ScrollView(this);scroller.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
            scroller.setVerticalScrollBarEnabled(false);scroller.addView(body,-1,-2);
            add(sheet,scroller,-1,0,1);
        }
        switch(n){
            case 0: home();break;
            case 1: drawer();break;
            case 2: control();break;
            case 3: servers();break;
            case 5: power();break;
            case 6: profile();break;
        }
        update(n);
        sheets.put(n,new Sheet(sheet));
        if(n==page)leaf=sheet;
    }

    // One finite pass, one sibling per idle turn. Never build a background page
    // while the finger is down, the keyboard is open or a transition is running.
    private final Runnable preparePage=()->{
        if(!active||viewport==null||page==6||tracking||touching||dragAxis!=0||page==1||folded)return;
        if(SystemClock.uptimeMillis()<movingUntil){schedulePages();return;}
        for(int n:new int[]{2,0,3,1}){
            if(sheets.containsKey(n))continue;
            if(n==1&&apps.isEmpty()){scan();return;}
            Sheet current=sheets.get(page);
            createSheet(n);current.bind();
            if(n==2&&page==0)warmUp(leaf);
            View sibling=sheets.get(n).view;
            Motion.onLayout(sibling,()->sibling.post(()->warmUp(sibling)));
            schedulePages();return;
        }
    };
    private void schedulePages(){
        main.removeCallbacks(preparePage);
        if(viewport!=null&&active&&!touching&&!folded)
            main.postAtTime(preparePage,Math.max(SystemClock.uptimeMillis()+85,movingUntil));
    }
    private void selectTab(int next){
        if(next==shownTab)return;
        barView.moveTo(next);
        for(int i=0;i<4;i++){
            if(i!=next&&i!=shownTab)continue;
            boolean selected=i==next;
            tabs[i].setTypeface(selected?bold:ui);tabs[i].setTextColor(selected?t.em:t.ink);
            ((View)tabs[i].getParent()).setSelected(selected);
            marks[i].animate().cancel();
            marks[i].setVisibility(selected?View.VISIBLE:View.INVISIBLE);
        }
        View mark=marks[next];
        mark.setTranslationX(((View)mark.getParent()).getWidth()*(shownTab-next));
        Motion.to(mark,Motion.TURN).translationX(0).start();
    }
    private void showSheet(){
        int tab=page<4?page:back;
        boolean turn=shownPage!=page;
        boolean folding=shownFold!=folded;
        if(!turn&&!folding){
            if(page==1&&search!=null&&search.length()>0)search.setText("");
            settle();return;
        }
        movingUntil=SystemClock.uptimeMillis()+Motion.OPEN;
        LinearLayout previous=leaf;
        View paper=cover;
        if(!sheets.containsKey(page))createSheet(page);
        leaf=sheets.get(page).view;
        sheets.get(folded?DOCK:page).bind();
        if(volume!=null)volume.setProgress(audio.getStreamVolume(3));
        update();backdrop();selectTab(tab);
        for(Sheet item:sheets.values()){
            if(item.view==dock||item.view==leaf||item.view==previous)continue;
            item.view.animate().cancel();item.view.setVisibility(View.INVISIBLE);
        }
        cover=page==0?shortCover:tallCover;
        book.animate().cancel();cover.animate().cancel();
        if(cover!=paper){
            paper.animate().cancel();paper.setVisibility(View.INVISIBLE);
            if(folding)cover.setTranslationY(book.getTranslationY());
        }
        cover.setVisibility(View.VISIBLE);book.setVisibility(View.VISIBLE);
        leaf.animate().cancel();leaf.setVisibility(View.VISIBLE);
        if(folding){
            if(previous!=leaf)previous.setVisibility(View.INVISIBLE);
            leaf.setTranslationY(0);leaf.setTranslationX(0);leaf.setAlpha(1);
            cover.setScaleY(1);
            dock.setVisibility(View.VISIBLE);
            View current=cover;
            float distance=cover.getHeight()+dp(14);
            if(!folded&&book.getTranslationY()==0){cover.setTranslationY(distance);book.setTranslationY(distance);}
            int ms=folded?Motion.CLOSE:Motion.OPEN;
            float dest=folded?distance:0;
            Motion.to(cover,ms).translationY(dest).setInterpolator(folded?Motion.OUT:Motion.EASE).start();
            Motion.to(book,ms).translationY(dest).setInterpolator(folded?Motion.OUT:Motion.EASE).withEndAction(()->{
                if(current!=cover)return;
                if(folded){book.setVisibility(View.INVISIBLE);cover.setVisibility(View.INVISIBLE);}
                else dock.setVisibility(View.INVISIBLE);
            }).start();
        }else{
            dock.setVisibility(View.INVISIBLE);
            book.setTranslationY(0);cover.setTranslationY(0);
            previous.animate().cancel();
            float top=previous.getY(),height=paper.getHeight()*paper.getScaleY();
            int dx=(page>shownPage?1:-1)*dp(page==0||shownPage==0?18:42);
            LinearLayout target=leaf;
            Runnable run=()->{
                if(target!=leaf||folded||cover.getHeight()==0)return;
                float dy=top-target.getTop();
                cover.setPivotY(cover.getHeight());cover.setScaleY(height/cover.getHeight());
                Motion.to(cover,Motion.TURN).scaleY(1).start();
                Motion.to(previous,Motion.TURN).translationXBy(-dx).translationYBy(-dy).alpha(0)
                    .withEndAction(()->previous.setVisibility(View.INVISIBLE)).start();
                target.setTranslationX(dx);target.setTranslationY(dy);target.setAlpha(0);
                Motion.to(target,Motion.TURN).translationX(0).translationY(0).alpha(1).start();
            };
            if(target.isLaidOut())run.run();else Motion.onLayout(target,run);
        }
        shownTab=tab;shownPage=page;shownFold=folded;drag=0;
        schedulePages();
    }
    void clock(){
        Date now=new Date();String hh=timeFormat.format(now);
        put("clock",hh);put("time",hh);
        String date=dayFormat.format(now);
        put("date",Character.toUpperCase(date.charAt(0))+date.substring(1));
    }
    void update(){update(page);}
    private void update(int n){
        clock();
        boolean wifi=status.optBoolean("wifi");
        put("wifi",wifi?"\ue63e":"\ue648");put("cell",status.optBoolean("charging")?"\ue1a3":"\uf0a0");
        put("pct",status.has("battery")?status.optInt("battery")+"%":"—");
        String[] ctx={"Inicio","Android",wifi?"Wi-Fi activo":"Sin Wi-Fi","Pixel · 24/7","","Energía","Perfil"};
        put("context","•  "+ctx[n]);
        if(n==0||n==3)updateServices();
        put("title",media.optString("title","Tu música"));
        put("artist",media.optString("artist","Sin reproducción"));
        put("play",media.optBoolean("playing")?"\ue034":"\ue037");
        for(String k:new String[]{"ip","uptime","storage"})put(k,status.optString(k,"—"));
        put("version","Debian "+status.optString("version","—"));
        put("ram",status.optString("ram_pct","—")+" %");
        put("battery",status.optString("battery","—")+" %"+(status.optBoolean("limited80")?" · En pausa":status.optBoolean("charging")?" · Cargando":""));
        if(brightness!=null&&!tracking)brightness.setProgress(brightnessNow());
        for(String key:new String[]{"wifi","bluetooth"}){
            TextView dot=fields.get(key+"Switch");
            if(dot!=null){
                boolean on=status.optBoolean(key);
                if(dot.getBackground() instanceof Toggle)((Toggle)dot.getBackground()).set(on);
                else dot.setBackground(new Toggle(on));
                ((View)dot.getParent()).setSelected(on);
            }
        }
    }
    private final class Toggle extends Drawable {
        final Paint brush=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Paper colors=t;
        boolean enabled;
        float value;
        android.animation.ValueAnimator tween;
        Toggle(boolean on){enabled=on;value=on?1:0;}
        void set(boolean on){
            if(enabled==on)return;
            enabled=on;
            if(tween!=null)tween.cancel();
            tween=android.animation.ValueAnimator.ofFloat(value,on?1:0);
            tween.setDuration(240);tween.setInterpolator(Motion.EASE);
            tween.addUpdateListener(a->{value=(float)a.getAnimatedValue();invalidateSelf();});
            tween.start();
        }
        public void draw(Canvas canvas){
            int w=getBounds().width(),h=getBounds().height();float r=h*.5f;
            brush.setColor(colors.line);canvas.drawRoundRect(0,0,w,h,r,r,brush);
            brush.setColor(Paper.mix(colors.paper,colors.soft,value));
            canvas.drawRoundRect(dp(1),dp(1),w-dp(1),h-dp(1),r,r,brush);
            brush.setColor(Paper.mix(colors.muted,colors.accent,value));
            canvas.drawCircle(r+value*(w-h),r,r-dp(3),brush);
        }
        public int getOpacity(){return PixelFormat.TRANSLUCENT;}
        public void setAlpha(int a){}
        public void setColorFilter(ColorFilter f){}
    }
    ImageView picture(Bitmap bitmap,int radius){
        ImageView img=new ImageView(this);img.setScaleType(ImageView.ScaleType.CENTER_CROP);img.setImageBitmap(bitmap);
        img.setBackground(bg(t.soft,0,radius));img.setClipToOutline(true);return img;
    }
    void mast(){
        LinearLayout m=line(false),left=line(true),right=line(true);right.setGravity(Gravity.CENTER);
        space(m,4);add(left,field("time",text("",display,64,t.ink)),-1,68);
        TextView date=field("date",text("",ui,15,t.ink));
        date.setAutoSizeTextTypeUniformWithConfiguration(12,15,1,TypedValue.COMPLEX_UNIT_DIP);
        add(left,date,-1,23);add(m,left,0,95,1);divider(m,78);
        add(right,avatarView=picture(images.get("avatar"),40),62,62);space(right,4);
        add(right,center(text("eter@pixel",mono,13,t.ink)),-1,19);
        tap(right,"Foto de perfil",this::openProfile);add(m,right,111,98);add(body,m,-1,102);
    }
    LinearLayout desc(String key,String title,int size){
        LinearLayout l=line(true);
        add(l,text(title,display,size,t.ink),-1,24);
        add(l,field(key,text("",ui,13,t.muted)),-1,20);return l;
    }
    void home(){
        mast();space(body,5);
        LinearLayout links=line(false);
        links.setBackground(bg(t.wash,t.line,12));
        shortcut(links,"\ue04b","Cámaras","cameraHome",()->openService(CAMERA_URL));
        divider(links,35);
        shortcut(links,"\ue8ad","Recetas","recipeHome",()->go(3));
        add(body,links,-1,61);
        space(body,10);add(body,player(),-1,76);space(body,10);
        jump("\ue9b0","Abrir aplicaciones",()->go(1));space(body,4);
        jump("\ue429","Controles del sistema",()->go(2));
    }
    LinearLayout player(){
        LinearLayout p=line(false);p.setBackground(bg(t.paper,t.rule,12));space(p,9);
        FrameLayout album=new FrameLayout(this);
        View disc=new View(this){
            protected void onDraw(Canvas c){
                Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);float r=getWidth()/2f;
                for(int n=28;n>0;n--){pen.setColor(n%2==0?0xff201d27:0xff393642);c.drawCircle(r,r,r*n/28,pen);}
                pen.setColor(t.accent);c.drawCircle(r,r,r*.36f,pen);
                pen.setColor(t.paper);pen.setTextSize(dp(14));pen.setTextAlign(Paint.Align.CENTER);c.drawText("✦",r,r+dp(5),pen);
            }};
        album.addView(disc,new FrameLayout.LayoutParams(dp(54),dp(54),Gravity.END|Gravity.CENTER_VERTICAL));
        album.addView(albumView=picture(images.get(ids[selected]),7),new FrameLayout.LayoutParams(dp(55),dp(55),Gravity.CENTER_VERTICAL));
        tap(album,"Abrir YouTube",()->launch("com.google.android.youtube"));add(p,album,83,56);space(p,10);
        LinearLayout info=line(true);add(info,field("title",text("",display,18,t.ink)),-1,25);
        add(info,field("artist",text("",ui,12,t.muted)),-1,21);add(p,info,0,53,1);space(p,4);
        LinearLayout transport=line(false);transport.setBackground(bg(t.soft,t.line,22));
        String[] glyphs={"\ue045","\ue037","\ue044"},keys={"prev","play","next"};
        for(int i=0;i<3;i++){
            final int n=i;TextView v=icon(glyphs[i],22,i==1?t.onAccent:t.onSoft);
            if(i==1){field("play",v);v.setBackground(bg(t.accent,0,18));}
            tap(v,new String[]{"Anterior","Reproducir o pausar","Siguiente"}[i],()->request("media",json("key",keys[n]),j->{
                recentMedia=media=j;update();if(!j.optBoolean("active"))toast("Sin reproductor activo");}));
            add(transport,v,i==1?34:38,i==1?34:40);
        }
        add(p,transport,-2,41);space(p,8);return p;
    }
    void jump(String glyph,String title,Runnable click){
        LinearLayout row=line(false);row.setBackground(bg(t.paper,t.rule,12));add(row,icon(glyph,24,t.ink),49,44);
        add(row,text(title,ui,16,t.ink),0,44,1);add(row,icon("\ue5cc",23,t.muted),37,44);
        tap(row,title,click);add(body,row,-1,44);
    }
    void open(Intent i){
        try{startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));}catch(Exception e){toast("Aplicación no disponible");}
    }
    void launch(String pkg){
        Intent intent=getPackageManager().getLaunchIntentForPackage(pkg);
        if(intent==null)toast("No se encontró la aplicación");else open(intent);
    }
    static class App {
        String pkg,name;
        ComponentName component;
        Drawable icon;
        App(ResolveInfo r,PackageManager pm){
            pkg=r.activityInfo.packageName;
            component=new ComponentName(pkg,r.activityInfo.name);
            name=r.loadLabel(pm).toString();icon=r.loadIcon(pm);
        }
    }
    void scan(){
        if(loading)return;
        loading=true;
        io.execute(()->{
            PackageManager pm=getPackageManager();List<App> list=new ArrayList<>();HashSet<String> seen=new HashSet<>();
            Intent q=new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER);
            for(ResolveInfo r:pm.queryIntentActivities(q,0)){
                String pkg=r.activityInfo.packageName;
                if(!pkg.contains("webviewkiosk")&&seen.add(pkg))list.add(new App(r,pm));
            }
            Collator collator=Collator.getInstance(es);list.sort((a,b)->collator.compare(a.name,b.name));
            main.post(()->{loading=false;apps.clear();apps.addAll(list);if(page==1&&search!=null)filter();else if(!list.isEmpty())schedulePages();});
        });
    }
    void drawer(){
        LinearLayout heading=line(false);add(heading,avatarView=picture(images.get("avatar"),20),35,35);space(heading,10);
        add(heading,text("Aplicaciones",display,24,t.ink),0,48,1);add(heading,field("count",text("",mono,14,t.muted)),-2,45);
        add(body,heading,-1,57);LinearLayout bar=line(false);bar.setBackground(bg(t.paper,t.line,28));
        add(bar,icon("\uef7a",22,t.muted),44,44);
        search=new EditText(this);search.setTextSize(TypedValue.COMPLEX_UNIT_DIP,16);search.setTypeface(ui);
        search.setSingleLine();search.setHint("Buscar aplicaciones…");search.setTextColor(t.ink);search.setHintTextColor(t.muted);
        search.setBackground(null);search.setPadding(0,0,0,0);search.setImeOptions(2);
        add(bar,search,0,44,1);button(bar,"\ue5cd","Limpiar",()->search.setText(""),44);add(body,bar,-1,46);
        results=new ListView(this);results.setDivider(null);results.setVerticalScrollBarEnabled(false);
        results.setSelector(android.R.color.transparent);space(body,8);add(body,results,-1,0,1);
        results.setAdapter(new AppRows());
        search.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){if(search!=null&&search.getText()==s)filter();}
            public void afterTextChanged(Editable s){}
        });
        if(apps.isEmpty())scan();filter();
    }
    String plain(String s){return Normalizer.normalize(s,Normalizer.Form.NFD).replaceAll("\\p{M}","").toLowerCase(es);}
    private final class AppRows extends BaseAdapter {
        final List<App> matches=new ArrayList<>();
        boolean pinned;
        public int getCount(){return matches.isEmpty()?1:matches.size()+(pinned?1:0);}
        public App getItem(int i){return matches.get(i-(pinned?1:0));}
        public long getItemId(int i){return i;}
        public int getViewTypeCount(){return 3;}
        public int getItemViewType(int i){return matches.isEmpty()?2:i==0&&pinned?1:0;}
        public View getView(int i,View recycled,ViewGroup parent){
            if(matches.isEmpty()){
                TextView empty=center(text(loading?"Buscando…":"Sin resultados",ui,15,t.muted));
                empty.setHeight(dp(80));return empty;
            }
            if(i==0&&pinned){
                if(recycled!=null)return recycled;
                LinearLayout top=line(true),pins=line(false);
                for(String pkg:new String[]{"com.android.chrome","com.android.documentsui","com.termux","com.android.settings"}){
                    for(App a:matches)if(a.pkg.equals(pkg)){
                        LinearLayout pin=line(true);pin.setGravity(Gravity.CENTER);pin.setBackground(bg(t.paper,t.line,12));
                        ImageView im=new ImageView(NotebookActivity.this);
                        Drawable.ConstantState icon=a.icon.getConstantState();
                        im.setImageDrawable(icon==null?a.icon:icon.newDrawable());
                        add(pin,im,28,28);space(pin,3);add(pin,center(text(pkg.endsWith("settings")?"Ajustes":a.name,ui,12,t.ink)),-1,18);
                        tap(pin,a.name,()->launch(pkg));if(pins.getChildCount()>0)space(pins,7);add(pins,pin,0,61,1);
                    }
                }
                add(top,pins,-1,65);space(top,5);return top;
            }
            App a=getItem(i);
            boolean first=i==(pinned?1:0);
            String letter=a.name.substring(0,1).toUpperCase(es);
            boolean group=first||!letter.equals(getItem(i-1).name.substring(0,1).toUpperCase(es));
            Row row=recycled==null?new Row():(Row)recycled.getTag();
            row.bind(a,first,group?letter:"",pinned);
            return row.item;
        }
    }
    private void launchApp(App a){
        open(Intent.makeMainActivity(a.component).addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED));
    }
    private final class Row {
        final LinearLayout item=line(true),cell=line(false);
        final TextView initial=center(text("",display,14,t.em)),name=text("",ui,16,t.ink),
            pkg=text("",mono,10,t.muted),arrow=icon("\ue31b",18,t.em);
        final ImageView logo=new ImageView(NotebookActivity.this);
        App app;
        Row(){
            item.setTag(this);
            LinearLayout row=line(false),title=line(true);
            rule(item);add(item,row,-1,51);
            add(row,initial,26,51);divider(row,51);space(row,4);
            space(cell,10);add(cell,logo,30,30);space(cell,11);
            add(title,name,-1,23);add(title,pkg,-1,16);
            add(cell,title,0,49,1);add(cell,arrow,35,45);add(row,cell,0,47,1);
            tap(item,"",()->launchApp(app));
        }
        void bind(App a,boolean first,String letter,boolean pins){
            app=a;item.setContentDescription(a.name);
            item.getChildAt(0).setVisibility(letter.isEmpty()?View.GONE:View.VISIBLE);
            initial.setText(letter);name.setText(a.name);
            pkg.setVisibility(pins?View.GONE:View.VISIBLE);pkg.setText(a.pkg);
            arrow.setVisibility(first?View.VISIBLE:View.GONE);
            cell.setBackground(first?bg(t.soft,0,10):null);logo.setImageDrawable(a.icon);
        }
    }
    void filter(){
        String q=plain(search.getText().toString().trim());
        AppRows rows=(AppRows)results.getAdapter();
        rows.pinned=q.isEmpty();rows.matches.clear();
        for(App a:apps)if(rows.pinned||plain(a.name+" "+a.pkg).contains(q))rows.matches.add(a);
        rows.notifyDataSetChanged();results.setSelection(0);
        search.setOnEditorActionListener((v,action,e)->{
            if(rows.matches.isEmpty())return false;
            launchApp(rows.matches.get(0));return true;
        });
        put("count",String.valueOf(rows.matches.size()));
    }
    void info(String label,String key){
        rule(body);LinearLayout row=line(false);add(row,text(label,ui,14,t.muted),0,38,1);
        add(row,field(key,text("",mono,13,t.ink)),-2,38);add(body,row,-1,37);
    }
    private static final String CAMERA_URL="http://127.0.0.1:7800";
    private static final String QUEUE_URL="http://127.0.0.1:631/printers/HP_Recetas";

    private void openService(String url){
        open(new Intent(Intent.ACTION_VIEW,Uri.parse(url)).setPackage("com.android.chrome"));
    }
    private void updateServices(){
        String camera=status.isNull("cameras")?"—":status.optBoolean("cameras")?"En línea":"Sin conexión";
        String bridge=status.isNull("bridge")?"—":status.optBoolean("bridge")?"Activo":"Inactivo";
        String printer;
        switch(status.optString("printer")){
            case "idle": printer="Lista";break;
            case "printing": printer="Imprimiendo";break;
            case "stopped": printer="En pausa";break;
            case "rejecting": printer="Cola cerrada";break;
            case "offline": printer="Sin conexión";break;
            default: printer="—";
        }
        String summary=status.isNull("bridge")?"—":!status.optBoolean("bridge")?"Sin puente":
            "idle".equals(status.optString("printer"))?"Disponible":printer;
        put("cameraHome",camera);
        put("recipeHome",summary);
        put("cameras",camera);
        put("bridge",bridge);
        put("printer",printer);
        put("jobs",status.isNull("printer_jobs")?"—":status.optString("printer_jobs"));
    }
    private void shortcut(LinearLayout parent,String glyph,String title,String key,Runnable click){
        LinearLayout row=line(false);
        add(row,icon(glyph,26,t.em),46,50);
        add(row,desc(key,title,18),0,49,1);
        tap(row,title,click);add(parent,row,0,59,1);
    }
    private void serviceRow(String glyph,String title,String detail,String action,String url){
        LinearLayout row=line(false);
        add(row,icon(glyph,31,t.em),46,56);space(row,5);
        LinearLayout copy=line(true);
        add(copy,text(title,display,20,t.ink),-1,26);
        add(copy,text(detail,ui,13,t.muted),-1,21);
        add(row,copy,0,55,1);
        TextView button=center(text(action,bold,14,t.onSoft));
        button.setBackground(bg(t.soft,t.line,19));
        add(row,button,77,38);space(row,3);
        tap(row,action+" · "+title,()->openService(url));add(body,row,-1,64);
    }
    void servers(){
        LinearLayout heading=line(false);
        add(heading,text("Servicios",display,26,t.ink),0,54,1);
        TextView version=field("version",center(text("",mono,13,t.em)));
        tap(version,"Abrir Debian",()->post("launch-linux","app","debian"));
        add(heading,version,-2,46);add(body,heading,-1,54);
        rule(body);
        serviceRow("\ue04b","Cámaras","3 Tapo · go2rtc","Abrir",CAMERA_URL);
        info("Panel local  ·  :7800","cameras");
        rule(body);
        serviceRow("\ue8ad","Recetas","WhatsApp · Impresora","Ver cola",QUEUE_URL);
        info("whatsapp-recetas","bridge");
        info("HP_Recetas","printer");
        info("Trabajos en cola","jobs");
        rule(body);
        space(body,9);LinearLayout tools=line(false);
        String[] toolsList={"btop","desktop","termux"};
        for(int i=0;i<3;i++){
            String key=toolsList[i];LinearLayout item=line(true);item.setGravity(Gravity.CENTER);item.setBackground(bg(t.paper,t.line,12));
            add(item,icon(new String[]{"\ue322","\ue30c","\ueb8e"}[i],23,t.em),34,32);
            String label=new String[]{"btop","X11","Termux"}[i];
            add(item,center(text(label,ui,14,t.ink)),-1,22);tap(item,label,()->post("launch-linux","app",key));
            if(i>0)space(tools,8);add(tools,item,0,68,1);
        }
        add(body,tools,-1,68);space(body,8);
        info("IP local","ip");info("Tiempo activo","uptime");
    }
    int brightnessNow(){
        return Settings.System.getInt(getContentResolver(),Settings.System.SCREEN_BRIGHTNESS,status.optInt("brightness",128));
    }
    void control(){
        mast();space(body,5);
        LinearLayout quick=line(false);
        Runnable[] actions={()->go(5),()->open(new Intent(this,ShadeActivity.class).putExtra("notifications",true)),this::cycle,()->go(4),()->open(new Intent(Settings.ACTION_SETTINGS))};
        for(int i=0;i<5;i++){
            TextView b=icon(new String[]{"\uf8c7","\ue7f5","\ueb37","\ue1bc","\ue8b8"}[i],24,t.ink);
            b.setBackground(bg(t.paper,t.rule,28));b.setElevation(dp(2));b.setOutlineSpotShadowColor(t.shadow);
            tap(b,new String[]{"Energía","Notificaciones","Apariencia","Fondos","Ajustes"}[i],actions[i]);
            if(i>0)add(quick,new Space(this),0,1,1);add(quick,b,50,50);
        }
        add(body,quick,-1,58);space(body,10);rule(body);space(body,12);
        connectivity();
        space(body,10);jump("\ue1bc","Fondos y apariencia",()->go(4));space(body,6);
        jump("\uf0a0","Batería y energía",()->go(5));space(body,10);
        info("Almacenamiento","storage");
    }
    void connectivity(){
        LinearLayout switches=line(false);
        for(String key:new String[]{"wifi","bluetooth"}){
            boolean wifi=key.equals("wifi");LinearLayout row=line(false);row.setGravity(Gravity.CENTER);
            row.setBackground(bg(t.paper,t.line,12));add(row,icon(wifi?"\ue63e":"\ue1a7",22,t.ink),30,44);
            String label=wifi?"Wi-Fi":"Bluetooth";add(row,text(label,ui,14,t.ink),-2,44);space(row,7);
            TextView dot=field(key+"Switch",text("",Typeface.DEFAULT,19,t.accent));dot.setPadding(dp(2),0,dp(2),0);
            add(row,dot,38,22);
            tap(row,label,()->{
                if(!status.has(key))return;
                boolean next=!status.optBoolean(key);
                request("toggle",json("kind",key,"enable",next),j->refresh());
            });
            row.setOnLongClickListener(v->{open(new Intent(wifi?Settings.ACTION_WIFI_SETTINGS:Settings.ACTION_BLUETOOTH_SETTINGS));return true;});
            if(!wifi)space(switches,8);add(switches,row,0,56,1);
        }
        add(body,switches,-1,58);space(body,12);
        brightness=slider("Brillo","\ue518",10,255,brightnessNow(),v->post("brightness","value",v));
        volume=slider("Volumen","\ue050",0,audio.getStreamMaxVolume(3),audio.getStreamVolume(3),v->post("volume","value",v));
    }
    SeekBar slider(String name,String glyph,int min,int max,int initial,Consumer<Integer> commit){
        rule(body);LinearLayout row=line(false);add(row,icon(glyph,23,t.ink),34,45);
        add(row,text(name,ui,14,t.ink),67,44);SeekBar bar=new SeekBar(this);bar.setMin(min);bar.setMax(max);
        bar.setContentDescription(name);
        LayerDrawable track=new LayerDrawable(new Drawable[]{
            bg(t.line,0,2),new ClipDrawable(bg(t.accent,0,2),Gravity.LEFT,ClipDrawable.HORIZONTAL)});
        track.setId(0,android.R.id.background);track.setId(1,android.R.id.progress);
        for(int i=0;i<2;i++){
            track.setLayerHeight(i,dp(4));
            track.setLayerGravity(i,Gravity.CENTER_VERTICAL|Gravity.FILL_HORIZONTAL);
        }
        bar.setProgressDrawable(track);bar.setPadding(dp(12),0,dp(12),0);
        bar.setSplitTrack(false);bar.setProgress(initial);
        GradientDrawable thumb=bg(t.accent,t.paper,12);thumb.setSize(dp(15),dp(15));bar.setThumb(thumb);bar.setThumbOffset(dp(7.5f));
        add(row,bar,0,48,1);TextView percent=center(text(Math.round(initial*100f/max)+"%",mono,14,t.ink));
        add(row,percent,47,44);add(body,row,-1,49);
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar b,int value,boolean user){percent.setText(Math.round(value*100f/max)+"%");}
            public void onStartTrackingTouch(SeekBar b){tracking=true;}
            public void onStopTrackingTouch(SeekBar b){tracking=false;commit.accept(b.getProgress());}
        });
        return bar;
    }
    void power(){
        add(body,text("Energía y sesión",display,24,t.ink),-1,60);info("Batería","battery");
        info("Memoria RAM","ram");info("Límite de carga","limit");put("limit","80 % · Magisk");
        TextView note=text("La carga se detiene al 80 % y se reanuda al bajar al 72 %.",ui,14,t.muted);
        note.setSingleLine(false);add(body,note,-1,78);
        jump("\ue899","Apagar pantalla",()->post("system","key","lock"));
    }
    private static final int PICK_WALL=31,PICK_PHOTO=32;
    private ArtEditor editor;
    private boolean savingWallpaper,readingArt;
    private String removing;
    private void catalog(){
        String saved=prefs.getString("library","");
        String[] custom=saved.isEmpty()?new String[0]:saved.split(",");
        ids=Arrays.copyOf(BUILTINS,BUILTINS.length+custom.length);
        names=Arrays.copyOf(TITLES,ids.length);
        for(int i=BUILTINS.length;i<ids.length;i++){
            String id=custom[i-BUILTINS.length];
            ids[i]=id;names[i]=prefs.getString("name_"+id,"Mi fondo");
        }
    }
    private void removeWall(String id){
        if(savingWallpaper||choice<BUILTINS.length||!ids[choice].equals(id)||choice==selected)return;
        if(!id.equals(removing)){removing=id;build();return;}
        removing=null;
        ArrayList<String> list=new ArrayList<>(Arrays.asList(ids).subList(BUILTINS.length,ids.length));
        list.remove(id);
        SharedPreferences.Editor change=prefs.edit().putString("library",TextUtils.join(",",list)).remove("name_"+id);
        for(int i=choice;i<ids.length-1;i++){
            change.putInt("raw"+i,prefs.getInt("raw"+(i+1),raw));
            change.putBoolean("dark"+i,prefs.getBoolean("dark"+(i+1),false));
        }
        change.remove("raw"+(ids.length-1)).remove("dark"+(ids.length-1));
        if(selected>choice)selected--;
        change.putInt("wall",selected).apply();
        catalog();sleeve=null;images.remove(id);choice=selected;
        io.execute(()->Artwork.file(this,id).delete());
        loadWall(choice);
    }
    void chooseImage(boolean photo){
        if(readingArt||savingWallpaper)return;
        Intent picker=new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("image/*")
            .addCategory(Intent.CATEGORY_OPENABLE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        picker.setPackage("com.android.documentsui");
        if(picker.resolveActivity(getPackageManager())==null)picker.setPackage(null);
        try{startActivityForResult(picker,photo?PICK_PHOTO:PICK_WALL);}
        catch(ActivityNotFoundException e){toast("No se encontró el selector de imágenes");}
    }
    @Override protected void onActivityResult(int code,int result,Intent data){
        super.onActivityResult(code,result,data);
        if((code!=PICK_WALL&&code!=PICK_PHOTO)||result!=RESULT_OK||data==null||data.getData()==null)return;
        boolean photo=code==PICK_PHOTO;
        Uri uri=data.getData();readingArt=true;
        io.execute(()->{
            try{
                Artwork selectedImage=Artwork.read(this,uri,photo);
                main.post(()->{
                    readingArt=false;
                    if(isDestroyed())return;
                    if(page!=(photo?6:4)){back=0;page=photo?6:4;choice=selected;}
                    editor=new ArtEditor(this,selectedImage,photo);build();
                });
            }catch(IOException|RuntimeException|OutOfMemoryError e){
                main.post(()->{readingArt=false;toast("No se pudo leer la imagen. Prueba con otra.");});
            }
        });
    }
    private Artwork originalAvatar(){
        Bitmap source=decode("neon",4);
        if(source==null)return null;
        int size=Math.round(source.getHeight()/1.772435f);
        Artwork a=new Artwork(Bitmap.createBitmap(source,Math.round(source.getWidth()*.671888f-size/2f),
            Math.round(source.getHeight()*.308964f-size/2f),size,size),"Perfil");
        a.original=true;return a;
    }
    private Artwork savedAvatar(){
        String id=prefs.getString("portrait","");
        Bitmap image=id.isEmpty()?null:Artwork.decode(this,id,1);
        Artwork a=image==null?originalAvatar():new Artwork(image,"Perfil");
        if(a!=null){
            a.zoom=prefs.getFloat("photoZoom",1);a.x=prefs.getFloat("photoX",.5f);a.y=prefs.getFloat("photoY",.5f);
            a.clamp(512,512);
        }
        return a;
    }
    void resetAvatar(){
        io.execute(()->{
            Artwork art=originalAvatar();
            main.post(()->{
                if(!isDestroyed()&&page==6&&editor!=null&&!editor.busy&&art!=null){
                    editor=new ArtEditor(this,art,true);build();
                }
            });
        });
    }
    void cancelEdit(){
        if(editor==null||editor.busy)return;
        boolean avatar=editor.photo;editor=null;
        if(avatar)go(back);else build();
    }
    void storeArt(ArtEditor draft,int accent,boolean dark){
        Artwork art=draft.art;
        io.execute(()->{
            try{
                Bitmap result=draft.photo?art.crop(512,512):art.crop(1080,1920);
                String id=draft.photo&&art.original?"":Artwork.save(this,draft.photo?art.source:result);
                main.post(()->{
                    if(isDestroyed()||editor!=draft){
                        if(!id.isEmpty())Artwork.file(this,id).delete();
                        return;
                    }
                    editor=null;
                    if(draft.photo){
                        String old=prefs.getString("portrait","");
                        prefs.edit().putString("portrait",id).putFloat("photoX",art.x).putFloat("photoY",art.y)
                            .putFloat("photoZoom",art.zoom).apply();
                        portrait=result;images.put("avatar",result);
                        if(!old.isEmpty())io.execute(()->Artwork.file(this,old).delete());
                        go(back);toast("Foto guardada");
                    }else{
                        String saved=prefs.getString("library","");
                        choice=ids.length;
                        prefs.edit().putString("library",saved.isEmpty()?id:saved+","+id)
                            .putString("name_"+id,art.name).putInt("raw"+choice,accent)
                            .putBoolean("dark"+choice,dark).apply();
                        catalog();images.put(id,result);t=paper(choice);build();
                        root.announceForAccessibility("Fondo agregado. Toca Equipar para usarlo");
                    }
                });
            }catch(IOException|RuntimeException|OutOfMemoryError e){
                main.post(()->{draft.busy=false;if(!isDestroyed()){build();toast("No se pudo guardar la imagen");}});
            }
        });
    }
    private void openProfile(){
        if(panel()){go(6);return;}
        if(readingArt)return;
        int origin=page;readingArt=true;
        io.execute(()->{
            Artwork art=savedAvatar();
            main.post(()->{
                readingArt=false;
                if(isDestroyed()||page!=origin||folded||editor!=null)return;
                if(art==null){go(6);return;}
                back=origin;page=6;editor=new ArtEditor(this,art,true);build();
            });
        });
    }
    void profile(){
        add(body,text("Foto de perfil",display,24,t.ink),-1,60);
        if(readingArt)return;
        readingArt=true;
        io.execute(()->{
            Artwork art=savedAvatar();
            main.post(()->{
                readingArt=false;
                if(!isDestroyed()&&page==6&&editor==null){
                    if(art==null)chooseImage(true);
                    else{editor=new ArtEditor(this,art,true);build();}
                }
            });
        });
    }
    void applyLocal(int n){
        if(savingWallpaper)return;
        String id=ids[n];savingWallpaper=true;
        put("apply","Aplicando…");
        io.execute(()->{
            try(InputStream in=new FileInputStream(Artwork.file(this,id))){
                android.app.WallpaperManager manager=getSystemService(android.app.WallpaperManager.class);
                int saved=manager.setStream(in,null,false,android.app.WallpaperManager.FLAG_SYSTEM|
                    android.app.WallpaperManager.FLAG_LOCK);
                if(saved<=0)throw new IOException();
                main.post(()->{
                    savingWallpaper=false;
                    selected=n;prefs.edit().putInt("wall",n).apply();t=paper(n);
                    if(isDestroyed())return;
                    if(page==4)go(back);else if(images.get(id)==null)loadWall(n);else build();
                    post("appearance","dark",t.dark);toast("Fondo · "+names[n]);
                });
            }catch(IOException|RuntimeException e){
                main.post(()->{savingWallpaper=false;put("apply","Equipar");toast("Android no pudo aplicar el fondo");});
            }
        });
    }
    Bitmap decode(String id,int sample){
        if(id.startsWith("local"))return Artwork.decode(this,id,sample);
        if(art==null)return null;
        try(InputStream in=art.open(id+".jpg")){
            BitmapFactory.Options opts=new BitmapFactory.Options();opts.inSampleSize=sample;
            return BitmapFactory.decodeStream(in,null,opts);
        }catch(IOException e){return null;}
    }
    Paper paper(int i){return Paper.selected(prefs,i,raw,mode);}
    void sample(Bitmap img,int i){
        if(i==1||prefs.contains("raw"+i))return;
        int[] score=new int[512],color=new int[512];int best=0;double light=0;
        for(int x=0;x<32;x++)for(int y=0;y<32;y++){
            int px=img.getPixel(x*img.getWidth()/32,y*img.getHeight()/32);
            int r=Color.red(px),g=Color.green(px),b=Color.blue(px);
            light+=r*.2126+g*.7152+b*.0722;
            int bin=(r>>5)*64+(g>>5)*8+(b>>5);
            int diff=Math.max(r,Math.max(g,b))-Math.min(r,Math.min(g,b));
            score[bin]+=1024+diff*diff;color[bin]=px;if(score[bin]>score[best])best=bin;
        }
        prefs.edit().putInt("raw"+i,color[best]).putBoolean("dark"+i,light/1024<133).apply();
    }
    void loadWall(int i){
        if(images.get(ids[i])!=null){t=paper(i);if(search==null)build();return;}
        if(!decoding.add(i))return;
        final String id=ids[i];
        io.execute(()->{
            Bitmap img=decode(id,i==2||i==3?2:1);
            if(img==null){
                main.post(()->{
                    decoding.remove(i);
                    if(isDestroyed()||i>=ids.length||!id.equals(ids[i]))return;
                    if(i==selected&&i>=BUILTINS.length){
                        selected=0;prefs.edit().putInt("wall",0).apply();loadWall(0);
                    }
                    if(page==4&&choice==i)build();
                    toast("No se pudo abrir el fondo");
                });
                return;
            }
            if(i<BUILTINS.length)sample(img,i);
            img.prepareToDraw();
            float factor=Math.min(1,180f/Math.min(img.getWidth(),img.getHeight()));
            Bitmap small=Bitmap.createScaledBitmap(img,Math.round(img.getWidth()*factor),Math.round(img.getHeight()*factor),true);
            small.prepareToDraw();
            main.post(()->{
                if(isDestroyed())return;
                decoding.remove(i);
                if(i>=ids.length||!id.equals(ids[i])||(i!=selected&&(page!=4||i!=choice)))return;
                images.put(id,img);
                if(i==selected){
                    sleeve=small;sleeveIndex=i;
                    Sheet mini=sheets.get(DOCK);
                    if(mini!=null&&mini.album!=null)mini.album.setImageBitmap(small);
                }
                if((page==4?choice:selected)==i){
                    t=paper(i);
                    backdrop();
                    if(page==4&&centerCard!=null)centerCard.setImageBitmap(img);
                    if(i==selected&&albumView!=null)albumView.setImageBitmap(img);
                    if(t.paper!=shownPaper&&search==null&&!tracking&&editor==null&&dragAxis==0)build();
                }
            });
        });
    }
    void cycle(){
        mode=(mode+1)%4;prefs.edit().putInt("mode",mode).apply();
        t=paper(page==4?choice:selected);build();toast("Apariencia · "+modes[mode]);
        post("appearance","dark",paper(selected).dark);
    }
    void move(int direction){
        if(savingWallpaper)return;
        removing=null;
        choice=(choice+direction+ids.length)%ids.length;
        for(int i=0;i<ids.length;i++)if(i!=selected&&i!=choice&&i!=(choice+1)%ids.length&&i!=(choice+ids.length-1)%ids.length)images.remove(ids[i]);
        step=direction;t=paper(choice);build();
        if(images.get(ids[choice])==null)loadWall(choice);
    }
    private void preview(String id,int sample){
        if(!pending.add(id))return;
        io.execute(()->{
            Bitmap bitmap=decode(id,sample);
            int preset=Arrays.asList(BUILTINS).indexOf(id);
            if(bitmap!=null&&preset>=0)sample(bitmap,preset);
            main.post(()->{
                pending.remove(id);
                if(isDestroyed()||page!=4||bitmap==null||images.get(id)!=null)return;
                previews.put(id,bitmap);
                View card=cards.get(id);
                if(card!=null){
                    ImageView img=(ImageView)((FrameLayout)card).getChildAt(0);
                    img.setImageBitmap(bitmap);Motion.enter(img,0,205);
                }
            });
        });
    }
    private void positionCard(View v,float offset,boolean animate){
        float scale=1-.28f*Math.min(1,Math.abs(offset)),alpha=1-.16f*Math.abs(offset);
        if(animate){
            Motion.to(v,Motion.OPEN).translationX(offset*stride).rotation(6.5f+2*offset)
                .scaleX(scale).scaleY(scale).alpha(alpha).start();
        }else{
            v.setTranslationX(offset*stride);v.setRotation(6.5f+2*offset);
            v.setScaleX(scale);v.setScaleY(scale);v.setAlpha(alpha);
        }
    }
    private void slideCards(HashMap<String,View> old){
        for(String id:cards.keySet()){
            View v=cards.get(id),from=old.remove(id);
            int side=(int)v.getTag();
            if(from==null){
                positionCard(v,side+step+drag/stride,false);v.setAlpha(0);
            }else{
                v.setTranslationX(from.getTranslationX());v.setRotation(from.getRotation());
                v.setScaleX(from.getScaleX());v.setScaleY(from.getScaleY());v.setAlpha(from.getAlpha());
            }
            positionCard(v,side,true);
        }
        for(View v:old.values())Motion.leave(root,v,-step*stride-drag,0,Motion.CLOSE);
        Motion.enter(root.getChildAt(root.getChildCount()-1),dp(6),Motion.CLOSE);
    }
    void equip(){
        final int n=choice;
        if(savingWallpaper||images.get(ids[n])==null)return;
        if(n==selected){go(back);return;}
        if(n>=BUILTINS.length){applyLocal(n);return;}
        selected=n;prefs.edit().putInt("wall",n).apply();t=paper(n);
        go(back);toast("Fondo · "+names[n]);
        request("wallpaper",json("id",ids[n],"dark",t.dark),j->{if(!j.optBoolean("android",true))toast("Revisa el fondo de Android");});
    }
    void cones(){
        
        LinearLayout top=line(false);top.setBackground(new Frame(true));top.setPadding(dp(7),0,dp(12),dp(4));
        button(top,"\ue5cd","Cerrar",()->go(back),45);add(top,text("Fondos",display,21,t.ink),0,48,1);
        TextView plus=center(text("＋ Agregar",bold,14,t.em));
        plus.setBackground(bg(t.paper,t.line,22));tap(plus,"Agregar fondo",()->chooseImage(false));
        add(top,plus,103,42);space(top,6);
        TextView modeLabel=center(text("◐  "+modes[mode],bold,14,t.onSoft));modeLabel.setBackground(bg(t.soft,t.line,22));
        tap(modeLabel,"Cambiar apariencia",this::cycle);add(top,modeLabel,107,42);
        place(top,Gravity.TOP,15,24,0,61);
        int width=Math.min(248,Math.round(getResources().getDisplayMetrics().widthPixels*.58f/density));
        int h=Math.round(width*368/248f);
        stride=dp(width*9/10);
        for(int direction:new int[]{-1,1,0}){
            int i=(choice+ids.length+direction)%ids.length;
            FrameLayout card=new FrameLayout(this);
            card.setBackground(bg(0xff15121f,i==selected?0xffffd56b:t.paper,4));card.setElevation(dp(8));
            final String id=ids[i];
            Bitmap bitmap=images.get(id);
            ImageView img=picture(bitmap!=null?bitmap:previews.get(id),2);
            if(direction==0)centerCard=img;
            if(bitmap==null&&previews.get(id)==null)preview(id,i==2||i==3?4:2);
            FrameLayout.LayoutParams artParams=new FrameLayout.LayoutParams(-1,-1);artParams.setMargins(dp(3),dp(3),dp(3),dp(3));
            card.addView(img,artParams);
            TextView stars=text("   ✦ ✦ ✦ ✦",display,16,0xfffcf5d9);
            stars.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,new int[]{0x00100c1a,0xcc100c1a}));
            card.addView(stars,new FrameLayout.LayoutParams(-1,dp(48),Gravity.BOTTOM));
            View rim=new View(this);rim.setBackground(bg(0,0xddffffff,4));
            card.addView(rim,-1,-1);rim.setTranslationX(dp(-8));rim.setTranslationY(dp(-8));card.setClipChildren(false);
            root.addView(card,new FrameLayout.LayoutParams(dp(width),dp(h),Gravity.CENTER));
            cards.put(id,card);card.setTag(direction);positionCard(card,direction,false);
            tap(card,names[i],()->{if(direction==0)equip();else move(direction);});
            card.setOnTouchListener(null);
        }
        if(choice>=BUILTINS.length){
            String id=ids[choice];LinearLayout palette=line(false);
            palette.setBackground(bg(t.paper,t.line,23));palette.setPadding(dp(12),0,dp(7),0);
            for(int color:new int[]{t.accent,t.soft,t.line,t.ink}){
                View dot=new View(this);dot.setBackground(bg(color,t.rule,12));add(palette,dot,20,20);space(palette,5);
            }
            add(palette,text(t.dark?"Oscuro":"Claro",bold,13,t.em),0,42,1);
            if(choice!=selected){
                boolean ask=id.equals(removing);
                TextView remove=center(text(ask?"Confirmar":"Quitar",bold,13,ask?t.onAccent:t.ink));
                remove.setBackground(bg(ask?t.accent:t.soft,t.line,20));
                tap(remove,ask?"Confirmar que se quite el fondo":"Quitar fondo",()->removeWall(id));
                add(palette,remove,89,38);
            }
            place(palette,Gravity.BOTTOM,53,0,104,48);
        }
        LinearLayout bottom=line(false);bottom.setPadding(dp(6),0,dp(6),dp(4));bottom.setBackground(new Frame(true));
        button(bottom,"\ue5cb","Anterior",()->move(-1),47);
        add(bottom,text(names[choice],display,20,t.ink),0,48,1);
        TextView apply=field("apply",center(text(savingWallpaper?"Aplicando…":selected==choice?"Equipado":"Equipar",bold,15,t.onAccent)));apply.setBackground(bg(t.accent,t.line,23));
        tap(apply,"Equipar fondo",this::equip);add(bottom,apply,109,42);button(bottom,"\ue5cc","Siguiente",()->move(1),46);
        place(bottom,Gravity.BOTTOM,15,0,28,64);
    }
    private void follow(float dx,float dy){
        if(dragAxis==2){
            drag=Math.max(0,dy)*.66f;
            cover.setTranslationY(drag);book.setTranslationY(drag);
        }else if(page==4){
            drag=Math.max(-stride,Math.min(stride,dx*.86f));
            for(View v:cards.values()){
                v.animate().cancel();
                positionCard(v,(int)v.getTag()+drag/stride,false);
            }
        }else if(leaf!=null){
            drag=dx*.32f;
            leaf.animate().cancel();leaf.setAlpha(1);leaf.setTranslationY(0);leaf.setTranslationX(drag);
        }
    }
    private void settle(){
        if(page==4){
            for(View v:cards.values())positionCard(v,(int)v.getTag(),true);
        }else if(!folded&&leaf!=null){
            Motion.to(leaf,Motion.CLOSE).translationX(0).start();
            Motion.to(cover,Motion.CLOSE).translationY(0).start();
            Motion.to(book,Motion.CLOSE).translationY(0).start();
        }
        drag=0;
    }
    @Override public boolean dispatchTouchEvent(MotionEvent e){
        float x=e.getRawX(),y=e.getRawY();
        if(panel()||editor!=null)return super.dispatchTouchEvent(e);
        int action=e.getActionMasked();
        if(action==MotionEvent.ACTION_DOWN){
            downX=x;downY=y;ignoreSwipe=false;dragAxis=0;
            touching=true;main.removeCallbacks(preparePage);
        }
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
            touching=false;schedulePages();
        }
        if(tracking||e.getPointerCount()>1)ignoreSwipe=true;
        float dx=x-downX,dy=y-downY;
        boolean horizontal=Math.abs(dx)>dp(12)&&Math.abs(dx)>Math.abs(dy)*1.5;
        boolean vertical=page!=4&&Math.abs(dy)>dp(14)&&Math.abs(dy)>Math.abs(dx)*1.6
            &&(folded||downY<cover.getTop()+dp(48));
        if(!ignoreSwipe&&dragAxis==0&&action==MotionEvent.ACTION_MOVE){
            if(horizontal||vertical){
                MotionEvent cancel=MotionEvent.obtain(e);cancel.setAction(MotionEvent.ACTION_CANCEL);
                super.dispatchTouchEvent(cancel);cancel.recycle();
                dragAxis=horizontal?1:dy>0&&downY>=dp(98)&&!folded?2:3;
            }else if(Math.abs(dy)>dp(12))ignoreSwipe=true;
        }
        if(dragAxis==0)return super.dispatchTouchEvent(e);
        if(action==MotionEvent.ACTION_MOVE&&!ignoreSwipe&&dragAxis!=3)follow(dx,dy);
        if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
            boolean commit=action==MotionEvent.ACTION_UP&&!ignoreSwipe;
            int axis=dragAxis;dragAxis=0;
            if(commit&&axis==1&&Math.abs(dx)>dp(54)){
                int dir=dx<0?1:-1;
                if(page==4&&!savingWallpaper)move(dir);
                else if(page==4)settle();
                else if(page>3)go(back);
                else if(!folded&&(page+dir<0||page+dir>3))settle();
                else go(Math.max(0,Math.min(3,page+dir)));
            }else if(commit&&axis!=1&&Math.abs(dy)>dp(60)){
                if(dy<0)go(folded?0:1);
                else if(downY<dp(98))open(new Intent(this,ShadeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION));
                else if(!folded){folded=true;build();}
            }else settle();
        }
        return true;
    }
}
