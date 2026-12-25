package os.eter.home;

import android.app.Notification;
import android.app.NotificationManager;
import android.os.Process;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import java.util.*;

/** Framework events only. Notification text stays in memory, never on disk or HTTP. */
public final class Notices extends NotificationListenerService {
    private static Notices service;
    private static Runnable observer;
    static Notices current(){return service;}
    static void observe(Runnable callback){observer=callback;}
    static void stop(Runnable callback){if(observer==callback)observer=null;}
    private static void changed(){if(observer!=null)observer.run();}

    private Popups popups;
    // Track FLAG_ONLY_ALERT_ONCE updates without storing their content.
    private final Set<String> known=new HashSet<>();
    @Override public void onListenerConnected(){
        service=this;
        if(popups==null)popups=new Popups(this);
        changed();
    }
    @Override public void onListenerDisconnected(){
        if(popups!=null){popups.destroy();popups=null;}
        known.clear();
        if(service==this){service=null;changed();}
    }
    @Override public void onDestroy(){onListenerDisconnected();super.onDestroy();}
    @Override public void onNotificationPosted(StatusBarNotification item,RankingMap map){
        changed();
        if(popups==null||!ownUser(item))return;
        Notification n=item.getNotification();
        boolean first=known.add(item.getKey());
        Ranking rank=new Ranking();
        if(summary(item)||!removable(item)||n.fullScreenIntent!=null||
            map==null||!map.getRanking(item.getKey(),rank)||!rank.matchesInterruptionFilter()||
            rank.getImportance()<NotificationManager.IMPORTANCE_DEFAULT||rank.isSuspended()||
            (rank.getSuppressedVisualEffects()&NotificationManager.Policy.SUPPRESSED_EFFECT_PEEK)!=0||
            getCurrentInterruptionFilter()!=INTERRUPTION_FILTER_ALL){
            popups.hide(item.getKey());return;
        }
        popups.post(item,first||(n.flags&Notification.FLAG_ONLY_ALERT_ONCE)==0);
    }
    @Override public void onNotificationRemoved(StatusBarNotification item){
        known.remove(item.getKey());
        if(popups!=null)popups.hide(item.getKey());
        changed();
    }
    @Override public void onInterruptionFilterChanged(int filter){
        if(popups!=null&&filter!=INTERRUPTION_FILTER_ALL)popups.clear();
    }
    static boolean ownUser(StatusBarNotification item){
        return Process.myUserHandle().equals(item.getUser())||item.getUserId()==-1;
    }

    static boolean removable(StatusBarNotification item){
        return item.isClearable()&&!item.isOngoing()&&
            (item.getNotification().flags&Notification.FLAG_FOREGROUND_SERVICE)==0;
    }
    static boolean summary(StatusBarNotification item){
        return (item.getNotification().flags&Notification.FLAG_GROUP_SUMMARY)!=0;
    }
    List<StatusBarNotification> snapshot(){
        StatusBarNotification[] all=getActiveNotifications();
        if(all==null)throw new IllegalStateException();
        Set<String> groups=new HashSet<>();
        List<StatusBarNotification> visible=new ArrayList<>();
        for(StatusBarNotification item:all){
            if(!ownUser(item))continue;
            if(!summary(item)&&item.isGroup())groups.add(item.getGroupKey());
            visible.add(item);
        }
        visible.removeIf(item->summary(item)&&groups.contains(item.getGroupKey()));
        visible.sort(Comparator.comparing((StatusBarNotification n)->!removable(n))
            .thenComparing(Comparator.comparingLong(StatusBarNotification::getPostTime).reversed()));
        return visible;
    }
}
