package app.pairlist;
import android.app.PendingIntent;
import android.appwidget.*;
import android.content.*;
import android.widget.RemoteViews;
import java.util.Locale;
import org.json.*;

public class Widget extends AppWidgetProvider {
 static boolean installed(Context c){
  return AppWidgetManager.getInstance(c).getAppWidgetIds(new ComponentName(c,Widget.class)).length>0;
 }
 public void onUpdate(Context c,AppWidgetManager manager,int[] ids){
  Sync.schedule(c);
  Sync.refresh(c);
 }
 static void draw(Context c,JSONArray tasks){
  String pkg=c.getPackageName();
  boolean de=c.getSharedPreferences("pair",0).getString("language",Locale.getDefault().getLanguage()).equals("de");
  RemoteViews card=new RemoteViews(pkg,R.layout.tasks);
  card.setOnClickPendingIntent(R.id.card,PendingIntent.getActivity(c,0,
    new Intent(c,Main.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP),PendingIntent.FLAG_IMMUTABLE));
  card.removeAllViews(R.id.rows);
  int count=tasks==null?0:Math.min(4,tasks.length());
  for(int i=0;i<Math.max(1,count);i++){
   JSONObject task=count==0?null:tasks.optJSONObject(i);
   RemoteViews row=new RemoteViews(pkg,R.layout.row);
   String empty=tasks==null?(de?"Anmelden":"Sign in"):(de?"Alles erledigt":"All done");
   row.setTextViewText(R.id.title,task==null?empty:"○  "+task.optString("title"));
   row.setTextViewText(R.id.due,task==null?"":task.optString("due",""));
   card.addView(R.id.rows,row);
  }
  AppWidgetManager.getInstance(c).updateAppWidget(new ComponentName(c,Widget.class),card);
 }
}
