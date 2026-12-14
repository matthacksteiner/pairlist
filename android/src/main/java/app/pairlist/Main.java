package app.pairlist;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.webkit.*;
import android.widget.*;

public class Main extends Activity {
 WebView web;
 SharedPreferences prefs;
 String server;
 Documents documents;
 boolean trusted(){return !isDestroyed()&&!isFinishing()&&web!=null&&(server+"/").equals(web.getUrl())&&server.equals(prefs.getString("server",""));}
 protected void onActivityResult(int request,int code,Intent data){
  super.onActivityResult(request,code,data);
  if(documents!=null&&(request==20||request==21))documents.result(request,code,data);
 }
 void liveMode(boolean on){
  if(!trusted())return;
  if(!on){Live.disable(this);return;}
  if(!Sync.signedIn(this,server))return;
  if(Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=android.content.pm.PackageManager.PERMISSION_GRANTED){
   requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},2);return;
  }
  prefs.edit().putBoolean("live",true).apply();
  try{startForegroundService(new Intent(this,Live.class));}
  catch(IllegalStateException|SecurityException e){Live.disable(this);}
 }
 public void onCreate(Bundle b){
  super.onCreate(b);
  prefs=getSharedPreferences("pair",0);
  server=prefs.getString("server","");
  if(server.isEmpty()) choose(); else open();
 }
 String tr(String en,String de){
  return prefs.getString("language",java.util.Locale.getDefault().getLanguage()).equals("de")?de:en;
 }
 void choose(){
  EditText field=new EditText(this);
  field.setHint("https://tasks.example.org");
  field.setText(server);
  new AlertDialog.Builder(this).setTitle(tr("Your Pairlist server","Dein Pairlist-Server")).setView(field)
   .setMessage(tr("Only connect to your own trusted server.","Verbinde dich nur mit deinem eigenen Server."))
   .setPositiveButton(tr("Connect","Verbinden"),(d,w)->{
    // Match WebView's canonical URL (lowercase host, no default port), or trusted() never matches.
    String s=field.getText().toString().trim().replaceAll("/+$","").toLowerCase(java.util.Locale.ROOT).replaceFirst("^(https://[^/]+):443$","$1");
    if(!s.matches("https://[a-zA-Z0-9.-]+(:[0-9]+)?")&&!s.equals("http://127.0.0.1:3847")){
     Toast.makeText(this,tr("Enter an HTTPS origin without a path","Gib eine HTTPS-Adresse ohne Pfad ein"),Toast.LENGTH_LONG).show();
     choose();return;
    }
    if(!server.equals(s))Sync.changeServer(this,s);
    recreate();
   }).setNegativeButton(tr("Cancel","Abbrechen"),null).setOnDismissListener(d->{if(web==null&&prefs.getString("server","").isEmpty())finish();}).show();
 }
 void open(){
  Sync.schedule(this);
  web=new WebView(this);
  web.setOnApplyWindowInsetsListener((v,i)->{
   v.setPadding(i.getSystemWindowInsetLeft(),i.getSystemWindowInsetTop(),i.getSystemWindowInsetRight(),i.getSystemWindowInsetBottom());return i;
  });
  setContentView(web);
  web.getSettings().setJavaScriptEnabled(true);
  web.getSettings().setDomStorageEnabled(true);
  web.getSettings().setAllowFileAccess(false);
  web.getSettings().setAllowContentAccess(false);
  documents=new Documents(this);web.setWebChromeClient(documents);
  web.setWebViewClient(new WebViewClient(){
   public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){return !r.getUrl().toString().equals(server+"/");}
   public void onReceivedError(WebView w,WebResourceRequest r,WebResourceError e){
    if(r.isForMainFrame()&&!isFinishing())choose();
   }
   public void onPageFinished(WebView w,String url){CookieManager.getInstance().flush();if(prefs.getBoolean("live",false))liveMode(true);}
  });
  web.addJavascriptInterface(new Object(){
   @JavascriptInterface public void language(String lang){prefs.edit().putString("language",lang).apply();}
   @JavascriptInterface public void changeServer(){runOnUiThread(()->choose());}
   @JavascriptInterface public void sync(String json){runOnUiThread(()->{
    if(!trusted())return;
    if(Sync.applyFromWeb(Main.this,server,json))Sync.refreshThrottled(Main.this);
   });}
   @JavascriptInterface public void invalidate(){runOnUiThread(()->{
    if(trusted())Sync.invalidate(Main.this,server);
   });}
   @JavascriptInterface public void live(boolean on){runOnUiThread(()->liveMode(on));}
   @JavascriptInterface public boolean isLive(){return prefs.getBoolean("live",false);}
   @JavascriptInterface public void saveFile(String name,String base64){documents.save(name,base64);}
   @JavascriptInterface public void enable(){runOnUiThread(()->permissions());}
  },"PairAndroid");
  web.loadUrl(server+"/");
 }
 void permissions(){
  if(Build.VERSION.SDK_INT>=33&&checkSelfPermission("android.permission.POST_NOTIFICATIONS")!=android.content.pm.PackageManager.PERMISSION_GRANTED){
   requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"},1);return;
  }
  if(Build.VERSION.SDK_INT>=31&&!getSystemService(AlarmManager.class).canScheduleExactAlarms()){
   startActivity(new Intent(android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:"+getPackageName())));return;
  }
  Toast.makeText(this,tr("Reminders enabled","Benachrichtigungen aktiviert"),Toast.LENGTH_SHORT).show();
 }
 public void onRequestPermissionsResult(int code,String[] p,int[] results){
  super.onRequestPermissionsResult(code,p,results);
  if(results.length>0&&results[0]==0){if(code==2)liveMode(true);else permissions();}
 }
 protected void onResume(){super.onResume();if(web!=null){web.onResume();Sync.refresh(this);if(prefs.getBoolean("live",false))liveMode(true);}}
 protected void onPause(){if(web!=null){web.onPause();CookieManager.getInstance().flush();}super.onPause();}
 protected void onDestroy(){if(documents!=null)documents.cancel();if(web!=null)web.destroy();super.onDestroy();}
}
