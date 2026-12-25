package os.eter.home;

import android.app.*;
import android.content.*;
import android.content.pm.*;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.provider.Settings;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.view.*;
import android.widget.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

/** All content is scoped to the unlocked, visible sheet. */
final class Inbox {
    private final ShadeActivity a;
    private final Runnable listener=this::changed, refresh=this::read;
    private final SimpleDateFormat time=new SimpleDateFormat("HH:mm",Locale.ROOT);
    private final ExecutorService worker=Executors.newSingleThreadExecutor();
    private boolean active,ready,confirm,loading,dirty;
    private int limit=20;
    private String filter;
    private List<StatusBarNotification> items=Collections.emptyList();
    private final Map<String,Drawable.ConstantState> icons=new HashMap<>();
    private final Map<String,String> labels=new HashMap<>();

    Inbox(ShadeActivity shade){a=shade;}
    private boolean unlocked(){return !a.getSystemService(KeyguardManager.class).isKeyguardLocked();}
    void attach(){
        active=true;Notices.observe(listener);read();
    }
    void detach(){
        active=false;Notices.stop(listener);a.main.removeCallbacks(refresh);
        items=Collections.emptyList();ready=false;confirm=false;
        a.clearNotices();
    }
    void destroy(){worker.shutdownNow();}
    private void changed(){
        if(!active)return;
        if(!a.main.hasCallbacks(refresh))a.main.postDelayed(refresh,140);
    }
    private void read(){
        if(!active||!unlocked())return;
        if(loading){dirty=true;return;}
        Notices service=Notices.current();
        if(service==null){ready=false;items=Collections.emptyList();a.renderNotices();return;}
        loading=true;
        worker.execute(()->{
            List<StatusBarNotification> result;
            try{result=service.snapshot();}catch(RuntimeException unavailable){result=null;}
            final List<StatusBarNotification> snapshot=result;
            a.main.post(()->{
                loading=false;
                if(!active||!unlocked())return;
                if(service==Notices.current()){
                    ready=snapshot!=null;
                    items=ready?snapshot:Collections.emptyList();
                    confirm=false;a.renderNotices();
                }
                if(dirty){dirty=false;changed();}
            });
        });
    }
    void reset(){filter=null;limit=20;confirm=false;}
    boolean clearFilter(){
        if(filter==null)return false;
        reset();a.renderNotices();a.resetScroll();return true;
    }
    private void select(String pkg){
        reset();filter=pkg;a.renderNotices();a.resetScroll();
    }
    private void remove(List<StatusBarNotification> selection){
        Notices n=Notices.current();
        if(n==null||!unlocked())return;
        ArrayList<String> keys=new ArrayList<>();
        for(StatusBarNotification item:selection)
            if(Notices.removable(item))keys.add(item.getKey());
        if(keys.isEmpty())return;
        try{n.cancelNotifications(keys.toArray(new String[0]));}
        catch(RuntimeException e){a.toast("No se pudo descartar el aviso");}
        changed();
    }
    private void launch(StatusBarNotification item){
        if(!unlocked())return;
        Notification n=item.getNotification();
        if(n.contentIntent==null){
            Intent intent=a.getPackageManager().getLaunchIntentForPackage(item.getPackageName());
            if(intent==null){a.toast("Este aviso no tiene acción");return;}
            a.open(intent);a.finish();return;
        }
        try{
            n.contentIntent.send();
            if((n.flags&Notification.FLAG_AUTO_CANCEL)!=0)remove(Collections.singletonList(item));
            a.finish();
        }catch(PendingIntent.CanceledException|SecurityException ex){
            a.toast("El aviso ya no está disponible");changed();
        }
    }
    private String label(String pkg){
        if(!labels.containsKey(pkg)){
            PackageManager pm=a.getPackageManager();
            try{
                ApplicationInfo info=pm.getApplicationInfo(pkg,0);
                labels.put(pkg,info.loadLabel(pm).toString());
                Drawable icon=info.loadIcon(pm);
                if(icon!=null)icons.put(pkg,icon.getConstantState());
            }catch(PackageManager.NameNotFoundException|RuntimeException ex){labels.put(pkg,pkg);}
        }
        return labels.get(pkg);
    }
    static String extra(Bundle b,String... keys){
        if(b==null)return "";
        for(String key:keys){
            try{
                CharSequence value=b.getCharSequence(key);
                if(!TextUtils.isEmpty(value))return value.subSequence(0,Math.min(value.length(),600)).toString().trim();
            }catch(RuntimeException ignored){}
        }
        return "";
    }
    private LinearLayout card(StatusBarNotification item,boolean compact){
        Paper t=a.t;
        String pkg=item.getPackageName(),app=label(pkg);
        Bundle data=item.getNotification().extras;
        String title=extra(data,Notification.EXTRA_TITLE,Notification.EXTRA_TITLE_BIG);
        String message=extra(data,Notification.EXTRA_BIG_TEXT,Notification.EXTRA_TEXT,Notification.EXTRA_SUB_TEXT);
        if(title.isEmpty()){title=message.isEmpty()?app:message;message="";}
        LinearLayout card=a.line(false),copy=a.line(true),meta=a.line(false);
        card.setBackground(a.bg(compact?t.paper:t.soft,compact?t.rule:t.line,12));
        card.setPadding(a.dp(2),a.dp(compact?5:10),a.dp(2),a.dp(compact?5:10));
        Drawable.ConstantState icon=icons.get(pkg);
        View mark;
        if(icon==null)mark=a.icon("\ue7f5",24,t.onSoft);
        else{
            ImageView img=new ImageView(a);img.setImageDrawable(icon.newDrawable());
            int pad=a.dp(9);img.setPadding(pad,pad,pad,pad);mark=img;
        }
        if(!compact)a.tap(mark,"Filtrar por "+app,()->select(pkg));
        a.add(card,mark,48,48);
        int ink=compact?t.ink:t.onSoft;
        int secondary=Paper.textOn(t.muted,compact?t.paper:t.soft,4.5);
        a.add(meta,a.text(app,a.ui,12,secondary),0,18,1);
        a.add(meta,a.text(time.format(new Date(item.getPostTime())),a.mono,11,secondary),-2,18);
        a.add(copy,meta,-1,18);
        TextView headline=a.text(title,a.bold,15,ink);
        if(!compact){headline.setSingleLine(false);headline.setMaxLines(2);}
        a.add(copy,headline,-1,compact?22:-2);
        if(!compact&&!message.isEmpty()&&!message.equals(title)){
            TextView detail=a.text(message,a.ui,13,ink);
            detail.setSingleLine(false);detail.setMaxLines(3);
            detail.setEllipsize(TextUtils.TruncateAt.END);
            a.space(copy,3);a.add(copy,detail,-1,-2);
        }
        a.add(card,copy,0,-2,1);
        if(compact)a.add(card,a.icon("\ue5cc",22,t.em),36,44);
        else if(Notices.removable(item)){
            TextView close=a.icon("\ue5cd",20,ink);
            a.tap(close,"Descartar aviso de "+app,()->remove(Collections.singletonList(item)));
            a.add(card,close,44,46);
        }else a.add(card,a.icon("\ue899",17,secondary),44,44);
        a.tap(card,compact?"Ver notificaciones":app+" · "+title+" · "+message,
            ()->{if(compact)a.showNotes(true);else launch(item);});
        return card;
    }
    void render(LinearLayout list,boolean reading,TextView count){
        Paper t=a.t;
        list.removeAllViews();
        if(!active||!unlocked())return;
        if(!reading){
            count.setText(!ready?"–":items.size()>99?"99+":String.valueOf(items.size()));
            count.setContentDescription(items.size()+" avisos");
            if(!items.isEmpty()){a.space(list,7);a.add(list,card(items.get(0),true),-1,-2);}
            return;
        }
        List<StatusBarNotification> group=new ArrayList<>();
        int removable=0;
        for(StatusBarNotification n:items){
            if(filter!=null&&!filter.equals(n.getPackageName()))continue;
            group.add(n);
            if(Notices.removable(n))removable++;
        }
        LinearLayout title=a.line(false);
        a.add(title,a.text("Notificaciones",a.display,24,t.ink),0,50,1);
        if(removable>0){
            TextView clear=a.center(a.text("Limpiar",a.bold,14,t.em));
            clear.setBackground(a.bg(t.wash,t.line,20));
            a.tap(clear,"Limpiar avisos descartables",()->{confirm=!confirm;a.renderNotices();});
            a.add(title,clear,86,40);
        }
        a.add(list,title,-1,61);
        if(!ready){
            boolean allowed=a.getSystemService(NotificationManager.class)
                .isNotificationListenerAccessGranted(new ComponentName(a,Notices.class));
            a.add(list,a.text(allowed?"Conectando con Android…":"Activa el acceso de .eter en Android",a.ui,15,t.muted),-1,46);
            TextView settings=a.center(a.text("Acceso a notificaciones",a.bold,15,t.em));
            settings.setBackground(a.bg(t.soft,t.line,12));
            a.tap(settings,"Acceso a notificaciones",()->a.open(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)));
            a.add(list,settings,-1,46);return;
        }
        if(filter!=null){
            LinearLayout line=a.line(false);
            a.add(line,a.text(label(filter),a.bold,15,t.ink),0,44,1);
            TextView all=a.center(a.text("Ver todas",a.ui,14,t.em));
            a.tap(all,"Ver todas",this::clearFilter);a.add(line,all,85,44);
            a.add(list,line,-1,45);a.rule(list);a.space(list,9);
        }
        if(confirm&&removable>0){
            LinearLayout actions=a.line(false);
            a.add(actions,a.text("¿Limpiar "+removable+(removable==1?" aviso?":" avisos?"),a.ui,14,t.ink),0,44,1);
            TextView cancel=a.center(a.text("Cancelar",a.ui,14,t.ink));
            a.tap(cancel,"Cancelar",()->{confirm=false;a.renderNotices();});a.add(actions,cancel,82,44);
            TextView yes=a.center(a.text("Limpiar",a.bold,14,t.onAccent));yes.setBackground(a.bg(t.accent,0,12));
            a.tap(yes,"Confirmar",()->{confirm=false;remove(group);});a.add(actions,yes,78,44);
            a.add(list,actions,-1,55);a.space(list,7);
        }
        if(group.isEmpty()){
            a.add(list,a.icon("\ue7f5",34,t.em),-1,60);
            a.add(list,a.center(a.text("Todo al día.",a.ui,16,t.muted)),-1,38);a.space(list,24);
        }
        boolean pinned=false;
        int shown=0;
        for(StatusBarNotification n:group){
            if(shown++>=limit){
                TextView more=a.center(a.text("Mostrar más",a.bold,15,t.em));
                a.tap(more,"Mostrar más",()->{limit+=20;a.renderNotices();});
                a.add(list,more,-1,48);break;
            }
            if(!pinned&&!Notices.removable(n)){
                pinned=true;a.rule(list);a.add(list,a.text("En curso",a.bold,14,t.em),-1,37);
            }
            a.add(list,card(n,false),-1,-2);a.space(list,9);
        }
    }
}
