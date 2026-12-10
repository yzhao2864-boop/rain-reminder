package cn.local.rainreminder;
import org.json.*;import java.time.*;import java.util.*;import java.util.regex.*;
final class Deadlines {
 // The official list can put its label before OR after the date, including
 // on separate lines. Require adjacent deadline labels, never arbitrary dates.
 static final String LABEL="(?:截止(?:时间|日期)?|结束时间|提交期限|提交截止(?:时间|日期)?)";
 static final String DATE="(?:(20\\d{2})[-/.年]\\s*)?(\\d{1,2})[-/.月](\\d{1,2})日?(?:[T\\s/／|｜]+(\\d{1,2})[:：](\\d{2})(?:[:：](\\d{2}))?)?";
 static final Pattern BEFORE=Pattern.compile(LABEL+"[：:\\s]*(?:为|于)?[：:\\s]*"+DATE);
 static final Pattern AFTER=Pattern.compile(DATE+"[\\s/／|｜]*(?:星期[一二三四五六日天][\\s/／|｜]*)?"+LABEL);
 static LocalDate inferDate(int month,int dayOfMonth,LocalDate today){
  LocalDate best=null;long bestDiff=Long.MAX_VALUE;int base=today.getYear();
  for(int y=base-1;y<=base+1;y++){
   try{
    LocalDate c=LocalDate.of(y,month,dayOfMonth);
    long diff=Math.abs(java.time.temporal.ChronoUnit.DAYS.between(today,c));
    if(diff<bestDiff||(diff==bestDiff&&best!=null&&c.isAfter(best))){best=c;bestDiff=diff;}
   }catch(DateTimeException ignored){}
  }
  if(best==null)throw new IllegalArgumentException("Invalid month/day");
  return best;
 }
 static long due(JSONObject item){return due(item,System.currentTimeMillis());}
 static long due(JSONObject item,long now){long saved=item.optLong("deadline",0);if(saved>0)return saved;
  String text=item.optString("deadlineText","");if(text.isEmpty())text=item.optString("detail");text=text.replace('\u00a0',' ').replace('\u202f',' ');
  if(Pattern.compile(LABEL+"[：:\\s]*(?:不限|无截止|未设置|长期有效)|无截止(?:时间|日期)?").matcher(text).find())return Long.MAX_VALUE;
  Matcher date=BEFORE.matcher(text);
  if(!date.find()){
   date=AFTER.matcher(text);boolean found=false;
   while(date.find()){
    String prefix=text.substring(Math.max(0,date.start()-24),date.start());
    if(!Pattern.compile("(?<![未不])(?:发布(?:时间|日期)?|开始(?:时间|日期)?|创建(?:时间|日期)?)[：:\\s]*$").matcher(prefix).find()){found=true;break;}
   }
   if(!found)return Long.MAX_VALUE;
  }
  try{ZoneId zone=ZoneId.systemDefault();int month=Integer.parseInt(date.group(2)),dayOfMonth=Integer.parseInt(date.group(3));LocalDate day=date.group(1)!=null?LocalDate.of(Integer.parseInt(date.group(1)),month,dayOfMonth):inferDate(month,dayOfMonth,Instant.ofEpochMilli(now).atZone(zone).toLocalDate());int hour=date.group(4)==null?23:Integer.parseInt(date.group(4)),minute=date.group(5)==null?59:Integer.parseInt(date.group(5)),second=date.group(6)==null?0:Integer.parseInt(date.group(6));return day.atTime(hour,minute,second).atZone(zone).toInstant().toEpochMilli();}catch(Exception e){return Long.MAX_VALUE;}}
 static JSONArray sorted(JSONArray tasks){return sorted(tasks,System.currentTimeMillis());}
 static JSONArray sorted(JSONArray tasks,long now){
  List<JSONObject> items=new ArrayList<>();for(int n=0;n<tasks.length();n++)if(tasks.optJSONObject(n)!=null)items.add(tasks.optJSONObject(n));
  items.sort((a,b)->{
   long da=due(a,now),db=due(b,now);
   int ba=da==Long.MAX_VALUE?1:(da>now?0:2);
   int bb=db==Long.MAX_VALUE?1:(db>now?0:2);
   if(ba!=bb)return Integer.compare(ba,bb);
   return ba==2?Long.compare(db,da):Long.compare(da,db);
  });
  JSONArray out=new JSONArray();for(JSONObject e:items)out.put(e);return out;
 }
 static String remaining(long due,long now){if(due==Long.MAX_VALUE)return "截止时间待核对";if(due<=now)return "已截止";long minutes=(due-now)/60000;if(minutes==0)return "不足1分钟后结束";long days=minutes/1440,hours=(minutes%1440)/60,mins=minutes%60;StringBuilder out=new StringBuilder();if(days>0)out.append(days).append("天");if(hours>0)out.append(hours).append("小时");if(mins>0)out.append(mins).append("分钟");return out.append("后结束").toString();}
 static String label(JSONObject item){return label(item,System.currentTimeMillis());}
 static String label(JSONObject item,long now){long due=due(item,now);if(due==Long.MAX_VALUE)return "截止时间待核对";ZoneId zone=ZoneId.systemDefault();ZonedDateTime dueZ=Instant.ofEpochMilli(due).atZone(zone),nowZ=Instant.ofEpochMilli(now).atZone(zone);String fmt=dueZ.getYear()==nowZ.getYear()?"MM-dd HH:mm":"yyyy-MM-dd HH:mm";return remaining(due,now)+"\n截止 · "+dueZ.format(java.time.format.DateTimeFormatter.ofPattern(fmt));}
}
