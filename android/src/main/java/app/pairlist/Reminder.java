package app.pairlist;
import android.app.*;
import android.content.*;
import android.os.Build;
import org.json.*;
import java.util.*;

public class Reminder extends BroadcastReceiver {
 static PendingIntent alarm(Context c,int id,String title){
  Intent i=new Intent(c,Reminder.class).setAction("app.pairlist.ALARM").putExtra("title",title).putExtra("id",id);
  return PendingIntent.getBroadcast(c,id,i,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
 }
 static synchronized void clear(Context c){
  sync(c,"[]");
  NotificationManager nm=c.getSystemService(NotificationManager.class);
  for(android.service.notification.StatusBarNotification n:nm.getActiveNotifications())
   if("task".equals(n.getTag()))nm.cancel("task",n.getId());
 }
 static synchronized void sync(Context c,String json){
  SharedPreferences prefs=c.getSharedPreferences("pair",0);
  AlarmManager am=c.getSystemService(AlarmManager.class);
  try{
   JSONArray old=new JSONArray(prefs.getString("tasks","[]")),tasks=new JSONArray(json);
   for(int i=0;i<old.length();i++)am.cancel(alarm(c,old.getJSONObject(i).getInt("id"),""));
   prefs.edit().putLong("version",prefs.getLong("version",0)+1).putString("tasks",json).apply();
   Set<String> seenIds=prefs.getStringSet("seenIds",Collections.emptySet());
   Set<String> active=new HashSet<>();
   SharedPreferences.Editor edit=prefs.edit();
   if(!prefs.contains("seenIds")){
    for(String key:prefs.getAll().keySet())if(key.startsWith("notice:"))edit.remove(key);
   }
   for(int i=0;i<tasks.length();i++){
    JSONObject t=tasks.getJSONObject(i);
    if(t.optBoolean("notice")){
     int id=t.getInt("id");
     String seen="notice:"+prefs.getString("server","")+":"+id;
     if(seenIds.contains(seen)||prefs.getBoolean(seen,false))active.add(seen);
     else if(c.getSystemService(NotificationManager.class).areNotificationsEnabled()){
      show(c,id,t.getString("title"));
      active.add(seen);
     }
     continue;
    }
    long at=t.getLong("alarm");
    if(at<=System.currentTimeMillis())continue;
    PendingIntent pi=alarm(c,t.getInt("id"),t.getString("title"));
    if(Build.VERSION.SDK_INT<31||am.canScheduleExactAlarms())am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pi);
    else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,at,pi);
   }
   edit.putStringSet("seenIds",active).apply();
  }catch(JSONException ignored){}
 }
 public void onReceive(Context c,Intent i){
  if(!"app.pairlist.ALARM".equals(i.getAction())){
   sync(c,c.getSharedPreferences("pair",0).getString("tasks","[]"));return;
  }
  show(c,i.getIntExtra("id",0),i.getStringExtra("title"));
 }
 static void show(Context c,int id,String title){
  NotificationManager nm=c.getSystemService(NotificationManager.class);
  nm.createNotificationChannel(new NotificationChannel("tasks","Pairlist",NotificationManager.IMPORTANCE_HIGH));
  PendingIntent open=PendingIntent.getActivity(c,0,new Intent(c,Main.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE);
  nm.notify("task",id,new Notification.Builder(c,"tasks").setContentTitle("Pairlist")
   .setSmallIcon(android.R.drawable.ic_popup_reminder).setContentText(title)
   .setVisibility(Notification.VISIBILITY_PRIVATE).setContentIntent(open).setAutoCancel(true).build());
 }
}
