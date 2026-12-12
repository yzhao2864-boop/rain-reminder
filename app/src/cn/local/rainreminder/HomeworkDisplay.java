package cn.local.rainreminder;
import android.app.*;
import android.content.*;
import android.net.Uri;
import android.widget.Toast;
import org.json.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Local display choices only; the saved task snapshot and submission state stay intact. */
final class HomeworkDisplay {
 static final String KEY="dimmed_homework";
 static final String KEY_DELETED="deleted_homework";
 static final String KEY_DELETED_META="deleted_homework_meta";
 static String key(JSONObject task){
  String address=task.optString("url"),route=address;try{Uri u=Uri.parse(address);route=u.getHost()+"/"+u.getPath()+"/"+u.getQueryParameter("classroom_id");}catch(Exception ignored){}
  long due=Deadlines.due(task);String identity=task.optString("course")+"\n"+route+"\n"+task.optString("title")+"\n"+(due==Long.MAX_VALUE?task.optString("detail").replaceAll("\\s+"," "):String.valueOf(due));
  try{byte[] digest=MessageDigest.getInstance("SHA-256").digest(identity.getBytes(StandardCharsets.UTF_8));StringBuilder out=new StringBuilder();for(byte b:digest)out.append(String.format(Locale.ROOT,"%02x",b&255));return out.toString();}catch(Exception e){throw new IllegalStateException(e);}
 }
 static Set<String> deletedKeys(Context c){
  return new HashSet<>(Store.prefs(c).getStringSet(KEY_DELETED,Collections.<String>emptySet()));
 }
 static boolean isDeleted(Context c,JSONObject task){
  return task!=null&&deletedKeys(c).contains(key(task));
 }
 static int deletedCount(Context c){
  return deletedKeys(c).size();
 }
 static JSONArray filterDeleted(Context c,JSONArray tasks){
  JSONArray sorted=Deadlines.sorted(tasks);
  Set<String> deleted=deletedKeys(c);
  if(deleted.isEmpty())return sorted;
  JSONArray out=new JSONArray();
  for(int n=0;n<sorted.length();n++){
   JSONObject task=sorted.optJSONObject(n);
   if(task!=null&&!deleted.contains(key(task)))out.put(task);
  }
  return out;
 }
 static JSONArray active(Context c){
  return filterDeleted(c,Store.tasks(c));
 }
 static int activeCount(Context c){
  return active(c).length();
 }
 static boolean dimmed(Context c,JSONObject task){return Store.prefs(c).getStringSet(KEY,Collections.emptySet()).contains(key(task));}
 static void set(Context c,JSONObject task,boolean hidden){Set<String> values=new HashSet<>(Store.prefs(c).getStringSet(KEY,Collections.emptySet()));if(hidden)values.add(key(task));else values.remove(key(task));Store.prefs(c).edit().putStringSet(KEY,values).commit();RainWidget.updateAll(c);}
 static JSONArray select(Context c,boolean hidden){JSONArray out=new JSONArray(),tasks=active(c);Set<String> values=Store.prefs(c).getStringSet(KEY,Collections.emptySet());for(int n=0;n<tasks.length();n++){JSONObject task=tasks.optJSONObject(n);if(task!=null&&values.contains(key(task))==hidden)out.put(task);}return out;}
 static JSONArray visible(Context c){return select(c,false);}
 static JSONArray dimmed(Context c){return select(c,true);}
 private static JSONObject deletedMeta(Context c){
  try{return new JSONObject(Store.prefs(c).getString(KEY_DELETED_META,"{}"));}
  catch(Exception e){return new JSONObject();}
 }
 static void delete(Context c,JSONObject task){
  if(task==null)return;
  String k=key(task);
  Set<String> deleted=deletedKeys(c);
  deleted.add(k);
  Set<String> dimmedSet=new HashSet<>(Store.prefs(c).getStringSet(KEY,Collections.<String>emptySet()));
  dimmedSet.remove(k);
  JSONObject meta=deletedMeta(c);
  try{
   JSONObject entry=new JSONObject();
   entry.put("course",task.optString("course"));
   entry.put("title",task.optString("title"));
   entry.put("detail",task.optString("detail"));
   entry.put("url",task.optString("url"));
   meta.put(k,entry);
  }catch(Exception ignored){}
  Store.prefs(c).edit().putStringSet(KEY_DELETED,deleted).putStringSet(KEY,dimmedSet).putString(KEY_DELETED_META,meta.toString()).commit();
  RainWidget.updateAll(c);
 }
 static void restoreKeys(Context c,Collection<String> keysToRestore){
  if(keysToRestore==null||keysToRestore.isEmpty())return;
  Set<String> deleted=deletedKeys(c);
  JSONObject meta=deletedMeta(c);
  for(String k:keysToRestore){
   deleted.remove(k);
   meta.remove(k);
  }
  Store.prefs(c).edit().putStringSet(KEY_DELETED,deleted).putString(KEY_DELETED_META,meta.toString()).commit();
  RainWidget.updateAll(c);
 }
 static void restoreAll(Context c){
  Store.prefs(c).edit().remove(KEY_DELETED).remove(KEY_DELETED_META).commit();
  RainWidget.updateAll(c);
 }
 static void clear(Context c){
  Store.prefs(c).edit().remove(KEY).remove(KEY_DELETED).remove(KEY_DELETED_META).commit();
 }
 static void showDeletedManager(final Activity a,final Runnable onChanged){
  Set<String> deleted=deletedKeys(a);
  if(deleted.isEmpty()){
   new AlertDialog.Builder(a).setTitle("已删除作业").setMessage("目前没有已删除的作业。").setPositiveButton("知道了",null).show();
   return;
  }
  JSONObject meta=deletedMeta(a);
  Map<String,JSONObject> fallback=new HashMap<>();
  JSONArray all=Store.tasks(a);
  for(int i=0;i<all.length();i++){
   JSONObject t=all.optJSONObject(i);
   if(t!=null)fallback.put(key(t),t);
  }
  final List<String> keyList=new ArrayList<>(deleted);
  final String[] labels=new String[keyList.size()];
  final boolean[] checked=new boolean[keyList.size()];
  for(int i=0;i<keyList.size();i++){
   String k=keyList.get(i);
   JSONObject info=meta.optJSONObject(k);
   if(info==null)info=fallback.get(k);
   String course=info==null?"":info.optString("course","").trim();
   String title=info==null?"":info.optString("title","").trim();
   if(title.isEmpty())title="已删除的作业";
   labels[i]=course.isEmpty()?title:(course+" · "+title);
  }
  new AlertDialog.Builder(a)
   .setTitle("勾选要恢复显示的作业")
   .setMultiChoiceItems(labels,checked,new DialogInterface.OnMultiChoiceClickListener(){
    public void onClick(DialogInterface dialog,int which,boolean isChecked){checked[which]=isChecked;}
   })
   .setPositiveButton("恢复所选",new DialogInterface.OnClickListener(){
    public void onClick(DialogInterface dialog,int which){
     List<String> restore=new ArrayList<>();
     for(int i=0;i<keyList.size();i++)if(checked[i])restore.add(keyList.get(i));
     if(restore.isEmpty()){Toast.makeText(a,"未选择要恢复的作业",Toast.LENGTH_SHORT).show();return;}
     restoreKeys(a,restore);
     Toast.makeText(a,"已恢复 "+restore.size()+" 项作业",Toast.LENGTH_SHORT).show();
     if(onChanged!=null)onChanged.run();
    }
   })
   .setNeutralButton("恢复全部",new DialogInterface.OnClickListener(){
    public void onClick(DialogInterface dialog,int which){
     restoreAll(a);
     Toast.makeText(a,"已恢复全部已删除作业",Toast.LENGTH_SHORT).show();
     if(onChanged!=null)onChanged.run();
    }
   })
   .setNegativeButton("取消",null)
   .show();
 }
}
