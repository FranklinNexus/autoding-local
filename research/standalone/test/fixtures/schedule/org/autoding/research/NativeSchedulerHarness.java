package org.autoding.research;
import android.content.*;import org.json.*;import java.time.*;import java.util.*;
public class NativeSchedulerHarness {
 static int checks;static String today,tomorrow;static long morningNow;
 static void check(boolean b,String label){if(!b)throw new AssertionError(label);checks++;}
 static JSONObject state(Context c){return NativeTrialScheduler.status(c);}
 static void write(Context c,JSONObject s){c.prefs.edit().putString("state",s.toString()).commit();}
 static Context configured() throws Exception {
  OneShotRunner.active=false;OneShotRunner.accept=true;Context c=new Context();
  NativeTrialScheduler.configure(c,today,tomorrow,480,1110,540,10,null,null);return c;
 }
 static JSONObject due(Context c) {
  JSONObject s=state(c),j=s.getJSONArray("jobs").getJSONObject(0);
  j.put("workDate",today).put("scheduledAt",morningNow-1000);
  write(c,s);return j;
 }
 static Intent intent(Context c,JSONObject j) {
  return new Intent(c,NativeScheduleReceiver.class).putExtra("plan_id",j.getString("planId"))
    .putExtra("job_id",j.getString("id")).putExtra("scheduled_at",j.getLong("scheduledAt"));
 }
 static void dispatch(Context c,Intent alarm){NativeTrialScheduler.onAlarmAt(c,alarm,morningNow);}
 static JSONObject job(JSONObject s,String id){
  JSONArray jobs=s.getJSONArray("jobs");for(int i=0;i<jobs.length();i++)if(id.equals(jobs.getJSONObject(i).optString("id")))return jobs.getJSONObject(i);return null;
 }
 static JSONObject fixtureJob(JSONObject s,String date,String kind,String status,long at){
  return new JSONObject().put("id",date+"-"+kind).put("planId",s.getString("planId")).put("workDate",date)
   .put("kind",kind).put("status",status).put("scheduledAt",at).put("durationMinutes",540)
   .put("eveningFloorMinutes",1110).put("marginMinutes",10);
 }
 static void dispatchBoundary(String time,long offset,boolean allowed,String kind)throws Exception {
  Context c=configured();JSONObject s=state(c);long at=NativeRunPolicy.receiptAt(today,time)+offset;
  JSONObject j=fixtureJob(s,today,kind,"pending",at);s.put("jobs",new JSONArray().put(j));write(c,s);
  int before=OneShotRunner.starts;NativeTrialScheduler.onAlarmAt(c,intent(c,j),at);
  check(OneShotRunner.starts==before+(allowed?1:0),kind+" boundary "+time+" offset "+offset);
  if(!allowed)check(job(state(c),j.getString("id")).getString("outcome").equals("morning-outside-window"),"outside-window reason persisted before runner");
 }
 static void recurringChecks() throws Exception {
  LocalDate day=LocalDate.parse(today),mon=day.with(java.time.temporal.TemporalAdjusters.next(java.time.DayOfWeek.MONDAY));
  String monday=mon.toString(),saturday=mon.plusDays(5).toString(),far=mon.plusWeeks(20).toString();
  Context c=new Context();OneShotRunner.active=false;
  JSONObject custom=new JSONObject().put(monday,false).put(saturday,true).put(far,false);
  NativeTrialScheduler.configureRecurring(c,542,1110,540,10,31,custom);
  JSONObject s=state(c);
  check(s.optBoolean("enabled")&&s.optBoolean("recurring"),"recurring enabled without an expiry");
  check(job(s,monday+"-MORNING")==null&&job(s,saturday+"-MORNING")!=null,"excluded weekday and included Saturday");
  check(job(s,mon.plusDays(6)+"-MORNING")==null,"other weekend stays excluded");
  check(c.alarms.registered.containsValue(s.getLong("refreshAt")),"maintenance alarm registered");
  Intent stale=new Intent(c,NativeScheduleReceiver.class).putExtra("plan_id",s.getString("planId"));
  long at=System.currentTimeMillis()+3600000;
  s.getJSONObject("receipts").put(today,new JSONObject().put("date",today).put("checkIn","08:48"));
  s.getJSONArray("jobs").put(fixtureJob(s,today,"EVENING","pending",at));write(c,s);
  custom.put(today,false);
  NativeTrialScheduler.configureRecurring(c,542,1110,540,10,31,custom);s=state(c);
  check(s.getJSONObject("receipts").getJSONObject(today).getString("checkIn").equals("08:48")&&!c.alarms.registered.containsValue(at)
    &&job(s,today+"-EVENING")==null,"turning today off keeps its receipt but removes the future checkout");
  String plan=s.getString("planId");boolean rejected=false;
  try{NativeTrialScheduler.configureRecurring(c,542,1110,540,10,31,new JSONObject().put(monday,"false"));}catch(Exception expected){rejected=true;}
  check(rejected&&state(c).optString("planId").equals(plan),"invalid date override leaves existing plan untouched");
  int starts=OneShotRunner.starts;long now=mon.plusWeeks(20).atTime(12,0).atZone(NativeRunPolicy.ZONE).toInstant().toEpochMilli();
  NativeTrialScheduler.onRefreshAt(c,stale,now);
  check(state(c).getString("endDate").equals(s.getString("endDate")),"stale refresh cannot alter replacement schedule");
  Intent refresh=new Intent(c,NativeScheduleReceiver.class).putExtra("plan_id",plan);
  NativeTrialScheduler.onRefreshAt(c,refresh,now);s=state(c);
  check(s.optBoolean("enabled")&&s.getString("endDate").equals(mon.plusWeeks(20).plusDays(30).toString())
    &&job(s,mon.plusWeeks(20).plusDays(1)+"-MORNING")!=null,"new workdays materialize after months offline");
  check(job(s,far+"-MORNING")==null&&job(s,saturday+"-MORNING")==null,"long-term date exception honored and obsolete jobs pruned");
  check(OneShotRunner.starts==starts&&s.getLong("refreshAt")>now,"refresh only schedules future work");
  NativeTrialScheduler.cancelChecked(c);NativeTrialScheduler.onRefreshAt(c,refresh,now+1);
  check(!state(c).optBoolean("enabled")&&!c.alarms.registered.containsValue(s.getLong("refreshAt")),"disabled schedule cannot be reactivated by old refresh");
  custom=new JSONObject();
  for(int i=0;i<=30;i++)custom.put(day.plusDays(i).toString(),false);
  c=new Context();NativeTrialScheduler.configureRecurring(c,542,1110,540,10,31,custom);s=state(c);
  check(s.optBoolean("enabled")&&s.getJSONArray("jobs").length()==0&&c.alarms.registered.size()==1,"month off keeps only maintenance alarm");
 }
 static JSONObject siteResult(JSONObject j,String classification){
  return new JSONObject(j.toString()).put("jobId",j.getString("id")).put("stage","check-location")
   .put("clickCount",0).put("outcome","site-"+classification).put("siteCheck",new JSONObject().put("classification",classification));
 }
 static void arrivalChecks() throws Exception {
  Context c=configured();c.alarms.registered.clear();JSONObject s=state(c);String plan=s.getString("planId"),id=today+"-EVENING";
  s.put("recurring",true).put("refreshAt",System.currentTimeMillis()+604800000L)
    .put("overrides",new JSONObject().put(tomorrow,false));
  s.getJSONArray("reports").put(new JSONObject().put("workDate",today).put("outcome","native-unlock-failed"));
  s.put("jobs",new JSONArray().put(fixtureJob(s,today,"MORNING","finished",morningNow).put("outcome","native-unlock-failed")));write(c,s);
  NativeTrialScheduler.enableArrivalWindows(c,1260);s=state(c);
  check(s.getString("planId").equals(plan)&&s.optBoolean("enabled")&&s.getJSONObject("overrides").has(tomorrow)&&
    s.getJSONArray("reports").length()==1&&job(s,today+"-MORNING").optString("outcome").equals("native-unlock-failed"),"in-place migration retains ID, exceptions, history and consumed morning");
  check(job(s,id)==null,"no evening inferred from missing actual check-in");
  NativeTrialScheduler.recordVerifiedCheckIn(c,today,"00:00");s=state(c);JSONObject j=job(s,id);
  long cutoff=NativeRunPolicy.receiptAt(today,"21:00"),at=NativeRunPolicy.receiptAt(today,"18:30");
  check(j!=null&&j.getLong("windowEndAt")==cutoff&&s.getJSONObject("receipts").getJSONObject(today).getString("checkIn").equals("00:00"),"real confirmed checkin creates evening preserving original rule");
  boolean invalid=false;try{NativeTrialScheduler.recordVerifiedCheckIn(c,today,"00:01");}catch(IllegalArgumentException e){invalid=true;}
  check(invalid,"conflicting actual checkin rejected");
  j.put("scheduledAt",at).put("status","pending");write(c,s);Intent first=intent(c,j);
  int before=OneShotRunner.starts;NativeTrialScheduler.onAlarmAt(c,first,at);
  check(OneShotRunner.starts==before+1&&OneShotRunner.last.optBoolean("arrivalWindow"),"windowed job dispatched");OneShotRunner.active=false;
  JSONObject evidence=siteResult(j,"outside");NativeTrialScheduler.onRunnerFinishedAt(c,evidence,at+1000);s=state(c);
  j=job(s,id);long next=at+301000L;
  check(j.getString("status").equals("pending")&&j.getLong("scheduledAt")==next&&j.optInt("arrivalRetries")==1&&c.alarms.registered.containsValue(next),"outside arms exactly one later check");
  NativeTrialScheduler.onRunnerFinishedAt(c,evidence,at+2000);NativeTrialScheduler.onAlarmAt(c,first,next);
  check(state(c).getJSONArray("reports").length()==2&&OneShotRunner.starts==before+1,"old callback and first alarm ignored");
  NativeTrialScheduler.onAlarmAt(c,intent(c,j),next);
  NativeTrialScheduler.onRunnerFinishedAt(c,evidence,next+1);check(job(state(c),id).optString("status").equals("running"),"old attempt callback cannot terminate new attempt");
  OneShotRunner.active=false;NativeTrialScheduler.onRunnerFinishedAt(c,siteResult(j,"location-uncertain"),cutoff-500);
  j=job(state(c),id);check(j.getLong("scheduledAt")==cutoff,"last wait capped at end of window");
  check(state(c).getJSONArray("reports").length()==2&&j.optInt("arrivalRetries")==2,"repeated position-only checks keep the history bounded");
  NativeTrialScheduler.onAlarmAt(c,intent(c,j),cutoff+1);check(job(state(c),id).optString("outcome").equals("arrival-window-expired")&&OneShotRunner.starts==before+2,"expired jobs never open attendance");
  for(String reason:new String[]{"navigation","mock","timeout","unconfigured","no-evidence"}){
   s=state(c);j=job(s,id);j.put("status","running").put("scheduledAt",next);write(c,s);
   String classification="mock".equals(reason)?"mock-location-unexpected":"unconfigured".equals(reason)?"site-unavailable":"outside";
   JSONObject blocked=siteResult(j,classification);
   if("navigation".equals(reason))blocked.put("mutationPossible",true);
   if("timeout".equals(reason))blocked.put("outcome","trial-timeout");
   if("no-evidence".equals(reason))blocked.put("siteCheck",null);
   NativeTrialScheduler.onRunnerFinishedAt(c,blocked,next+50);
   check(job(state(c),id).getString("status").equals("finished"),"no location retry for "+reason);
  }
  s=state(c);j=job(s,id);j.put("status","pending").put("scheduledAt",at);write(c,s);
  NativeTrialScheduler.onAlarmAt(c,intent(c,j),at+1200000);
  check(OneShotRunner.last.getLong("scheduledAt")==at+1200000&&job(state(c),id).getString("status").equals("running"),"alarm late inside window may still start with fresh attempt timestamp");
  OneShotRunner.active=false;s=state(c);j=job(s,id);j.put("status","pending");s.getJSONObject("receipts").getJSONObject(today).put("checkOut","12:00");write(c,s);
  before=OneShotRunner.starts;NativeTrialScheduler.onAlarmAt(c,intent(c,j),j.getLong("scheduledAt"));
  check(OneShotRunner.starts==before&&job(state(c),id).optBoolean("confirmedFromReceipt"),"existing actual checkout prevents opening DingTalk");
  NativeTrialScheduler.cancelChecked(c);NativeTrialScheduler.onRunnerFinishedAt(c,evidence,at+3000);
  check(!state(c).optBoolean("enabled")&&c.alarms.registered.isEmpty(),"cancelled plan remains disabled despite callback");
 }
 public static void main(String[] args)throws Exception {
  TimeZone.setDefault(TimeZone.getTimeZone("Asia/Shanghai"));
  today=LocalDate.now(NativeRunPolicy.ZONE).toString();tomorrow=LocalDate.now(NativeRunPolicy.ZONE).plusDays(1).toString();
  morningNow=NativeRunPolicy.receiptAt(today,"09:45");
  Context c=configured();JSONObject s=state(c);
  check(s.optBoolean("enabled")&&!s.optBoolean("chargingRequired"),"enabled without power condition");
  check(c.alarms.registered.size()==s.getJSONArray("jobs").length(),"all jobs armed");
  int starts=OneShotRunner.starts;JSONObject j=due(c);Intent alarm=intent(c,j);
  dispatch(c,new Intent(c,NativeScheduleReceiver.class).putExtra("job_id",j.getString("id")).putExtra("plan_id","stale").putExtra("scheduled_at",j.getLong("scheduledAt")));
  check(OneShotRunner.starts==starts,"stale plan ignored");
  dispatch(c,alarm);check(OneShotRunner.starts==starts+1,"runner starts once");
  check(NativeTrialScheduler.isJobRunning(c,j.getString("planId"),j.getString("id")),"consumed before input");
  dispatch(c,alarm);check(OneShotRunner.starts==starts+1,"duplicate intent ignored");
  JSONObject report=new JSONObject(j.toString()).put("jobId",j.getString("id")).put("outcome","morning-verified")
    .put("clickCount",0).put("before",new JSONObject().put("accepted",true).put("date",today).put("checkIn","09:37").put("capturedAt",System.currentTimeMillis()));
  OneShotRunner.active=false;NativeTrialScheduler.onRunnerFinished(c,report);s=state(c);
  check(s.getJSONArray("reports").length()==1,"evidence archived");
  JSONObject evening=s.getJSONArray("jobs").getJSONObject(s.getJSONArray("jobs").length()-1);
  check(evening.getString("kind").equals("EVENING"),"confirmed morning adds evening");
  check(evening.getLong("scheduledAt")==NativeRunPolicy.receiptAt(today,"18:47"),"evening uses actual checkin");
  NativeTrialScheduler.cancel(c);check(!state(c).optBoolean("enabled")&&c.alarms.registered.isEmpty(),"cancel removes alarms");
  dispatch(c,alarm);check(OneShotRunner.starts==starts+1,"cancelled intent ignored");
  c=configured();j=due(c);s=state(c);s.getJSONArray("jobs").getJSONObject(0).put("scheduledAt",morningNow-900001);write(c,s);
  j=state(c).getJSONArray("jobs").getJSONObject(0);starts=OneShotRunner.starts;dispatch(c,intent(c,j));
  check(OneShotRunner.starts==starts&&state(c).getJSONArray("jobs").getJSONObject(0).getString("status").equals("missed"),"late job stopped");
  c=configured();j=due(c);c.prefs.fail=true;starts=OneShotRunner.starts;dispatch(c,intent(c,j));
  check(OneShotRunner.starts==starts,"failed consumption persistence blocks runner");
  c=configured();j=due(c);OneShotRunner.accept=false;dispatch(c,intent(c,j));
  check(state(c).getJSONArray("jobs").getJSONObject(0).getString("status").equals("failed"),"busy runner no replay");
  c=configured();j=due(c);dispatch(c,intent(c,j));OneShotRunner.active=false;NativeTrialScheduler.restore(c);
  check(state(c).getJSONArray("jobs").getJSONObject(0).getString("status").equals("interrupted"),"restarted running job not replayed");
  c=configured();j=due(c);s=state(c);s.getJSONArray("jobs").getJSONObject(0).put("scheduledAt",System.currentTimeMillis()-1000);write(c,s);c.user.unlocked=false;NativeTrialScheduler.restore(c);
  check(state(c).getJSONArray("jobs").getJSONObject(0).getString("status").equals("pending"),"credential storage requires first unlock");
  c.user.unlocked=true;NativeTrialScheduler.restore(c);
  check(state(c).getJSONArray("jobs").getJSONObject(0).getString("status").equals("missed"),"restore overdue job not replayed");
  c=configured();j=due(c);dispatch(c,intent(c,j));NativeTrialScheduler.restore(c);
  check(state(c).getJSONArray("jobs").getJSONObject(0).getString("status").equals("running"),"live run preserved by restore");
  OneShotRunner.active=false;c=configured();c.alarms.fail=true;boolean rejected=false;
  try{NativeTrialScheduler.configure(c,today,tomorrow,480,1110,540,10,null,null);}catch(Exception expected){rejected=true;}
  check(rejected&&!state(c).optBoolean("enabled"),"alarm registration failure disables plan");
  c=configured();j=due(c);dispatch(c,intent(c,j));OneShotRunner.active=false;
  int jobsBefore=state(c).getJSONArray("jobs").length();
  NativeTrialScheduler.onRunnerFinished(c,new JSONObject(j.toString()).put("jobId",j.getString("id"))
    .put("outcome","receipt-unverified").put("mutationPossible",true));
  check(state(c).getJSONArray("jobs").length()==jobsBefore,"ambiguous opening never fabricates evening or retry");
  c=configured();s=state(c);j=s.getJSONArray("jobs").getJSONObject(0);
  j.put("id",tomorrow+"-EVENING").put("kind","EVENING").put("workDate",tomorrow).put("status","running");write(c,s);
  report=new JSONObject(j.toString()).put("jobId",j.getString("id")).put("outcome","evening-deferred")
    .put("before",new JSONObject().put("accepted",true).put("date",tomorrow).put("checkIn","10:00"));
  NativeTrialScheduler.onRunnerFinished(c,report);j=state(c).getJSONArray("jobs").getJSONObject(0);
  check(j.getString("status").equals("pending")&&j.getLong("scheduledAt")==NativeRunPolicy.receiptAt(tomorrow,"19:10"),"fresh delayed checkin reschedules evening");
  check(state(c).getJSONArray("reports").length()==1&&j.optInt("deferrals")==1,"deferral retains report and bound");
  String priorPlan=state(c).getString("planId");NativeTrialScheduler.configure(c,today,tomorrow,480,1110,540,10,null,null);
  check(!c.prefs.getString("archive_"+priorPlan,"").isEmpty(),"replaced plan archived");
  c=configured();s=state(c);
  JSONObject receipt=new JSONObject().put("accepted",true).put("date",today).put("checkIn","09:37")
    .put("checkOut","10:15").put("capturedAt",1234L).put("source","official-card");
  s.getJSONObject("receipts").put(today,receipt);
  s.getJSONArray("reports").put(new JSONObject().put("workDate",today).put("outcome","morning-verified").put("before",receipt));
  s.getJSONArray("jobs").put(fixtureJob(s,today,"MORNING","finished",System.currentTimeMillis()-1000).put("outcome","morning-verified"));
  write(c,s);
  NativeTrialScheduler.configure(c,today,tomorrow,490,1110,540,10,null,null);s=state(c);
  check(s.getJSONObject("receipts").getJSONObject(today).getString("checkIn").equals("09:37"),"settings save retains confirmed actual checkin without reimport");
  check(s.getJSONObject("receipts").getJSONObject(today).getString("checkOut").equals("10:15")&&s.getJSONObject("receipts").getJSONObject(today).getLong("capturedAt")==1234L,"settings save preserves full receipt and original evidence time");
  check(s.getJSONArray("reports").length()==1,"latest dated report remains visible after resave");
  check(job(s,today+"-MORNING").getString("status").equals("finished"),"confirmed morning is not recreated");
  check(job(s,tomorrow+"-MORNING").getLong("scheduledAt")==NativeTrialPlanner.morningAt(tomorrow,490),"future morning uses edited time");
  check(job(s,today+"-EVENING").getLong("scheduledAt")==NativeRunPolicy.receiptAt(today,"18:47"),"early checkout test receipt still needs actual dependent checkout");
  NativeTrialScheduler.cancelChecked(c);NativeTrialScheduler.configure(c,today,tomorrow,490,1110,540,10,null,null);
  check(state(c).getJSONObject("receipts").getJSONObject(today).getString("checkIn").equals("09:37"),"toggle off/on retains actual receipt");
  c=configured();s=state(c);
  s.getJSONArray("jobs").put(fixtureJob(s,today,"EVENING","finished",System.currentTimeMillis()-1000)
    .put("outcome","evening-verified").put("finishedAt",System.currentTimeMillis()));
  s.getJSONObject("receipts").put(today,new JSONObject().put("date",today).put("checkIn","00:00").put("checkOut","00:01"));
  write(c,s);NativeTrialScheduler.configure(c,today,tomorrow,500,0,1,0,today,"00:00");s=state(c);
  check(job(s,today+"-EVENING").getString("status").equals("finished")&&job(s,today+"-EVENING").getString("outcome").equals("evening-verified"),"completed evening survives edits after due time");
  check(s.optBoolean("enabled")&&job(s,tomorrow+"-MORNING").getLong("scheduledAt")==NativeTrialPlanner.morningAt(tomorrow,500),"tomorrow remains schedulable after completed evening");
  check(s.getJSONObject("receipts").getJSONObject(today).getString("checkOut").equals("00:01"),"same checkin import does not erase completed checkout");
  String preservedPlan=s.getString("planId");rejected=false;
  try{NativeTrialScheduler.configure(c,today,tomorrow,510,0,1,0,today,"00:00:01");}catch(Exception expected){rejected=true;}
  check(rejected&&state(c).getString("planId").equals(preservedPlan),"conflicting imported receipt does not replace current plan");
  NativeTrialScheduler.configure(c,today,today,480,0,1,0,today,"00:00");s=state(c);
  check(!s.optBoolean("enabled")&&s.optString("stoppedReason").equals("bounded-trial-ended")&&c.alarms.registered.isEmpty(),"completed-only settings save remains stopped with no duplicate alarm");
  c=configured();s=state(c);
  s.getJSONArray("jobs").put(fixtureJob(s,today,"EVENING","failed",System.currentTimeMillis()-1000).put("outcome","receipt-unverified"));
  s.getJSONArray("jobs").put(fixtureJob(s,today,"MORNING","pending",System.currentTimeMillis()-1000));write(c,s);
  NativeTrialScheduler.configure(c,today,tomorrow,600,1110,540,10,null,null);s=state(c);
  check(job(s,today+"-EVENING").getString("status").equals("failed"),"failed uncertain evening is not recreated");
  check(job(s,today+"-MORNING").getString("status").equals("missed"),"overdue morning does not move into future after edit");
  c=configured();s=state(c);j=job(s,tomorrow+"-MORNING");j.put("status","finished").put("outcome","receipt-unverified").put("mutationPossible",true);write(c,s);
  NativeTrialScheduler.configure(c,today,tomorrow,490,1110,540,10,null,null);
  check(job(state(c),tomorrow+"-MORNING").getString("outcome").equals("receipt-unverified")&&!c.alarms.registered.containsValue(NativeTrialPlanner.morningAt(tomorrow,490)),"future uncertain job stays consumed across settings edit");
  c=configured();s=state(c);
  s.getJSONObject("receipts").put(today,new JSONObject().put("date",today).put("checkIn","00:00"));write(c,s);
  NativeTrialScheduler.configure(c,today,tomorrow,480,0,1,0,null,null);s=state(c);
  if(System.currentTimeMillis()>=NativeRunPolicy.receiptAt(today,"00:01"))
   check(job(s,today+"-EVENING").getString("status").equals("missed")&&s.optBoolean("enabled"),"overdue unverified evening retained without replay while tomorrow enabled");
  c=configured();s=state(c);int armed=c.alarms.registered.size();String samePlan=s.getString("planId");
  OneShotRunner.active=true;c.prefs.fail=true;rejected=false;
  try{NativeTrialScheduler.cancelChecked(c);}catch(Exception expected){rejected=true;}
  check(rejected&&state(c).optBoolean("enabled")&&OneShotRunner.active,"failed durable stop surfaced without claiming disabled");
  check(c.alarms.registered.size()==armed&&state(c).getString("planId").equals(samePlan),"failed stop keeps coherent prior state");
  c.prefs.fail=false;NativeTrialScheduler.cancelChecked(c);
  check(!state(c).optBoolean("enabled")&&!OneShotRunner.active&&c.alarms.registered.isEmpty(),"checked stop persists then cancels runner and alarms");
  c=configured();s=state(c);s.put("jobs",new JSONArray());
  long windowNow=System.currentTimeMillis(),windowEnd=windowNow+480000;
  s.getJSONArray("jobs").put(fixtureJob(s,today,"EVENING","pending",windowEnd));write(c,s);
  check(!NativeTrialScheduler.manualTestAllowed(c,windowNow,windowEnd),"manual diagnostic blocked at execution-window boundary");
  s.getJSONArray("jobs").getJSONObject(0).put("scheduledAt",windowEnd+1);write(c,s);
  check(NativeTrialScheduler.manualTestAllowed(c,windowNow,windowEnd),"nonoverlapping diagnostic permitted");
  s.getJSONArray("jobs").getJSONObject(0).put("status","running");write(c,s);
  check(!NativeTrialScheduler.manualTestAllowed(c,windowNow,windowEnd),"running dated job blocks diagnostics regardless of timestamp");
  s.put("enabled",false);write(c,s);
  check(NativeTrialScheduler.manualTestAllowed(c,windowNow,windowEnd),"paused schedule does not block manual test");
  dispatchBoundary("08:00",0,true,"MORNING");
  dispatchBoundary("06:00",-1,false,"MORNING");
  dispatchBoundary("10:00",0,true,"MORNING");
  dispatchBoundary("10:00",1,false,"MORNING");
  dispatchBoundary("18:47",0,true,"EVENING");
  c=configured();s=state(c);String beforeInvalid=s.getString("planId");rejected=false;
  try{NativeTrialScheduler.configure(c,today,tomorrow,359,1110,540,10,null,null);}catch(IllegalArgumentException expected){rejected="morning-outside-window".equals(expected.getMessage());}
  check(rejected&&state(c).getString("planId").equals(beforeInvalid),"invalid morning config leaves existing schedule intact");
  c=configured();NativeTrialScheduler.configure(c,today,LocalDate.parse(today).plusDays(30).toString(),480,1110,540,10,null,null,31);s=state(c);
  boolean weekdaysOnly=true;JSONArray month=s.getJSONArray("jobs");for(int k=0;k<month.length();k++)weekdaysOnly&=NativeTrialPlanner.selectedDay(month.getJSONObject(k).getString("workDate"),31);
  check(weekdaysOnly&&month.length()>=20&&month.length()<=23,"31 day plan selects weekday mornings only");
  check(s.optInt("weekdays")==31&&c.alarms.registered.size()==month.length(),"weekday settings persisted and alarms complete");
  String monthPlan=s.getString("planId");rejected=false;try{NativeTrialScheduler.configure(c,today,LocalDate.parse(today).plusDays(31).toString(),480,1110,540,10,null,null,31);}catch(IllegalArgumentException e){rejected=true;}
  check(rejected&&state(c).getString("planId").equals(monthPlan),"32 day invalid config preserves live plan");
  rejected=false;try{NativeTrialScheduler.configure(c,today,tomorrow,480,1110,540,10,null,null,0);}catch(IllegalArgumentException e){rejected=true;}
  check(rejected&&state(c).getString("planId").equals(monthPlan),"empty weekdays rejected without changes");
  recurringChecks();
  arrivalChecks();
  Context office=configured();JSONObject orig=state(office);String orgPlan=orig.getString("planId");
  NativeTrialScheduler.enableArrivalWindows(office,1440,true);
  JSONObject officeState=state(office),e=job(officeState,today+"-EVENING");
  check(officeState.getInt("morningMinutes")==360 && officeState.getInt("eveningFloorMinutes")==1140 &&
    officeState.getString("planId").equals(orgPlan),"office upgrade sets 06:00 and 19:00 without changing plan identity");
  check(e!=null && e.optBoolean("awaitingCheckIn") && e.getLong("windowEndAt")==NativeRunPolicy.receiptAt(tomorrow,"00:00"),"manual card checkpoint covers evening until local midnight");
  JSONObject tm=job(officeState,tomorrow+"-MORNING");
  check(tm!=null && tm.getLong("scheduledAt")==NativeRunPolicy.receiptAt(tomorrow,"06:00"),"pending morning moves to the start of the arrival window");
  check(NativeRunPolicy.eveningAt(today,"10:04",1140,540,10)==NativeRunPolicy.receiptAt(today,"19:14"),"late official morning card determines evening eligibility");
  if(System.currentTimeMillis()>=NativeRunPolicy.receiptAt(today,"10:04") && System.currentTimeMillis()<NativeRunPolicy.receiptAt(today,"19:14")){
   NativeTrialScheduler.recordVerifiedCheckIn(office,today,"10:04");
   JSONObject saved=job(state(office),today+"-EVENING");
   check(!saved.optBoolean("awaitingCheckIn") && saved.getLong("scheduledAt")==NativeRunPolicy.receiptAt(today,"19:14") && office.alarms.registered.containsValue(saved.getLong("scheduledAt")),"registering a real manual receipt moves the one armed alarm to 19:14");
  }
  c=configured();TimeZone.setDefault(TimeZone.getTimeZone("UTC"));NativeTrialScheduler.restore(c);
  check(!state(c).optBoolean("enabled")&&c.alarms.registered.isEmpty(),"zone change cancels trial");
  System.out.println("PASS: "+checks+" scheduler lifecycle checks");
 }
}
