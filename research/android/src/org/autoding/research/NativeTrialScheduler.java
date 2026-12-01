package org.autoding.research;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.SystemClock;
import android.os.UserManager;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.UUID;
import org.json.JSONArray;
import org.json.JSONObject;

/** Phone-only schedules. No automatic retries after uncertain attendance input. */
public final class NativeTrialScheduler {
    private static final String PREF="native_trial_schedule", KEY="state";
    static final String REFRESH="org.autoding.research.REFRESH_SCHEDULE";
    private static final int LOOKAHEAD=30, HISTORY_DAYS=31;
    private NativeTrialScheduler() {}
    private static JSONObject read(Context c) {
        try {return new JSONObject(c.getSharedPreferences(PREF,0).getString(KEY,"{}"));}
        catch(Exception error){return new JSONObject();}
    }
    private static void save(Context c,JSONObject s) throws Exception {
        s.put("updatedAt",System.currentTimeMillis());
        if(!c.getSharedPreferences(PREF,0).edit().putString(KEY,s.toString()).commit())
            throw new IllegalStateException("schedule-save-failed");
    }
    public static synchronized JSONObject status(Context c) {return read(c);}
    /** Upgrade only pending work. Consumed jobs and calendar exceptions stay under the same plan ID. */
    public static synchronized void enableArrivalWindows(Context c,int eveningEndMinutes) throws Exception {
        enableArrivalWindows(c,eveningEndMinutes,false);
    }
    public static synchronized void enableArrivalWindows(Context c,int eveningEndMinutes,boolean officeHours) throws Exception {
        JSONObject s=read(c);
        if(!s.optBoolean("enabled"))throw new IllegalStateException("schedule-disabled");
        if(officeHours)s.put("morningMinutes",360).put("eveningFloorMinutes",1140).put("durationMinutes",540).put("marginMinutes",10);
        if(eveningEndMinutes<=s.getInt("eveningFloorMinutes") || eveningEndMinutes>1440)
            throw new IllegalArgumentException("invalid-evening-window");
        if(!NativeRunPolicy.ZONE.equals(ZoneId.systemDefault()))throw new IllegalStateException("office-zone-required");
        JSONArray jobs=s.getJSONArray("jobs");
        for(int i=0;i<jobs.length();i++)if("running".equals(jobs.getJSONObject(i).optString("status")))
            throw new IllegalStateException("job-running");
        s.put("arrivalWindows",true);s.put("eveningEndMinutes",eveningEndMinutes);
        long now=System.currentTimeMillis();
        for(int i=0;i<jobs.length();i++){
            JSONObject j=jobs.getJSONObject(i);
            if(!"pending".equals(j.optString("status")))continue;
            if(officeHours){
                String date=j.getString("workDate");
                j.put("eveningFloorMinutes",1140).put("durationMinutes",540).put("marginMinutes",10);
                if("MORNING".equals(j.optString("kind")))scheduleAt(j,NativeTrialPlanner.morningAt(date,360),now);
                else{
                    JSONObject known=s.getJSONObject("receipts").optJSONObject(date);
                    if(known!=null&&!known.isNull("checkIn"))scheduleAt(j,evening(s,date,known.getString("checkIn")),now);
                }
            }
            applyWindow(s,j);
            if(j.getLong("scheduledAt")<=now)resumePendingWindow(j,now);
        }
        String today=LocalDate.now(NativeRunPolicy.ZONE).toString();
        JSONObject receipt=s.getJSONObject("receipts").optJSONObject(today);
        if(today.compareTo(s.getString("startDate"))>=0 && today.compareTo(s.getString("endDate"))<=0 &&
                selected(s,today) && receipt!=null && today.equals(receipt.optString("date")) && !receipt.isNull("checkIn") &&
                NativeRunPolicy.receiptAt(today,receipt.getString("checkIn"))<=now && find(s,today+"-EVENING")==null){
            add(s,today,"EVENING",evening(s,today,receipt.getString("checkIn")));
            JSONObject evening=find(s,today+"-EVENING");
            if(hasKnownReceipt(s,evening,now))completeFromKnownReceipt(evening);
            else if(evening.getLong("scheduledAt")<=now)resumePendingWindow(evening,now);
        }
        // A manually punched morning can be registered independently. Keep a visible evening
        // checkpoint even if the local app missed the card, without opening DingTalk early.
        if(officeHours && selected(s,today) && today.compareTo(s.getString("startDate"))>=0 &&
            today.compareTo(s.getString("endDate"))<=0 && find(s,today+"-EVENING")==null){
            long floor=LocalDate.parse(today).atStartOfDay(NativeRunPolicy.ZONE).plusMinutes(1140).toInstant().toEpochMilli();
            add(s,today,"EVENING",Math.max(floor,now+1000));
            find(s,today+"-EVENING").put("awaitingCheckIn",true);
        }
        save(c,s);
        try{cancelAlarms(c,s);armPending(c,s);}catch(Exception error){stopFailed(c,s,"alarm-registration-failed");throw error;}
    }
    /** Use a time the user actually read on today's official attendance card. Never infer it from the roster. */
    public static synchronized void recordVerifiedCheckIn(Context c,String date,String checkIn) throws Exception {
        JSONObject s=read(c);
        long now=System.currentTimeMillis();
        if(!s.optBoolean("enabled") || !s.optBoolean("arrivalWindows") ||
            !NativeRunPolicy.ZONE.equals(ZoneId.systemDefault()) ||
            !LocalDate.now(NativeRunPolicy.ZONE).toString().equals(date) || !selected(s,date) ||
            date.compareTo(s.getString("startDate"))<0 || date.compareTo(s.getString("endDate"))>0 ||
            NativeRunPolicy.receiptAt(date,checkIn)>now)throw new IllegalArgumentException("verified-receipt-invalid");
        JSONObject receipts=s.getJSONObject("receipts"),r=receipts.optJSONObject(date);
        if(r!=null && !r.isNull("checkIn") && NativeRunPolicy.receiptAt(date,r.getString("checkIn"))!=NativeRunPolicy.receiptAt(date,checkIn))
            throw new IllegalArgumentException("verified-receipt-conflict");
        JSONObject m=find(s,date+"-MORNING"),e=find(s,date+"-EVENING");
        if((m!=null && "running".equals(m.optString("status"))) || (e!=null && "running".equals(e.optString("status"))))
            throw new IllegalStateException("job-running");
        if(r==null){r=new JSONObject();receipts.put(date,r);}
        if(r.isNull("checkIn"))r.put("date",date).put("checkIn",checkIn).put("source","user-verified-official-card").put("capturedAt",now);
        if(m!=null && "pending".equals(m.optString("status")))completeFromKnownReceipt(m);
        if(e==null){
            add(s,date,"EVENING",evening(s,date,checkIn));e=find(s,date+"-EVENING");
            if(hasKnownReceipt(s,e,now))completeFromKnownReceipt(e);
            else if("pending".equals(e.optString("status")) && e.getLong("scheduledAt")<=now)resumePendingWindow(e,now);
        }else if(e.optBoolean("awaitingCheckIn") && "pending".equals(e.optString("status"))){
            e.put("awaitingCheckIn",false);
            long due=evening(s,date,checkIn);
            if(hasKnownReceipt(s,e,now))completeFromKnownReceipt(e);
            else if(due>=e.getLong("windowEndAt")||now>=e.getLong("windowEndAt"))expireWindow(e);
            else scheduleAt(e,Math.max(now+1000,due),now);
        }
        save(c,s);
        try{cancelAlarms(c,s);armPending(c,s);}catch(Exception error){stopFailed(c,s,"alarm-registration-failed");throw error;}
    }
    private static boolean hasKnownReceipt(JSONObject s,JSONObject j,long now) throws Exception {
        String date=j.optString("workDate");
        JSONObject r=s.getJSONObject("receipts").optJSONObject(date);
        if(r==null || !date.equals(r.optString("date")))return false;
        String key="MORNING".equals(j.optString("kind"))?"checkIn":"checkOut";
        try{return !r.isNull(key) && NativeRunPolicy.receiptAt(date,r.getString(key))<=now;}
        catch(RuntimeException invalid){return false;}
    }
    private static void completeFromKnownReceipt(JSONObject j) throws Exception {
        j.put("status","finished").put("outcome","MORNING".equals(j.optString("kind"))?"morning-verified":"evening-verified").put("confirmedFromReceipt",true);
    }
    private static void applyWindow(JSONObject s,JSONObject j) throws Exception {
        if(!s.optBoolean("arrivalWindows"))return;
        int end="MORNING".equals(j.getString("kind"))?600:s.getInt("eveningEndMinutes");
        long until=LocalDate.parse(j.getString("workDate")).atStartOfDay(NativeRunPolicy.ZONE).plusMinutes(end).toInstant().toEpochMilli();
        j.put("arrivalWindow",true).put("windowEndAt",until);
        if(j.getLong("scheduledAt")>until)expireWindow(j);
    }
    private static void expireWindow(JSONObject j) throws Exception {
        j.put("status","missed").put("outcome","arrival-window-expired");
    }
    private static void scheduleAt(JSONObject j,long at,long now) throws Exception {
        j.put("scheduledAt",at).put("scheduledElapsed",SystemClock.elapsedRealtime()+at-now).put("status","pending");
    }
    private static void resumePendingWindow(JSONObject j,long now) throws Exception {
        if(!"pending".equals(j.optString("status")))return;
        if(now>=j.getLong("windowEndAt"))expireWindow(j);
        else scheduleAt(j,now+1,now);
    }
    public static synchronized boolean manualTestAllowed(Context c,long now,long end) {
        JSONObject s=read(c);if(!s.optBoolean("enabled"))return true;
        JSONArray jobs=s.optJSONArray("jobs");if(jobs==null)return true;
        for(int i=0;i<jobs.length();i++) {
            JSONObject j=jobs.optJSONObject(i);if(j==null)continue;
            if("running".equals(j.optString("status")))return false;
            long at=j.optLong("scheduledAt");
            if("pending".equals(j.optString("status")) && at>=now-900000 && at<=end)return false;
        }
        return true;
    }
    public static synchronized boolean isJobRunning(Context c,String plan,String id) {
        JSONObject s=read(c), j=find(s,id);
        return s.optBoolean("enabled") && plan.equals(s.optString("planId")) && j!=null && "running".equals(j.optString("status"));
    }
    public static synchronized void configure(Context c,String start,String end,int morning,int floor,int duration,int margin,
                                               String verifiedDate,String verifiedCheckIn) throws Exception {
        configure(c,start,end,morning,floor,duration,margin,verifiedDate,verifiedCheckIn,127);
    }
    public static synchronized void configure(Context c,String start,String end,int morning,int floor,int duration,int margin,
                                               String verifiedDate,String verifiedCheckIn,int weekdays) throws Exception {
        configurePlan(c,start,end,morning,floor,duration,margin,verifiedDate,verifiedCheckIn,weekdays,null);
    }
    public static synchronized void configureRecurring(Context c,int morning,int floor,int duration,int margin,
                                                        int weekdays,JSONObject overrides) throws Exception {
        LocalDate today=LocalDate.now(NativeRunPolicy.ZONE);
        configurePlan(c,today.toString(),today.plusDays(LOOKAHEAD).toString(),morning,floor,duration,margin,null,null,
            weekdays,cleanOverrides(overrides,today));
    }
    private static JSONObject cleanOverrides(JSONObject source,LocalDate today) throws Exception {
        JSONObject result=new JSONObject();
        if(source!=null)for(java.util.Iterator<String> it=source.keys();it.hasNext();){
            String key=it.next();LocalDate date=LocalDate.parse(key);
            if(!key.equals(date.toString()) || !(source.opt(key) instanceof Boolean))throw new IllegalArgumentException("invalid-calendar-day");
            if(!date.isBefore(today))result.put(key,source.optBoolean(key));
        }
        return result;
    }
    private static boolean selected(JSONObject s,String date) throws Exception {
        JSONObject overrides=s.optJSONObject("overrides");
        if(overrides!=null && overrides.has(date))return overrides.optBoolean(date);
        return NativeTrialPlanner.selectedDay(date,s.getInt("weekdays"));
    }
    private static void configurePlan(Context c,String start,String end,int morning,int floor,int duration,int margin,
                                      String verifiedDate,String verifiedCheckIn,int weekdays,JSONObject overrides) throws Exception {
        NativeTrialPlanner.validate(start,end,morning,floor,duration,margin);
        NativeTrialPlanner.selectedDay(start,weekdays);
        long now=System.currentTimeMillis();
        LocalDate today=LocalDate.now(NativeRunPolicy.ZONE);
        if(LocalDate.parse(start).isBefore(today) || LocalDate.parse(start).isAfter(today.plusDays(30)))
            throw new IllegalArgumentException("trial-start-not-current");
        if(!NativeRunPolicy.ZONE.equals(ZoneId.systemDefault())) throw new IllegalStateException("office-zone-required");
        AlarmManager alarms=(AlarmManager)c.getSystemService(Context.ALARM_SERVICE);
        if(!alarms.canScheduleExactAlarms()) throw new IllegalStateException("exact-alarm-required");
        JSONObject old=read(c);
        JSONArray oldJobs=old.optJSONArray("jobs");
        if(oldJobs!=null) for(int i=0;i<oldJobs.length();i++)
            if("running".equals(oldJobs.getJSONObject(i).optString("status"))) throw new IllegalStateException("job-running");
        JSONObject s=new JSONObject();
        s.put("planId",UUID.randomUUID().toString()); s.put("enabled",true); s.put("startDate",start); s.put("endDate",end);
        s.put("zone","Asia/Shanghai"); s.put("morningMinutes",morning); s.put("eveningFloorMinutes",floor);
        s.put("durationMinutes",duration); s.put("marginMinutes",margin); s.put("chargingRequired",false);
        s.put("weekdays",weekdays);
        if(old.optBoolean("arrivalWindows")){
            if(floor>old.getInt("eveningEndMinutes"))throw new IllegalArgumentException("invalid-evening-window");
            s.put("arrivalWindows",true).put("eveningEndMinutes",old.getInt("eveningEndMinutes"));
        }
        if(overrides!=null){s.put("recurring",true);s.put("overrides",overrides);}
        s.put("jobs",new JSONArray()); s.put("receipts",new JSONObject()); s.put("reports",new JSONArray());
        retainHistory(s,old,overrides==null?start:today.minusDays(HISTORY_DAYS).toString(),end,now);
        if(verifiedDate!=null || verifiedCheckIn!=null) {
            if(verifiedDate==null || verifiedCheckIn==null || !verifiedDate.equals(today.toString()) ||
                verifiedDate.compareTo(start)<0 || verifiedDate.compareTo(end)>0 || NativeRunPolicy.receiptAt(verifiedDate,verifiedCheckIn)>now)
                throw new IllegalArgumentException("verified-receipt-invalid");
            JSONObject receipt=s.getJSONObject("receipts").optJSONObject(verifiedDate);
            if(receipt!=null && !receipt.isNull("checkIn") && !verifiedCheckIn.equals(receipt.optString("checkIn")))
                throw new IllegalArgumentException("verified-receipt-conflict");
            if(receipt==null || receipt.isNull("checkIn")) {
                receipt=new JSONObject();receipt.put("date",verifiedDate);receipt.put("checkIn",verifiedCheckIn);
                receipt.put("source","setup-verified-official-card");receipt.put("capturedAt",now);
                s.getJSONObject("receipts").put(verifiedDate,receipt);
            }
        }
        for(LocalDate day=LocalDate.parse(start);!day.isAfter(LocalDate.parse(end));day=day.plusDays(1)) {
            String date=day.toString();
            if(overrides!=null && !selected(s,date))continue;
            JSONObject receipt=s.getJSONObject("receipts").optJSONObject(date);
            boolean checkedIn=receipt!=null && !receipt.isNull("checkIn");
            if(find(s,date+"-MORNING")==null && !checkedIn && selected(s,date)) {
                long at=NativeTrialPlanner.morningAt(date,morning);
                JSONObject prior=find(old,date+"-MORNING");
                if(at>now || (s.optBoolean("arrivalWindows") && prior!=null && "pending".equals(prior.optString("status")) &&
                        prior.optLong("windowEndAt")>now)){
                    addReplanned(s,old,date,"MORNING",at);
                    JSONObject job=find(s,date+"-MORNING");
                    if(job.getLong("scheduledAt")<=now)resumePendingWindow(job,now);
                }
            }
            if(find(s,date+"-EVENING")!=null || !checkedIn)continue;
            // A completed shift keeps its original rule even when tomorrow's
            // settings are edited. Earlier test receipts still require checkout.
            if(completedReceipt(old,receipt,date,now) || (s.optBoolean("arrivalWindows") &&
                    hasKnownReceipt(s,new JSONObject().put("workDate",date).put("kind","EVENING"),now))) {
                add(s,date,"EVENING",NativeRunPolicy.receiptAt(date,receipt.getString("checkOut")));
                JSONObject done=find(s,date+"-EVENING");
                done.put("status","finished");done.put("outcome","evening-verified");done.put("confirmedFromReceipt",true);
                continue;
            }
            long at=evening(s,date,receipt.getString("checkIn"));
            addReplanned(s,old,date,"EVENING",at);
            JSONObject job=find(s,date+"-EVENING");
            if(completedReceipt(s,receipt,date,now)) {
                job.put("status","finished");job.put("outcome","evening-verified");job.put("confirmedFromReceipt",true);
            } else if(at<=now && job.optBoolean("arrivalWindow")) {
                resumePendingWindow(job,now);
            } else if(at<=now) {
                job.put("status","missed");job.put("outcome","overdue-not-replayed");
            }
        }
        boolean pending=false;
        JSONArray jobs=s.getJSONArray("jobs");
        for(int i=0;i<jobs.length();i++) pending |= "pending".equals(jobs.getJSONObject(i).optString("status"));
        if(!pending && overrides==null){s.put("enabled",false);s.put("stoppedReason","bounded-trial-ended");}
        if(overrides!=null)setRefreshDate(s,today);
        if(old.has("planId") && !c.getSharedPreferences(PREF,0).edit()
            .putString(old.optBoolean("recurring")?"previous_recurring_plan":"archive_"+old.getString("planId"),old.toString()).commit())
            throw new IllegalStateException("archive-save-failed");
        old.put("enabled",false); old.put("stoppedReason","replaced"); save(c,old);
        cancelAlarms(c,old);
        OneShotRunner.cancel(c);
        save(c,s);
        try {if(s.optBoolean("enabled"))armPending(c,s);} catch(Exception error){stopFailed(c,s,"alarm-registration-failed");throw error;}
    }
    private static boolean retainedDate(String date,String start,String end) {
        return date!=null && date.compareTo(start)>=0 && date.compareTo(end)<=0;
    }
    private static void retainHistory(JSONObject s,JSONObject old,String start,String end,long now) throws Exception {
        JSONObject receipts=old.optJSONObject("receipts");
        for(LocalDate day=LocalDate.parse(start);!day.isAfter(LocalDate.parse(end));day=day.plusDays(1)) {
            String date=day.toString();JSONObject r=receipts==null?null:receipts.optJSONObject(date);
            if(r!=null)s.getJSONObject("receipts").put(date,new JSONObject(r.toString()));
        }
        JSONArray reports=old.optJSONArray("reports");
        if(reports!=null)for(int i=0;i<reports.length();i++) {
            JSONObject r=reports.optJSONObject(i);
            if(r!=null && retainedDate(r.optString("workDate"),start,end))s.getJSONArray("reports").put(new JSONObject(r.toString()));
        }
        JSONArray jobs=old.optJSONArray("jobs");
        if(jobs==null)return;
        for(int i=0;i<jobs.length();i++) {
            JSONObject prior=jobs.optJSONObject(i);
            if(prior==null || !retainedDate(prior.optString("workDate"),start,end))continue;
            // Only untouched future jobs may be rebuilt. Failed, ambiguous,
            // completed and overdue jobs remain consumed across settings edits.
            if("pending".equals(prior.optString("status")) &&
                (prior.optLong("scheduledAt")>now || (prior.optBoolean("arrivalWindow") && prior.optLong("windowEndAt")>now)))continue;
            JSONObject kept=new JSONObject(prior.toString());
            kept.put("originPlanId",prior.optString("planId"));kept.put("planId",s.getString("planId"));
            if("pending".equals(kept.optString("status"))) {
                kept.put("status","missed");kept.put("outcome","overdue-not-replayed");
            }
            s.getJSONArray("jobs").put(kept);
        }
    }
    private static boolean completedReceipt(JSONObject rule,JSONObject receipt,String date,long now) {
        try {
            if(!date.equals(receipt.getString("date")) || receipt.isNull("checkIn") || receipt.isNull("checkOut"))return false;
            long out=NativeRunPolicy.receiptAt(date,receipt.getString("checkOut"));
            return out<=now && out>=evening(rule,date,receipt.getString("checkIn"));
        }catch(Exception ignored){return false;}
    }
    private static void addReplanned(JSONObject s,JSONObject old,String date,String kind,long at) throws Exception {
        add(s,date,kind,at);
        JSONObject prior=find(old,date+"-"+kind),job=find(s,date+"-"+kind);
        if(prior!=null && prior.optInt("deferrals")>0)job.put("deferrals",prior.optInt("deferrals"));
        if(prior!=null && prior.optInt("arrivalRetries")>0 && prior.optBoolean("arrivalWindow")){
            job.put("arrivalRetries",prior.getInt("arrivalRetries")).put("outcome",prior.optString("outcome"));
            scheduleAt(job,Math.max(prior.getLong("scheduledAt"),at),System.currentTimeMillis());
            applyWindow(s,job);
        }
    }
    private static long evening(JSONObject s,String date,String checkIn) throws Exception {
        return NativeTrialPlanner.eveningAt(date,checkIn,s.getInt("eveningFloorMinutes"),s.getInt("durationMinutes"),s.getInt("marginMinutes"));
    }
    private static void add(JSONObject s,String date,String kind,long at) throws Exception {
        JSONObject j=new JSONObject();
        j.put("id",date+"-"+kind);j.put("planId",s.getString("planId"));j.put("kind",kind);j.put("workDate",date);
        j.put("scheduledAt",at);j.put("scheduledElapsed",SystemClock.elapsedRealtime()+at-System.currentTimeMillis());
        j.put("status","pending");j.put("eveningFloorMinutes",s.getInt("eveningFloorMinutes"));
        j.put("durationMinutes",s.getInt("durationMinutes"));j.put("marginMinutes",s.getInt("marginMinutes"));
        applyWindow(s,j);
        s.getJSONArray("jobs").put(j);
    }
    private static JSONObject find(JSONObject s,String id) {
        if(id==null)return null;
        JSONArray jobs=s.optJSONArray("jobs");if(jobs==null)return null;
        for(int i=0;i<jobs.length();i++){JSONObject j=jobs.optJSONObject(i);if(j!=null && id.equals(j.optString("id")))return j;}
        return null;
    }
    private static PendingIntent pending(Context c,JSONObject j,int flags) {
        Intent i=new Intent(c,NativeScheduleReceiver.class).setAction("org.autoding.research.NATIVE_TRIAL")
            .setData(Uri.parse("autoding-trial://"+j.optString("planId")+"/"+j.optString("id")))
            .putExtra("plan_id",j.optString("planId")).putExtra("job_id",j.optString("id")).putExtra("scheduled_at",j.optLong("scheduledAt"));
        return PendingIntent.getBroadcast(c,0,i,flags|PendingIntent.FLAG_IMMUTABLE);
    }
    private static void arm(Context c,JSONObject j) {
        AlarmManager alarms=(AlarmManager)c.getSystemService(Context.ALARM_SERVICE);
        if(!alarms.canScheduleExactAlarms())throw new IllegalStateException("exact-alarm-required");
        PendingIntent show=PendingIntent.getActivity(c,303,new Intent(c,MainActivity.class),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        alarms.setAlarmClock(new AlarmManager.AlarmClockInfo(j.optLong("scheduledAt"),show),pending(c,j,PendingIntent.FLAG_UPDATE_CURRENT));
    }
    private static void armPending(Context c,JSONObject s) throws Exception {
        JSONArray jobs=s.getJSONArray("jobs");
        for(int i=0;i<jobs.length();i++){JSONObject j=jobs.getJSONObject(i);if("pending".equals(j.optString("status")))arm(c,j);}
        if(s.optBoolean("recurring"))armRefresh(c,s);
    }
    private static PendingIntent refreshIntent(Context c,JSONObject s,int flags) {
        Intent i=new Intent(c,NativeScheduleReceiver.class).setAction(REFRESH)
            .setData(Uri.parse("autoding-refresh://"+s.optString("planId")))
            .putExtra("plan_id",s.optString("planId"));
        return PendingIntent.getBroadcast(c,0,i,flags|PendingIntent.FLAG_IMMUTABLE);
    }
    private static void setRefreshDate(JSONObject s,LocalDate today) throws Exception {
        s.put("refreshAt",today.plusDays(7).atTime(12,0).atZone(NativeRunPolicy.ZONE).toInstant().toEpochMilli());
    }
    private static void armRefresh(Context c,JSONObject s) throws Exception {
        AlarmManager alarms=(AlarmManager)c.getSystemService(Context.ALARM_SERVICE);
        alarms.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP,s.getLong("refreshAt"),refreshIntent(c,s,PendingIntent.FLAG_UPDATE_CURRENT));
    }
    // Extend under the current plan ID so jobs that already ran (or are running)
    // are never recreated. The maintenance alarm does not open DingTalk.
    private static void rollWindow(JSONObject s,long now) throws Exception {
        LocalDate today=java.time.Instant.ofEpochMilli(now).atZone(NativeRunPolicy.ZONE).toLocalDate();
        LocalDate end=today.plusDays(LOOKAHEAD);
        String cutoff=today.minusDays(HISTORY_DAYS).toString();
        // Do not materialize an old shift again if the device clock goes backward.
        String previous=s.optString("historyFloor");
        if(cutoff.compareTo(previous)<0)cutoff=previous;
        s.put("historyFloor",cutoff);
        s.put("overrides",cleanOverrides(s.optJSONObject("overrides"),today));
        JSONArray jobs=s.getJSONArray("jobs"),kept=new JSONArray();
        for(int n=0;n<jobs.length();n++){
            JSONObject j=jobs.getJSONObject(n);
            if(j.optString("workDate").compareTo(cutoff)<0 && !"running".equals(j.optString("status")))continue;
            if("pending".equals(j.optString("status")) && j.getLong("scheduledAt")<now-900000L){
                if(j.optBoolean("arrivalWindow"))resumePendingWindow(j,now);
                else{j.put("status","missed");j.put("outcome","overdue-not-replayed");}
            }
            kept.put(j);
        }
        s.put("jobs",kept);
        JSONArray reports=s.getJSONArray("reports"),recent=new JSONArray();
        for(int n=0;n<reports.length();n++){
            JSONObject r=reports.getJSONObject(n);if(r.optString("workDate").compareTo(cutoff)>=0)recent.put(r);
        }
        s.put("reports",recent);
        JSONObject receipts=s.getJSONObject("receipts"),keptReceipts=new JSONObject();
        for(java.util.Iterator<String> it=receipts.keys();it.hasNext();){
            String key=it.next();if(key.compareTo(cutoff)>=0)keptReceipts.put(key,receipts.getJSONObject(key));
        }
        s.put("receipts",keptReceipts);
        for(LocalDate day=today;!day.isAfter(end);day=day.plusDays(1)){
            String date=day.toString();
            if(date.compareTo(cutoff)<0 || !selected(s,date) || find(s,date+"-MORNING")!=null)continue;
            JSONObject receipt=keptReceipts.optJSONObject(date);
            if(receipt!=null && !receipt.isNull("checkIn"))continue;
            long at=NativeTrialPlanner.morningAt(date,s.getInt("morningMinutes"));
            if(at>now)add(s,date,"MORNING",at);
        }
        s.put("endDate",end.toString());setRefreshDate(s,today);
    }
    static synchronized void onRefreshAt(Context c,Intent intent,long now) {
        JSONObject s=read(c);
        if(!s.optBoolean("enabled") || !s.optBoolean("recurring") || !s.optString("planId").equals(intent.getStringExtra("plan_id")))return;
        try{
            if(!NativeRunPolicy.ZONE.equals(ZoneId.systemDefault())){stopFailed(c,s,"office-zone-changed");return;}
            if(now<s.getLong("refreshAt")){armRefresh(c,s);return;}
            rollWindow(s,now);save(c,s);armPending(c,s);
        }catch(Exception error){stopFailed(c,s,"calendar-refresh-failed");}
    }
    private static void cancelAlarms(Context c,JSONObject s) {
        AlarmManager alarms=(AlarmManager)c.getSystemService(Context.ALARM_SERVICE);
        if(s.optBoolean("recurring")){
            PendingIntent refresh=refreshIntent(c,s,PendingIntent.FLAG_NO_CREATE);
            if(refresh!=null){alarms.cancel(refresh);refresh.cancel();}
        }
        JSONArray jobs=s.optJSONArray("jobs");if(jobs==null)return;
        for(int i=0;i<jobs.length();i++){JSONObject j=jobs.optJSONObject(i);if(j==null)continue;
            PendingIntent p=pending(c,j,PendingIntent.FLAG_NO_CREATE);if(p!=null){alarms.cancel(p);p.cancel();}}
    }
    private static void stopFailed(Context c,JSONObject s,String reason) {
        cancelAlarms(c,s);
        try{s.put("enabled",false);s.put("stoppedReason",reason);save(c,s);}catch(Exception ignored){}
    }
    public static synchronized void cancel(Context c) {
        try{cancelChecked(c);}catch(Exception ignored){
            // Legacy callers still get a best-effort immediate stop. Interactive
            // controls use cancelChecked to expose durable-state failures.
            try{cancelAlarms(c,read(c));}finally{OneShotRunner.cancel(c);}
        }
    }
    public static synchronized void cancelChecked(Context c) throws Exception {
        JSONObject s=read(c);
        s.put("enabled",false);s.put("stoppedReason","user-stopped");save(c,s);
        try{cancelAlarms(c,s);}finally{OneShotRunner.cancel(c);}
    }
    public static synchronized void onAlarm(Context c,Intent intent) {
        onAlarmAt(c,intent,System.currentTimeMillis());
    }
    /** Explicit clock seam for lifecycle fixtures; production uses the wall clock above. */
    static synchronized void onAlarmAt(Context c,Intent intent,long now) {
        JSONObject s=read(c),j=find(s,intent.getStringExtra("job_id"));
        if(!s.optBoolean("enabled") || j==null || !s.optString("planId").equals(intent.getStringExtra("plan_id")) ||
            !"pending".equals(j.optString("status")) || j.optLong("scheduledAt")!=intent.getLongExtra("scheduled_at",0))return;
        try {
            if(s.optBoolean("recurring") && !selected(s,j.getString("workDate")))return;
            boolean window=j.optBoolean("arrivalWindow");
            if(window && now>j.getLong("windowEndAt")){expireWindow(j);save(c,s);return;}
            if("MORNING".equals(j.optString("kind")) && !NativeRunPolicy.morningWindowOpen(now)) {
                j.put("status","missed");j.put("outcome","morning-outside-window");save(c,s);return;
            }
            if(!NativeRunPolicy.ZONE.equals(ZoneId.systemDefault()) || now<j.getLong("scheduledAt") ||
                (!window && !NativeTrialPlanner.due(j.getLong("scheduledAt"),now)) ||
                !j.getString("workDate").equals(java.time.Instant.ofEpochMilli(now).atZone(NativeRunPolicy.ZONE).toLocalDate().toString())){
                j.put("status","missed");j.put("outcome","date-zone-or-lateness-rejected");save(c,s);return;
            }
            if(window && hasKnownReceipt(s,j,now)){completeFromKnownReceipt(j);save(c,s);return;}
            if(window && !NativeTrialPlanner.due(j.getLong("scheduledAt"),now)){
                j.put("lateAlarmAt",j.getLong("scheduledAt"));scheduleAt(j,now,now);
            }
            j.put("status","running");j.put("startedAt",now);save(c,s);
            if(!OneShotRunner.startScheduled(c,new JSONObject(j.toString()))){
                j.put("status","failed");j.put("outcome","runner-busy-or-save-failed");save(c,s);
            }
        } catch(Exception error){stopFailed(c,s,"alarm-dispatch-failed");}
    }
    public static synchronized void onRunnerFinished(Context c,JSONObject evidence) {
        onRunnerFinishedAt(c,evidence,System.currentTimeMillis());
    }
    static synchronized void onRunnerFinishedAt(Context c,JSONObject evidence,long now) {
        JSONObject s=read(c),j=find(s,evidence.optString("jobId"));
        if(!s.optBoolean("enabled") || j==null || !"running".equals(j.optString("status")) ||
            !s.optString("planId").equals(evidence.optString("planId")) ||
            j.optLong("scheduledAt")!=evidence.optLong("scheduledAt"))return;
        try {
            boolean locationOnly=j.optBoolean("arrivalWindow") && mayRecheckLocation(evidence);
            JSONArray reports=s.getJSONArray("reports");
            if(locationOnly && j.optInt("arrivalRetries")>0){
                // Keep the most recent position-only report, plus every report involving attendance.
                // Otherwise a long month outside the office creates thousands of full JSON snapshots.
                JSONArray kept=new JSONArray();
                for(int i=0;i<reports.length();i++){
                    JSONObject prior=reports.getJSONObject(i);
                    if(!j.getString("id").equals(prior.optString("jobId")) || !j.getString("planId").equals(prior.optString("planId")) ||
                        !mayRecheckLocation(prior))kept.put(prior);
                }
                reports=kept;s.put("reports",reports);
            }
            reports.put(new JSONObject(evidence.toString()));
            String outcome=evidence.optString("outcome");j.put("status","finished");j.put("outcome",outcome);
            j.put("finishedAt",now);
            if("evening-checkin-unconfirmed".equals(outcome)&&j.optBoolean("awaitingCheckIn")&&
               !evidence.optBoolean("mutationPossible")&&!evidence.has("navigationRequestedAt")&&evidence.optInt("clickCount")==0){
                if(now+300000L<j.getLong("windowEndAt"))scheduleAt(j,now+300000L,now);
                else expireWindow(j);
            }
            if(locationOnly){
                long end=j.getLong("windowEndAt");
                if(hasKnownReceipt(s,j,now))completeFromKnownReceipt(j);
                else if(now>=end)expireWindow(j);
                else{
                    scheduleAt(j,Math.min(end,now+300000L),now);
                    j.put("arrivalRetries",j.optInt("arrivalRetries")+1);
                }
            }
            JSONObject r=evidence.optJSONObject("after");if(r==null || !r.optBoolean("accepted"))r=evidence.optJSONObject("before");
            boolean verified=outcome.equals("morning-verified") || outcome.equals("evening-verified") || outcome.equals("evening-deferred");
            if(verified && r!=null && r.optBoolean("accepted") && j.getString("workDate").equals(r.optString("date")) &&
                !r.isNull("checkIn")) {
                String date=r.getString("date");
                s.getJSONObject("receipts").put(date,new JSONObject(r.toString()));
                if(s.optBoolean("enabled") && "MORNING".equals(j.optString("kind"))) {
                    if(find(s,date+"-EVENING")==null) add(s,date,"EVENING",evening(s,date,r.getString("checkIn")));
                } else if(s.optBoolean("enabled") && outcome.equals("evening-deferred")) {
                    long at=evening(s,date,r.getString("checkIn"));
                    if(j.optBoolean("arrivalWindow") && at>j.getLong("windowEndAt"))expireWindow(j);
                    else if(at<=now || j.optInt("deferrals")>=2)j.put("outcome","invalid-deferral");
                    else {scheduleAt(j,at,now);j.put("deferrals",j.optInt("deferrals")+1);}
                }
            }
            boolean pending=false;
            JSONArray jobs=s.getJSONArray("jobs");
            for(int i=0;i<jobs.length();i++) {
                String status=jobs.getJSONObject(i).optString("status");
                pending |= status.equals("pending") || status.equals("running");
            }
            if(!pending && !s.optBoolean("recurring")){s.put("enabled",false);s.put("stoppedReason","bounded-trial-ended");}
            save(c,s);if(s.optBoolean("enabled"))armPending(c,s);
        } catch(Exception error){stopFailed(c,s,"completion-save-or-plan-failed");}
    }
    private static boolean mayRecheckLocation(JSONObject evidence) {
        if(evidence.optBoolean("mutationPossible") || evidence.has("navigationRequestedAt") || evidence.has("clickRequestedAt") ||
            !evidence.has("clickCount") || evidence.optInt("clickCount")!=0 || evidence.optInt("earlyConfirmationCount")!=0 ||
            !"check-location".equals(evidence.optString("stage")))return false;
        JSONObject site=evidence.optJSONObject("siteCheck");
        if(site==null || !evidence.optString("outcome").equals("site-"+site.optString("classification")))return false;
        switch(site.optString("classification")){
            case "outside":case "location-uncertain":case "location-unreliable":case "location-timeout":
            case "location-provider-timeout":case "location-read-failed":case "location-service-unavailable":case "location-busy":
            case "location-page-not-opened":case "location-page-unavailable":case "location-page-not-visible":return true;
            default:return false;
        }
    }
    public static synchronized void restore(Context c) {
        if(!((UserManager)c.getSystemService(Context.USER_SERVICE)).isUserUnlocked())return;
        JSONObject s=read(c);if(!s.optBoolean("enabled"))return;
        try {
            if(!NativeRunPolicy.ZONE.equals(ZoneId.systemDefault())){stopFailed(c,s,"office-zone-changed");OneShotRunner.cancel(c);return;}
            if(OneShotRunner.isActive())return;
            long now=System.currentTimeMillis();JSONArray jobs=s.getJSONArray("jobs");boolean future=false;
            for(int i=0;i<jobs.length();i++) {
                JSONObject j=jobs.getJSONObject(i);String status=j.optString("status");
                if(status.equals("running")){j.put("status","interrupted");j.put("outcome","interrupted-not-replayed");}
                else if(status.equals("pending")) {
                    if(j.getLong("scheduledAt")<=now && j.optBoolean("arrivalWindow")){
                        resumePendingWindow(j,now);future|="pending".equals(j.optString("status"));
                    }else if(j.getLong("scheduledAt")<=now){j.put("status","missed");j.put("outcome","overdue-not-replayed");}
                    else {future=true;j.put("scheduledElapsed",SystemClock.elapsedRealtime()+j.getLong("scheduledAt")-now);}
                }
            }
            cancelAlarms(c,s);
            if(s.optBoolean("recurring"))rollWindow(s,now);
            else if(!future){s.put("enabled",false);s.put("stoppedReason","bounded-trial-ended");}
            save(c,s);if(s.optBoolean("enabled"))armPending(c,s);
        }catch(Exception error){stopFailed(c,s,"restore-failed");}
    }
}
