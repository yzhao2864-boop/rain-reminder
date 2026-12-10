package cn.local.rainreminder;

import android.app.*;
import android.content.*;
import android.widget.Toast;
import org.json.*;
import java.util.*;
import java.util.regex.*;

/** Local per-course ignore list and last-scan skipped-course records. */
final class CourseFilter {
 static final String KEY_IGNORED="ignored_courses";
 static final String KEY_IGNORED_META="ignored_courses_meta";
 static final String KEY_SKIPPED="skipped_courses";
 private static final Pattern QUERY_ID=Pattern.compile("(?:^|[?&])classroom_id=([0-9]+)");
 private static final Pattern PATH_ID=Pattern.compile("/studentLog/([0-9]+)");

 static String classroomId(String url){
  if(url==null||url.isEmpty())return "";
  Matcher m=QUERY_ID.matcher(url);
  if(m.find())return m.group(1);
  m=PATH_ID.matcher(url);
  return m.find()?m.group(1):"";
 }

 static String courseId(JSONObject c){
  if(c==null)return "";
  String id=c.optString("id","").trim();
  if(id.matches("[0-9]+"))return id;
  return classroomId(c.optString("url",""));
 }

 static String key(JSONObject c){
  if(c==null)return "";
  String id=courseId(c);
  if(!id.isEmpty())return "id:"+id;
  String title=c.optString("title",c.optString("course","")).trim();
  return title.isEmpty()?"":"title:"+title;
 }

 static String taskCourseKey(JSONObject task){
  if(task==null)return "";
  String id=classroomId(task.optString("url",""));
  if(!id.isEmpty())return "id:"+id;
  String course=task.optString("course","").trim();
  return course.isEmpty()?"":"title:"+course;
 }

 static String label(JSONObject c){return label(c,false);}

 static String label(JSONObject c,boolean disambiguate){
  if(c==null)return "未命名课程";
  String title=c.optString("title",c.optString("course","")).trim();
  if(title.isEmpty())title="未命名课程";
  String classroom=c.optString("classroom","").trim();
  String teacher=c.optString("teacher","").trim();
  String id=courseId(c);
  List<String> parts=new ArrayList<>();
  if(!classroom.isEmpty()&&!classroom.equals(title))parts.add(classroom);
  if(!teacher.isEmpty())parts.add(teacher);
  if(disambiguate&&!id.isEmpty())parts.add("ID "+id);
  if(parts.isEmpty())return title;
  StringBuilder out=new StringBuilder(title).append("（");
  for(int i=0;i<parts.size();i++){if(i>0)out.append(" · ");out.append(parts.get(i));}
  return out.append("）").toString();
 }

 static String summarizeSkipped(JSONArray skipped){
  if(skipped==null||skipped.length()==0)return "";
  StringBuilder out=new StringBuilder();
  int limit=Math.min(skipped.length(),2);
  for(int i=0;i<limit;i++){
   if(i>0)out.append("、");
   JSONObject item=skipped.optJSONObject(i);
   String title=item==null?"":item.optString("title","").trim();
   out.append(title.isEmpty()?"未知课程":title);
  }
  if(skipped.length()>2)out.append(" 等 ").append(skipped.length()).append(" 门");
  return out.toString();
 }

 static Set<String> ignored(Context c){
  return new HashSet<>(Store.prefs(c).getStringSet(KEY_IGNORED,Collections.<String>emptySet()));
 }

 static boolean isIgnored(Context c,JSONObject course){
  if(course==null)return false;
  Set<String> set=ignored(c);
  if(set.isEmpty())return false;
  String k=key(course);
  if(!k.isEmpty()&&set.contains(k))return true;
  String title=course.optString("title",course.optString("course","")).trim();
  return !title.isEmpty()&&set.contains("title:"+title);
 }

 static boolean isIgnoredClassroomId(Context c,String id){
  if(id==null||!id.matches("[0-9]+"))return false;
  return ignored(c).contains("id:"+id);
 }

 static JSONArray skipped(Context c){
  try{return new JSONArray(Store.prefs(c).getString(KEY_SKIPPED,"[]"));}
  catch(Exception e){return new JSONArray();}
 }

 static void saveSkipped(Context c,JSONArray list){
  JSONArray safe=list==null?new JSONArray():list;
  Store.prefs(c).edit().putString(KEY_SKIPPED,safe.toString()).commit();
 }

