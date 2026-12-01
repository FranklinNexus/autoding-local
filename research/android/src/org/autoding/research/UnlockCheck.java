package org.autoding.research;

import android.accessibilityservice.AccessibilityService;
import android.app.AlarmManager;
import android.app.KeyguardManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.PowerManager;
import org.json.JSONObject;

/** A single lock/unlock readiness check, with no attendance navigation. */
public final class UnlockCheck extends BroadcastReceiver {
    private static boolean running;
    static boolean busy(){return running;}
    static void cancelPending(Context c){
        PendingIntent target=PendingIntent.getBroadcast(c,530,new Intent(c,UnlockCheck.class),PendingIntent.FLAG_NO_CREATE|PendingIntent.FLAG_IMMUTABLE);
        if(target!=null){((AlarmManager)c.getSystemService(Context.ALARM_SERVICE)).cancel(target);target.cancel();}
        JSONObject report=ProbeState.saved(c).optJSONObject("unlockCheck");
        if(report!=null&&"scheduled".equals(report.optString("status")))try{report.put("status","cancelled").put("outcome","cancelled");ProbeState.putChecked(c,"unlockCheck",report);}catch(Exception ignored){}
        if(running)NativeUnlock.cancel();
    }
    static void schedule(Context c)throws Exception{schedule(c,false);}
    static void schedule(Context c,boolean withSite)throws Exception{
        long now=System.currentTimeMillis();
        JSONObject trial=ProbeState.saved(c).optJSONObject("trial");
        if(running||OneShotRunner.isActive()||(trial!=null&&"scheduled".equals(trial.optString("status")))||!NativeTrialScheduler.manualTestAllowed(c,now,now+180000))throw new IllegalStateException("near-scheduled-job");
        if(withSite&&!SiteLocationStore.active(c))throw new IllegalStateException("site-check-inactive");
        if(SiteLocationActivity.isChecking())throw new IllegalStateException("trial-already-running");
        if(ProbeAccessibilityService.active==null||!ProbeState.unlockReady(c))throw new IllegalStateException("setup-required");
        AlarmManager alarms=(AlarmManager)c.getSystemService(Context.ALARM_SERVICE);
        if(!alarms.canScheduleExactAlarms())throw new IllegalStateException("exact-alarm-required");
        String id=java.util.UUID.randomUUID().toString();long at=now+60000;
        JSONObject report=new JSONObject().put("id",id).put("status","scheduled").put("scheduledAt",at).put("withSite",withSite);
        if(!ProbeState.putChecked(c,"unlockCheck",report))throw new IllegalStateException("check-save-failed");
        PendingIntent target=PendingIntent.getBroadcast(c,530,new Intent(c,UnlockCheck.class).putExtra("id",id),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        PendingIntent show=PendingIntent.getActivity(c,531,new Intent(c,MainActivity.class),PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
        try{alarms.setAlarmClock(new AlarmManager.AlarmClockInfo(at,show),target);}
        catch(Exception e){report.put("status","finished").put("outcome","alarm-registration-failed");ProbeState.putChecked(c,"unlockCheck",report);target.cancel();throw e;}
    }
    @Override public void onReceive(Context c,Intent i){
        JSONObject report=ProbeState.saved(c).optJSONObject("unlockCheck");
        if(report==null||!"scheduled".equals(report.optString("status"))||!report.optString("id").equals(i.getStringExtra("id")))return;
        try{
            long now=System.currentTimeMillis();
            report.put("firedAt",now).put("status","running");
            if(!ProbeState.putChecked(c,"unlockCheck",report))return;
            JSONObject trial=ProbeState.saved(c).optJSONObject("trial");
            if(running||OneShotRunner.isActive()||(trial!=null&&"scheduled".equals(trial.optString("status")))||now<report.optLong("scheduledAt")||now-report.optLong("scheduledAt")>60000||!NativeTrialScheduler.manualTestAllowed(c,now,now+90000)){
                report.put("status","finished").put("outcome","check-skipped-busy-or-expired");ProbeState.putChecked(c,"unlockCheck",report);return;
            }
            KeyguardManager guard=(KeyguardManager)c.getSystemService(Context.KEYGUARD_SERVICE);
            report.put("lockedAtStart",guard.isKeyguardLocked());
            running=true;
            PowerManager.WakeLock wake=((PowerManager)c.getSystemService(Context.POWER_SERVICE)).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"AutoDing:unlock-check");wake.acquire(90000);
            ProbeAccessibilityService.requestNativeUnlock(c,(success,code)->{
                try{
                    boolean unlocked=!guard.isKeyguardLocked();
                    report.put("unlockOutcome",code).put("unlocked",unlocked).put("outcome",success&&unlocked?"unlock-verified":"unlock-check-failed");
                    if(success&&unlocked&&report.optBoolean("withSite")){
                        ProbeState.putChecked(c,"unlockCheck",report);
                        SiteLocationActivity.check(c,result->{
                            try{report.put("siteCheck",result).put("outcome","site-"+result.optString("classification","location-unreliable"));}catch(Exception ignored){}
                            complete(c,report,wake);
                        });
                        return;
                    }
                }catch(Exception ignored){}
                complete(c,report,wake);
            });
        }catch(Exception ignored){running=false;try{report.put("status","finished").put("outcome","unlock-check-failed");ProbeState.putChecked(c,"unlockCheck",report);}catch(Exception unused){}}
    }
    private static void complete(Context c,JSONObject report,PowerManager.WakeLock wake){
        try{
            KeyguardManager guard=(KeyguardManager)c.getSystemService(Context.KEYGUARD_SERVICE);
            if(report.optBoolean("lockedAtStart")&&!guard.isKeyguardLocked()&&ProbeAccessibilityService.active!=null)
                report.put("relockRequested",ProbeAccessibilityService.active.performGlobalAction(AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN));
            report.put("status","finished").put("finishedAt",System.currentTimeMillis());ProbeState.putChecked(c,"unlockCheck",report);
        }catch(Exception ignored){}finally{running=false;if(wake.isHeld())wake.release();}
    }
}
