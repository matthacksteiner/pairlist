package app.pairlist;

import android.app.*;
import android.content.*;
import android.os.*;
import java.io.IOException;
import org.json.*;

public class Live extends Service {
 private Sync.Client client;
 private Thread worker;
 static void disable(Context c){
  c.getSharedPreferences("pair",0).edit().putBoolean("live",false).apply();
  c.stopService(new Intent(c,Live.class));
 }
 public IBinder onBind(Intent intent){return null;}
 public int onStartCommand(Intent intent,int flags,int startId){
  SharedPreferences prefs=getSharedPreferences("pair",0);
  boolean de=prefs.getString("language",java.util.Locale.getDefault().getLanguage()).equals("de");
  NotificationManager nm=getSystemService(NotificationManager.class);
  nm.createNotificationChannel(new NotificationChannel("live","Pairlist Live",NotificationManager.IMPORTANCE_LOW));
  PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,Main.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE);
  PendingIntent off=PendingIntent.getBroadcast(this,0,new Intent(this,Stop.class),PendingIntent.FLAG_IMMUTABLE);
  // A sticky restart from the background may not enter the foreground (Android 12+).
  try{
   startForeground(1,new Notification.Builder(this,"live").setSmallIcon(android.R.drawable.ic_popup_sync)
     .setContentTitle("Pairlist Live").setContentIntent(open).setOngoing(true)
     .setContentText(de?"Aufgaben werden synchronisiert":"Syncing tasks")
     .addAction(new Notification.Action.Builder(null,de?"Beenden":"Stop",off).build()).build());
  }catch(IllegalStateException|SecurityException e){stopSelf();return START_NOT_STICKY;}
  if(!prefs.getBoolean("live",false)){stopSelf();return START_NOT_STICKY;}
  if(client!=null&&client.current())return START_STICKY;
  cancel();
  client=new Sync.Client(this);
  Sync.Client run=client;
  worker=new Thread(()->listen(run,startId),"Pairlist-live");
  worker.start();
  return START_STICKY;
 }
 private void listen(Sync.Client run,int startId){
  String cursor="";
  int retry=1;
  try{
   while(run.current()&&run.prefs.getBoolean("live",false)){
    try{
     long start=SystemClock.elapsedRealtime();
     String next=new JSONObject(run.post("wait",cursor)).getString("cursor");
     // A timed-out wait returns the same cursor: nothing changed, skip the refresh.
     if(!next.equals(cursor))run.update();
     cursor=next;
     retry=1;
     Thread.sleep(Math.max(0,1000-(SystemClock.elapsedRealtime()-start)));
    }catch(Sync.Unauthorized e){break;}
    catch(IOException|JSONException e){
     Thread.sleep(retry*1000L);
     retry=Math.min(60,retry*2);
    }
   }
   run.expired();
   stopSelf(startId);
  }catch(InterruptedException ignored){Thread.currentThread().interrupt();}
 }
 private void cancel(){
  if(client!=null)client.cancel();
  if(worker!=null)worker.interrupt();
 }
 public void onDestroy(){cancel();super.onDestroy();}
 public static class Stop extends BroadcastReceiver{
  public void onReceive(Context c,Intent intent){disable(c);}
 }
}