 private static JSONObject ignoredMeta(Context c){
  try{return new JSONObject(Store.prefs(c).getString(KEY_IGNORED_META,"{}"));}
  catch(Exception e){return new JSONObject();}
 }

 private static JSONObject compactCourse(JSONObject source){
  JSONObject copy=new JSONObject();
  if(source==null)return copy;
  try{
   String id=courseId(source);
   if(!id.isEmpty())copy.put("id",id);
   String title=source.optString("title",source.optString("course","")).trim();
   if(!title.isEmpty())copy.put("title",title);
   String classroom=source.optString("classroom","").trim();
   if(!classroom.isEmpty())copy.put("classroom",classroom);
   String teacher=source.optString("teacher","").trim();
   if(!teacher.isEmpty())copy.put("teacher",teacher);
   String url=source.optString("url","").trim();
   if(!url.isEmpty())copy.put("url",url);
  }catch(Exception ignored){}
  return copy;
 }

 private static JSONArray pruneSkippedByKeys(JSONArray skipped,Set<String> ignoredKeys){
  JSONArray kept=new JSONArray();
  for(int i=0;i<skipped.length();i++){
   JSONObject item=skipped.optJSONObject(i);
   if(item==null)continue;
   String k=key(item);
   String title=item.optString("title","").trim();
   if((!k.isEmpty()&&ignoredKeys.contains(k))||(!title.isEmpty()&&ignoredKeys.contains("title:"+title)))continue;
   kept.put(item);
  }
  return kept;
 }

 static void setIgnored(Context c,JSONObject course,boolean ignore){
  if(course==null)return;
  String k=key(course);
  if(k.isEmpty())return;
  Set<String> set=ignored(c);
  JSONObject meta=ignoredMeta(c);
  if(ignore){
   set.add(k);
   try{meta.put(k,compactCourse(course));}catch(Exception ignored){}
  }else{
   set.remove(k);
   String title=course.optString("title",course.optString("course","")).trim();
   if(!title.isEmpty())set.remove("title:"+title);
   meta.remove(k);
  }
  SharedPreferences.Editor edit=Store.prefs(c).edit().putStringSet(KEY_IGNORED,set).putString(KEY_IGNORED_META,meta.toString());
  if(ignore)edit.putString(KEY_SKIPPED,pruneSkippedByKeys(skipped(c),set).toString());
  edit.commit();
 }

 static int ignoreAllSkipped(Context c){
  JSONArray list=skipped(c);
  if(list.length()==0)return 0;
  Set<String> set=ignored(c);
  JSONObject meta=ignoredMeta(c);
  int added=0;
  for(int i=0;i<list.length();i++){
   JSONObject item=list.optJSONObject(i);
   if(item==null)continue;
   String k=key(item);
   if(k.isEmpty())continue;
   if(set.add(k))added++;
   try{meta.put(k,compactCourse(item));}catch(Exception ignored){}
  }
  Store.prefs(c).edit().putStringSet(KEY_IGNORED,set).putString(KEY_IGNORED_META,meta.toString()).putString(KEY_SKIPPED,"[]").commit();
  return added;
 }

 static void saveIgnoredSelection(Context c,JSONArray courses,boolean[] checked){
  Set<String> set=ignored(c);
  JSONObject meta=ignoredMeta(c);
  for(int i=0;i<courses.length();i++){
   JSONObject item=courses.optJSONObject(i);
   if(item==null)continue;
   String k=key(item);
   if(k.isEmpty())continue;
   if(checked[i]){
    set.add(k);
    try{meta.put(k,compactCourse(item));}catch(Exception ignored){}
   }else{
    set.remove(k);
    String title=item.optString("title","").trim();
    if(!title.isEmpty())set.remove("title:"+title);
    meta.remove(k);
   }
  }
  Store.prefs(c).edit().putStringSet(KEY_IGNORED,set).putString(KEY_IGNORED_META,meta.toString()).putString(KEY_SKIPPED,pruneSkippedByKeys(skipped(c),set).toString()).commit();
 }

 static void clearIgnored(Context c){
  Store.prefs(c).edit().remove(KEY_IGNORED).remove(KEY_IGNORED_META).commit();
 }

 static void clear(Context c){
  Store.prefs(c).edit().remove(KEY_IGNORED).remove(KEY_IGNORED_META).remove(KEY_SKIPPED).commit();
 }

