package cn.local.rainreminder;

import android.content.*;
import android.os.*;
import android.webkit.*;
import org.json.*;
import java.io.*;

final class Scanner {
 private static final java.util.Set<Scanner> ACTIVE=new java.util.HashSet<>();
 static final java.util.Set<Runnable> STATE_LISTENERS=new java.util.concurrent.CopyOnWriteArraySet<>();
 static boolean running(){return !ACTIVE.isEmpty();}
 void changed(){RainWidget.updateAll(context);for(Runnable r:STATE_LISTENERS)r.run();}
 static void cancelAll(){for(Scanner s:new java.util.ArrayList<>(ACTIVE))s.cancel();}
 interface Listener {void progress(String s);void done(boolean ok,String message);}
 static final String HOME="https://changjiang.yuketang.cn/v2/web/index";
 static final String USER_AGENT="Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/130.0.0.0 Safari/537.36";
 final Context context;final Listener listener;final boolean background;
 final Handler handler=new Handler(Looper.getMainLooper());
 WebView web;String script;JSONArray courses=new JSONArray(),tasks=new JSONArray(),skipped=new JSONArray();final java.util.Set<String> skippedKeys=new java.util.HashSet<>();int course=0,tries=0,ignoredCount=0,succeeded=0,loadGen=0;boolean reloaded=false,courseDone=false;volatile boolean stopped=false;long start;
 Scanner(Context c,Listener l,boolean bg){context=c;listener=l;background=bg;}
 @SuppressWarnings("SetJavaScriptEnabled") static void configure(WebView w){
  WebSettings s=w.getSettings();s.setJavaScriptEnabled(true);s.setDomStorageEnabled(true);s.setAllowFileAccess(false);s.setAllowContentAccess(false);s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
  s.setUserAgentString(USER_AGENT);
  CookieManager.getInstance().setAcceptCookie(true);CookieManager.getInstance().setAcceptThirdPartyCookies(w,true);
 }
 void start(){
  ACTIVE.add(this);changed();
  start=System.currentTimeMillis();
  try(InputStream in=context.getAssets().open("reader.js")){ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] v=new byte[4096];int n;while((n=in.read(v))!=-1)b.write(v,0,n);script=b.toString("UTF-8");}
  catch(Exception e){finish(false,"无法加载读取组件");return;}
  web=new WebView(context); configure(web);web.measure(android.view.View.MeasureSpec.makeMeasureSpec(1080,android.view.View.MeasureSpec.EXACTLY),android.view.View.MeasureSpec.makeMeasureSpec(1920,android.view.View.MeasureSpec.EXACTLY));web.layout(0,0,1080,1920);
  web.setWebViewClient(new WebViewClient(){
   public boolean shouldOverrideUrlLoading(WebView w,WebResourceRequest r){return !allowed(r.getUrl().toString());}
   public void onReceivedError(WebView w,WebResourceRequest r,WebResourceError e){
    if(r.isForMainFrame()&&!stopped&&!courseDone&&course<courses.length())skipCourse("网络或网页加载失败");
   }
  });
  listener.progress("正在通过接口获取学生课程…");
  new Thread(()->{try{JSONArray list=CourseApi.list();handler.post(()->{
   if(stopped)return;
   Store.prefs(context).edit().putString("course_names",list.toString()).apply();
   JSONArray active=new JSONArray();
   ignoredCount=0;
   for(int i=0;i<list.length();i++){
    JSONObject item=list.optJSONObject(i);
    if(item==null)continue;
    if(CourseFilter.isIgnored(context,item)){ignoredCount++;continue;}
    active.put(item);
   }
   courses=active;
   if(courses.length()==0){
    CourseFilter.saveSkipped(context,new JSONArray());
    String status="检查完成 · 已忽略全部 "+ignoredCount+" 门课程";
    Store.save(context,new JSONArray(),background,status);
    finish(true,"已忽略全部 "+ignoredCount+" 门课程");
    return;
   }
   loadCourse();
  });}catch(Exception e){handler.post(()->finish(false,e.getMessage()==null?"课程接口读取失败":e.getMessage()));}},"course-list").start();
 }
 void loadCourse(){
  if(stopped)return;
  if(course>=courses.length()){completeScan();return;}
  courseDone=false;loadGen++;tries=0;reloaded=false;handler.removeCallbacksAndMessages(null);
  try{
   JSONObject c=courses.getJSONObject(course);
   listener.progress("正在检查 "+(course+1)+"/"+courses.length()+" · "+c.getString("title"));
   web.loadUrl(c.getString("url"));
   step("read",2000,loadGen);
  }catch(Exception e){skipCourse("课程导航信息无效");}
 }
 void skipCourse(String reason){
  if(stopped||courseDone)return;
  courseDone=true;handler.removeCallbacksAndMessages(null);
  if(web!=null)web.stopLoading();
  JSONObject c=courses.optJSONObject(course);
  String title=c==null?"当前课程":c.optString("title","当前课程");
  try{
   JSONObject entry=new JSONObject();
   if(c!=null){
    String id=CourseFilter.courseId(c);if(!id.isEmpty())entry.put("id",id);
    if(!c.optString("classroom","").isEmpty())entry.put("classroom",c.optString("classroom"));
    if(!c.optString("teacher","").isEmpty())entry.put("teacher",c.optString("teacher"));
    if(!c.optString("url","").isEmpty())entry.put("url",c.optString("url"));
   }
   String k=CourseFilter.key(c);
   if(!k.isEmpty()){entry.put("key",k);skippedKeys.add(k);}
   entry.put("title",title);
   entry.put("reason",reason);
   skipped.put(entry);
  }catch(Exception ignored){}
  listener.progress("已跳过 "+title+"（"+reason+"）");
  course++;
  if(course>=courses.length())completeScan();
  else loadCourse();
 }
 void completeScan(){
  CourseFilter.saveSkipped(context,skipped);
  if(succeeded==0){
   String detail=CourseFilter.summarizeSkipped(skipped);
   String firstReason=skipped.length()>0?skipped.optJSONObject(0).optString("reason","页面异常"):"页面异常";
   String msg=(detail.isEmpty()?"全部课程检查失败":detail+" 检查失败（"+firstReason+"）")+"；上次结果仍保留";
   finish(false,msg);
   return;
  }
  if(!skippedKeys.isEmpty()){
   JSONArray prev=Store.tasks(context);
   for(int i=0;i<prev.length();i++){
    JSONObject old=prev.optJSONObject(i);
    if(old==null)continue;
    String k=CourseFilter.taskCourseKey(old);
    if(!k.isEmpty()&&skippedKeys.contains(k))tasks.put(old);
   }
  }
  int activeCount=HomeworkDisplay.filterDeleted(context,tasks).length();
  StringBuilder status=new StringBuilder("检查完成 · ").append(activeCount).append(" 项待核对作业/考试");
  if(skipped.length()>0)status.append("（跳过 ").append(skipped.length()).append(" 门异常课）");
  if(ignoredCount>0)status.append("（已忽略 ").append(ignoredCount).append(" 门）");
  String done;
  if(skipped.length()>0){
   done="已完成 "+succeeded+" 门课程，跳过 "+skipped.length()+" 门异常课（"+CourseFilter.summarizeSkipped(skipped)+"）";
  }else if(ignoredCount>0){
   done="已完成 "+succeeded+" 门课程检查（已忽略 "+ignoredCount+" 门）";
  }else{
   done="已完成 "+succeeded+" 门课程检查";
  }
  Store.save(context,tasks,background,status.toString());
  finish(true,done);
 }
 static boolean allowed(String u){try{android.net.Uri p=android.net.Uri.parse(u);return "https".equals(p.getScheme())&&"changjiang.yuketang.cn".equals(p.getHost());}catch(Exception e){return false;}}
 void step(String mode,long delay,int gen){handler.postDelayed(()->run(mode,gen),delay);}
 void run(String mode,final int gen){
  if(stopped||courseDone||gen!=loadGen)return;
  if(System.currentTimeMillis()-start>480000){finish(false,"检查超时，上次结果仍保留");return;}
  String currentUrl=web.getUrl();
  if(!allowed(currentUrl)){
   if((currentUrl==null||currentUrl.isEmpty()||"about:blank".equals(currentUrl))&&++tries<=5){step(mode,1000,gen);return;}
   skipCourse("页面跳转到其他地址，暂无法读取");return;
  }
  JSONObject cmd=new JSONObject();
  try{cmd.put("mode",mode);if(mode.equals("open")){JSONObject c=courses.getJSONObject(course);cmd.put("index",c.getInt("index"));cmd.put("title",c.getString("title"));}}
  catch(Exception e){skipCourse("课程列表解析失败");return;}
  web.evaluateJavascript(script.replace("__COMMAND__",cmd.toString()),raw->{
   if(stopped||courseDone||gen!=loadGen)return;
   try{
    Object decoded=new JSONTokener(raw).nextValue();JSONObject result=new JSONObject(String.valueOf(decoded));
    if(result.has("error")){finish(false,result.getString("error"));return;}
    if(result.has("courseError")){skipCourse(result.optString("courseError","课程无法访问"));return;}
    if(result.optBoolean("wait")){
     String reason=result.optString("reason");
     int maxTries="redirected_home".equals(reason)?8:30;
     if(++tries>maxTries){
      String cause="unfinished_missing".equals(reason)?"未找到未完成入口，可能为异常课程或页面变化"
       :"redirected_home".equals(reason)?"进入课程后自动返回首页，可能为无效或已关闭课程"
       :"count_missing".equals(reason)?"未显示待办总数，暂不能确认列表完整"
       :"未完成列表加载超时";
      skipCourse(cause);return;
     }
     if(mode.equals("read")&&!"redirected_home".equals(reason)&&tries==15&&!reloaded){reloaded=true;listener.progress("页面加载较慢，正在重试 "+(course+1)+"/"+courses.length());web.reload();step(mode,2000,gen);return;}
     step(mode,1000,gen);return;
    }
    tries=0;
    if(mode.equals("courses")){
     courses=result.getJSONArray("courses");if(courses.length()==0){finish(false,"未找到课程，无法确认作业状态");return;}
     step("open",100,gen);return;
    }
    if(mode.equals("open")){listener.progress("正在检查 "+(course+1)+"/"+courses.length()+" · "+courses.getJSONObject(course).getString("title"));step("unfinished",1800,gen);return;}
    if(mode.equals("unfinished")){step("read",2200,gen);return;}
    if(result.optBoolean("hasMore")||result.optInt("unknown")>0){skipCourse("存在未适配的任务类型或分页");return;}
    int expected=result.isNull("expected")?-1:result.optInt("expected",-1);
    if(expected<0||expected!=result.optInt("total")){skipCourse("待办条数无法核对，可能有分页或改版");return;}
    courseDone=true;succeeded++;
    JSONArray list=result.getJSONArray("tasks");
    for(int k=0;k<list.length();k++){JSONObject t=list.getJSONObject(k);t.put("course",courses.getJSONObject(course).getString("title"));t.put("url",result.getString("url"));tasks.put(t);}
    course++;
    if(course>=courses.length()){completeScan();}
    else{loadCourse();}
   }catch(Exception e){skipCourse("页面结构暂不兼容");}
  });
 }
 void finish(boolean ok,String message){if(stopped)return;stopped=true;ACTIVE.remove(this);handler.removeCallbacksAndMessages(null);if(web!=null){web.stopLoading();web.destroy();web=null;}try{listener.done(ok,message);}finally{changed();}}
 void cancel(){if(stopped)return;stopped=true;ACTIVE.remove(this);handler.removeCallbacksAndMessages(null);if(web!=null){web.stopLoading();web.destroy();web=null;}changed();}
}
