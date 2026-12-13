package app.pairlist;

import android.app.job.*;
import android.content.*;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Base64;
import android.webkit.CookieManager;
import org.json.*;
import java.net.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public class Sync extends JobService {
 private static final int WIDGET_JOB=8;
 private static final long REFRESH_INTERVAL=30000;
 private static final Handler MAIN=new Handler(Looper.getMainLooper());
 private static final Object WIDGET_FETCH=new Object();
 private static volatile long generation;
 // Widget job and throttle state are owned by the main thread.
 private static boolean widgetJobRunning,widgetRefreshRequested,trailingRefresh;
 private static long nextRefresh;
 static void schedule(Context c){
  JobScheduler scheduler=c.getSystemService(JobScheduler.class);
  if(scheduler.getPendingJob(7)==null)scheduler.schedule(new JobInfo.Builder(7,new ComponentName(c,Sync.class))
   .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(900000).setPersisted(true).build());
 }
 static void refreshThrottled(Context c){
  if(!Widget.installed(c))return;
  long now=SystemClock.elapsedRealtime();
  if(now>=nextRefresh&&!trailingRefresh){
   nextRefresh=now+REFRESH_INTERVAL;
   refresh(c);
  }else if(!trailingRefresh){
   Context context=c.getApplicationContext();
   trailingRefresh=true;
   MAIN.postDelayed(()->{
    trailingRefresh=false;
    nextRefresh=SystemClock.elapsedRealtime()+REFRESH_INTERVAL;
    refresh(context);
   },nextRefresh-now);
  }
 }
 static void refresh(Context c){
  if(!Widget.installed(c))return;
  if(widgetJobRunning){widgetRefreshRequested=true;return;}
  JobScheduler scheduler=c.getSystemService(JobScheduler.class);
  if(scheduler.getPendingJob(WIDGET_JOB)==null)scheduler.schedule(new JobInfo.Builder(WIDGET_JOB,new ComponentName(c,Sync.class))
   .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).build());
 }
 private static String cookie(String server){
  if(!server.startsWith("https://")&&!server.equals("http://127.0.0.1:3847"))return null;
  String cookies=CookieManager.getInstance().getCookie(server+"/");
  if(cookies!=null)for(String part:cookies.split(";")){
   if(part.trim().matches("pair=[a-f0-9]+"))return part.trim();
  }
  return null;
 }
 private static String fingerprint(String cookie){
  try{
   return Base64.encodeToString(MessageDigest.getInstance("SHA-256")
    .digest(cookie.getBytes(StandardCharsets.UTF_8)),Base64.NO_WRAP);
  }catch(NoSuchAlgorithmException e){throw new AssertionError(e);}
 }
 private static String revokedCookieKey(String server){return "revokedCookie:"+server;}
 private static String session(SharedPreferences prefs,String server){
  String cookie=cookie(server);
  String revoked=prefs.getString(revokedCookieKey(server),null);
  return cookie!=null&&revoked!=null&&revoked.equals(fingerprint(cookie))?null:cookie;
 }
 static boolean signedIn(Context c,String server){
  return session(c.getSharedPreferences("pair",0),server)!=null;
 }
 static synchronized boolean applyFromWeb(Context c,String server,String json){
  SharedPreferences prefs=c.getSharedPreferences("pair",0);
  if(!server.equals(prefs.getString("server","")))return false;
  if(session(prefs,server)==null){clear(c);return false;}
  Reminder.sync(c,json);
  return true;
 }
 static synchronized void invalidate(Context c,String server){
  SharedPreferences prefs=c.getSharedPreferences("pair",0);
  if(!server.equals(prefs.getString("server","")))return;
  String cookie=cookie(server);
  if(cookie!=null)prefs.edit().putString(revokedCookieKey(server),fingerprint(cookie)).apply();
  clear(c);
 }
 static synchronized void changeServer(Context c,String server){
  c.getSharedPreferences("pair",0).edit().putString("server",server).apply();
  clear(c);
 }
 private static void clear(Context c){
  generation++;
  Live.disable(c);
  Reminder.clear(c);
  Widget.draw(c,null);
 }
 static class Unauthorized extends IOException {}
 static final class Client {
  final Context context;
  final SharedPreferences prefs;
  final String server,cookie;
  final long startedGeneration;
  volatile boolean cancelled;
  volatile HttpURLConnection active;
  Client(Context c){
   context=c.getApplicationContext();
   prefs=c.getSharedPreferences("pair",0);
   synchronized(Sync.class){
    server=prefs.getString("server","");
    cookie=session(prefs,server);
    startedGeneration=generation;
   }
  }
  boolean current(){
   return !cancelled&&startedGeneration==generation&&cookie!=null
    &&server.equals(prefs.getString("server",""))&&cookie.equals(session(prefs,server));
  }
  void cancel(){
   cancelled=true;
   HttpURLConnection conn=active;
   if(conn!=null)new Thread(conn::disconnect).start();
  }
  String post(String action,String cursor)throws IOException,JSONException{
   if(!current())throw new Unauthorized();
   HttpURLConnection conn=(HttpURLConnection)new URL(server+"/api").openConnection();
   active=conn;
   try{
    if(!current())throw new Unauthorized();
    conn.setInstanceFollowRedirects(false);
    conn.setConnectTimeout(12000);
    conn.setReadTimeout(cursor==null?15000:40000);
    conn.setRequestMethod("POST");
    conn.setDoOutput(true);
    conn.setRequestProperty("Cookie",cookie);
    conn.setRequestProperty("Content-Type","application/json");
    conn.setRequestProperty("X-Pairlist","1");
    JSONObject body=new JSONObject().put("action",action).put("cursor",cursor);
    try(OutputStream out=conn.getOutputStream()){out.write(body.toString().getBytes(StandardCharsets.UTF_8));}
    int status=conn.getResponseCode();
    if(status==401)throw new Unauthorized();
    if(status!=200)throw new IOException();
    try(Reader in=new InputStreamReader(conn.getInputStream(),StandardCharsets.UTF_8)){
     StringBuilder data=new StringBuilder();
     char[] buf=new char[4096];
     int n;
     while((n=in.read(buf))!=-1){
      if(data.length()+n>8388608)throw new IOException();
      data.append(buf,0,n);
     }
     return data.toString();
    }
   }finally{active=null;conn.disconnect();}
  }
  void update()throws IOException,JSONException{
   long version=prefs.getLong("version",0);
   String data=new JSONArray(post("mobile",null)).toString();
   synchronized(Sync.class){
    synchronized(Reminder.class){
     if(current()&&version==prefs.getLong("version",0))Reminder.sync(context,data);
    }
   }
   if(Widget.installed(context)){
    // Keep requests and draws in order across Live and both jobs.
    synchronized(WIDGET_FETCH){
     JSONArray rows=new JSONArray(post("widget",null));
     synchronized(Sync.class){
      if(current())Widget.draw(context,rows);
     }
    }
   }
  }
  void expired(){
   synchronized(Sync.class){
    if(cancelled||startedGeneration!=generation||!server.equals(prefs.getString("server","")))return;
    String latest=cookie(server);
    if(latest==null){clear(context);return;}
    if(cookie!=null&&cookie.equals(latest))invalidate(context,server);
   }
  }
 }
 final android.util.SparseArray<Client> jobs=new android.util.SparseArray<>();
 public boolean onStopJob(JobParameters p){
  Client client=jobs.get(p.getJobId());
  jobs.remove(p.getJobId());
  if(client!=null)client.cancel();
  if(p.getJobId()==WIDGET_JOB){widgetJobRunning=false;widgetRefreshRequested=false;}
  return true;
 }
 public boolean onStartJob(JobParameters p){
  Client client=new Client(this);
  if(client.cookie==null){client.expired();return false;}
  if(p.getJobId()==WIDGET_JOB)widgetJobRunning=true;
  runJob(p,client);
  return true;
 }
 private void runJob(JobParameters p,Client client){
  jobs.put(p.getJobId(),client);
  new Thread(()->{
   boolean retry=false;
   try{client.update();}
   catch(Unauthorized e){client.expired();}
   catch(IOException|JSONException e){retry=true;}
   boolean reschedule=retry;
   MAIN.post(()->{
    if(jobs.get(p.getJobId())!=client)return;
    if(p.getJobId()==WIDGET_JOB){
     boolean refreshAgain=widgetRefreshRequested;
     widgetRefreshRequested=false;
     if(refreshAgain&&!reschedule){
      Client next=new Client(this);
      if(next.cookie!=null){runJob(p,next);return;}
     }
     widgetJobRunning=false;
    }
    jobs.remove(p.getJobId());
    jobFinished(p,reschedule);
   });
  }).start();
 }
}