 static JSONArray knownCourses(Context c){
  JSONArray out=new JSONArray();
  Map<String,Integer> indexByKey=new HashMap<>();
  addCourses(out,indexByKey,parseArray(Store.prefs(c).getString("course_names","[]")));
  addCourses(out,indexByKey,skipped(c));
  JSONObject meta=ignoredMeta(c);
  Iterator<String> keys=meta.keys();
  JSONArray metaList=new JSONArray();
  while(keys.hasNext()){JSONObject item=meta.optJSONObject(keys.next());if(item!=null)metaList.put(item);}
  addCourses(out,indexByKey,metaList);
  return out;
 }

 private static JSONArray parseArray(String raw){
  try{return new JSONArray(raw);}
  catch(Exception e){return new JSONArray();}
 }

 private static void addCourses(JSONArray out,Map<String,Integer> indexByKey,JSONArray source){
  for(int i=0;i<source.length();i++){
   JSONObject item=source.optJSONObject(i);
   if(item==null)continue;
   String k=key(item);
   if(k.isEmpty())continue;
   Integer existing=indexByKey.get(k);
   if(existing==null){
    indexByKey.put(k,out.length());
    out.put(compactCourse(item));
   }else{
    JSONObject prev=out.optJSONObject(existing);
    if(prev!=null){
     try{
      if(prev.optString("classroom","").isEmpty()&&!item.optString("classroom","").isEmpty())prev.put("classroom",item.optString("classroom"));
      if(prev.optString("teacher","").isEmpty()&&!item.optString("teacher","").isEmpty())prev.put("teacher",item.optString("teacher"));
      if(prev.optString("url","").isEmpty()&&!item.optString("url","").isEmpty())prev.put("url",item.optString("url"));
     }catch(Exception ignored){}
    }
   }
  }
 }

 static void showManager(final Activity a,final Runnable onChanged){
  final JSONArray courses=knownCourses(a);
  if(courses.length()==0){
   new AlertDialog.Builder(a).setTitle("管理检查课程").setMessage("暂未读取到课程列表，请先登录长江雨课堂并完成一次作业检查。").setPositiveButton("知道了",null).show();
   return;
  }
  Map<String,Integer> titleCounts=new HashMap<>();
  for(int i=0;i<courses.length();i++){
   JSONObject item=courses.optJSONObject(i);
   if(item==null)continue;
   String title=item.optString("title","").trim();
   Integer count=titleCounts.get(title);
   titleCounts.put(title,count==null?1:count+1);
  }
  Set<String> skippedKeys=new HashSet<>();
  JSONArray skippedList=skipped(a);
  for(int i=0;i<skippedList.length();i++){
   String k=key(skippedList.optJSONObject(i));
   if(!k.isEmpty())skippedKeys.add(k);
  }
  final Set<String> ignoredSet=ignored(a);
  final String[] labels=new String[courses.length()];
  final boolean[] checked=new boolean[courses.length()];
  for(int i=0;i<courses.length();i++){
   JSONObject item=courses.optJSONObject(i);
   String title=item.optString("title","").trim();
   Integer count=titleCounts.get(title);
   boolean duplicate=count!=null&&count>1;
   String k=key(item);
   labels[i]=label(item,duplicate)+(skippedKeys.contains(k)?"  [上次异常]":"");
   checked[i]=ignoredSet.contains(k)||(!title.isEmpty()&&ignoredSet.contains("title:"+title));
  }
  AlertDialog.Builder builder=new AlertDialog.Builder(a)
   .setTitle("勾选要忽略的课程")
   .setMultiChoiceItems(labels,checked,new DialogInterface.OnMultiChoiceClickListener(){
    public void onClick(DialogInterface dialog,int which,boolean isChecked){checked[which]=isChecked;}
   })
   .setPositiveButton("保存",new DialogInterface.OnClickListener(){
    public void onClick(DialogInterface dialog,int which){
     saveIgnoredSelection(a,courses,checked);
     int count=ignored(a).size();
     Toast.makeText(a,count>0?"已保存：共忽略 "+count+" 门课程，下次检查生效":"已恢复检查全部课程",Toast.LENGTH_SHORT).show();
     if(onChanged!=null)onChanged.run();
    }
   })
   .setNegativeButton("取消",null);
  if(!ignoredSet.isEmpty()){
   builder.setNeutralButton("恢复全部",new DialogInterface.OnClickListener(){
    public void onClick(DialogInterface dialog,int which){
     clearIgnored(a);
     Toast.makeText(a,"已恢复检查全部课程",Toast.LENGTH_SHORT).show();
     if(onChanged!=null)onChanged.run();
    }
   });
  }
  builder.show();
 }
}
