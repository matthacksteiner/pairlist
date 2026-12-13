package app.pairlist;
import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.util.Base64;
import android.webkit.*;
import android.widget.Toast;
import java.io.*;

final class Documents extends WebChromeClient {
 private static final int OPEN=20,SAVE=21,LIMIT=5*1024*1024;
 private final Main host;
 private ValueCallback<Uri[]> upload;
 private byte[] pending;
 Documents(Main activity){host=activity;}
 private void error(){
  host.runOnUiThread(()->Toast.makeText(host,host.tr("File unavailable or over 5 MiB","Datei nicht verfügbar oder größer als 5 MiB"),Toast.LENGTH_LONG).show());
 }
 public boolean onShowFileChooser(WebView view,ValueCallback<Uri[]> result,FileChooserParams params){
  if(upload!=null||pending!=null||!host.trusted()){result.onReceiveValue(null);return true;}
  upload=result;
  try{
   host.startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"),OPEN);
  }catch(ActivityNotFoundException e){cancel();error();}
  return true;
 }
 void save(String name,String encoded){
  if(encoded==null||encoded.length()>4*((LIMIT+2)/3)){error();return;}
  byte[] bytes;
  try{bytes=Base64.decode(encoded,Base64.NO_WRAP);}
  catch(IllegalArgumentException e){error();return;}
  if(bytes.length>LIMIT){error();return;}
  host.runOnUiThread(()->{
   if(!host.trusted()||upload!=null||pending!=null){error();return;}
   String title=name==null?"":name.replaceAll("[/\\\\\\p{C}]","_").trim();
   if(title.isEmpty()||title.startsWith(".")||title.length()>160)title="Pairlist.bin";
   pending=bytes;
   try{
    host.startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE)
     .setType("application/octet-stream").putExtra(Intent.EXTRA_TITLE,title),SAVE);
   }catch(ActivityNotFoundException e){cancel();error();}
  });
 }
 void result(int request,int code,Intent data){
  Uri uri=code==Activity.RESULT_OK&&data!=null?data.getData():null;
  if(uri==null||!"content".equals(uri.getScheme())||!host.trusted()){cancel();return;}
  if(request==SAVE&&pending!=null){
   byte[] file=pending;
   pending=null;
   new Thread(()->{
    try(OutputStream out=host.getContentResolver().openOutputStream(uri,"wt")){
     if(out==null)throw new IOException();
     out.write(file);
    }catch(IOException|RuntimeException e){error();}
   }).start();
  }else if(request==OPEN&&upload!=null){
   ValueCallback<Uri[]> callback=upload;
   new Thread(()->{
    try(android.content.res.AssetFileDescriptor fd=host.getContentResolver().openAssetFileDescriptor(uri,"r")){
     if(fd==null||fd.getLength()<0||fd.getLength()>LIMIT)throw new IOException();
     host.runOnUiThread(()->{
      if(upload!=callback)return;
      upload=null;
      callback.onReceiveValue(host.trusted()?new Uri[]{uri}:null);
     });
    }catch(IOException|RuntimeException e){host.runOnUiThread(()->{if(upload==callback){cancel();error();}});}
   }).start();
  }
 }
 void cancel(){
  pending=null;
  ValueCallback<Uri[]> old=upload;
  upload=null;
  if(old!=null)old.onReceiveValue(null);
 }
}
