package org.autoding.research;

import java.util.ArrayList;
import org.json.JSONArray;
import org.json.JSONObject;

public final class AttendanceDisplayHarness {
    private static JSONObject job(String date,String status,String outcome,long started,long finished) {
        return new JSONObject().put("workDate",date).put("kind","MORNING").put("id",date+"-MORNING")
            .put("status",status).put("outcome",outcome).put("startedAt",started).put("finishedAt",finished);
    }
    private static JSONObject report(JSONObject job) {
        return new JSONObject(job.toString()).put("jobId",job.optString("id")).put("clickCount",0);
    }
    private static void require(boolean ok,String reason) {if(!ok)throw new AssertionError(reason);}
    public static void main(String[] args){
        JSONObject timeout=job("2026-11-30","finished","site-location-timeout",10,20);
        JSONObject lock=job("2026-12-01","finished","native-unlock-failed",30,40);
        JSONObject missing=job("2026-11-27","missed","overdue-not-replayed",0,0);
        JSONObject future=job("2026-12-02","pending","",0,0);
        JSONObject detail=report(lock).put("unlockOutcome","pin-system-window-required");
        JSONObject old=report(job("2026-11-19","finished","site-outside",1,2));
        JSONObject schedule=new JSONObject().put("jobs",new JSONArray().put(timeout).put(lock).put(missing).put(future))
            .put("reports",new JSONArray().put(report(timeout)).put(old).put(detail));
        ArrayList<JSONObject> rows=AttendanceDisplay.history(schedule);
        require(rows.size()==4&&rows.get(0)==detail,"keep report details and history-only events; omit pending and duplicates");
        require(AttendanceDisplay.latest(rows,"2026-12-02","MORNING")==null,"do not borrow a prior day's outcome");
        require(AttendanceDisplay.describe(AttendanceDisplay.latest(rows,"2026-12-01","MORNING")).contains("系统密码输入界面"),"use unlock detail");
        require(AttendanceDisplay.describe(timeout).contains("未确认手机是否在范围内")&&AttendanceDisplay.describe(old).contains("100 米范围外"),"timeout is not outside");
        require(AttendanceDisplay.describe(job("2026-12-02","finished","site-location-provider-timeout",0,0)).contains("未及时收到位置")
            &&AttendanceDisplay.describe(job("2026-12-02","finished","site-location-page-not-opened",0,0)).contains("定位页未打开"),"page launch and radio timeout are distinct");
        require(AttendanceDisplay.describe(report(lock).put("unlockOutcome","pin-screen-not-interactive")).contains("屏幕仍未就绪")
            &&AttendanceDisplay.describe(report(lock).put("unlockOutcome","pin-system-window-lost")).contains("解锁前消失"),"new lock-screen evidence stays distinct");
        JSONObject uncertain=report(job("2026-12-01","finished","punch-result-unverified",50,60)).put("clickCount",1);
        require(AttendanceDisplay.describe(uncertain).contains("已尝试点击"),"consuming a click is not delivery");
        uncertain.put("clickOutcome","checkin-node-click-requested");
        require(AttendanceDisplay.describe(uncertain).contains("已发出打卡点击"),"requested click without receipt");
        uncertain.put("outcome","morning-verified");
        require(AttendanceDisplay.describe(uncertain).contains("回执已核实"),"verified receipt outranks click");
        JSONObject navigated=report(job("2026-12-02","finished","attendance-navigation-failed",60,70)).put("mutationPossible",true);
        require(AttendanceDisplay.describe(navigated).contains("可能已极速打卡"),"zero clicks after navigation is ambiguous");
        JSONObject deferred=report(job("2026-12-01","finished","evening-deferred",100,120)).put("kind","EVENING").put("jobId","2026-12-01-EVENING");
        JSONObject running=new JSONObject(deferred.toString()).put("id",deferred.optString("jobId")).put("status","running").put("startedAt",130);
        JSONObject second=new JSONObject().put("jobs",new JSONArray().put(running)).put("reports",new JSONArray().put(deferred));
        ArrayList<JSONObject> attempts=AttendanceDisplay.history(second);
        require(attempts.size()==2&&attempts.get(0)==running&&"正在执行".equals(AttendanceDisplay.describe(running)),"an active retry is newer than the retained deferral");
        JSONObject pending=job("2026-12-01","pending","site-outside",0,0).put("arrivalWindow",true).put("arrivalRetries",1);
        require(AttendanceDisplay.waitingForSite(AttendanceDisplay.job(new JSONArray().put(future).put(pending),"2026-12-01","MORNING"))&&!AttendanceDisplay.waitingForSite(future),"only a pending matching job after its first check waits for the site");
        JSONObject checkout=report(job("2026-12-01","finished","evening-verified",50,60)).put("kind","EVENING");
        JSONObject after=new JSONObject().put("accepted",true).put("date","2026-12-01").put("checkOut","18:37");
        checkout.put("after",after).put("clickCount",1);
        require(AttendanceDisplay.receiptOrigin(checkout,"checkOut","18:37")==AttendanceDisplay.ReceiptOrigin.NEW&&AttendanceDisplay.describe(checkout).contains("本次下班打卡成功"),"identify a verified new checkout");
        require(AttendanceDisplay.receiptOrigin(checkout,"checkOut","18:38")==AttendanceDisplay.ReceiptOrigin.UNKNOWN,"do not attribute a different time to this run");
        checkout.put("clickCount",0);
        require(AttendanceDisplay.receiptOrigin(checkout,"checkOut","18:37")==AttendanceDisplay.ReceiptOrigin.UNKNOWN,"an unqualified receipt does not prove a new punch");
        checkout.put("existingPunch",true);
        require(AttendanceDisplay.describe(checkout).contains("未重复打卡"),"an existing official receipt is not credited to this run");
        checkout.put("existingPunch",false).put("successModal",new JSONObject().put("date","2026-12-01").put("checkOut","18:37"));
        require(AttendanceDisplay.receiptOrigin(checkout,"checkOut","18:37")==AttendanceDisplay.ReceiptOrigin.NEW,"instant punch can be verified without an application click");
        require(AttendanceDisplay.describe(report(job("2026-12-01","finished","arrival-window-closed",50,60)).put("mutationPossible",true)).contains("回执未核实"),"late return after navigation must retain the uncertain outcome");
        System.out.println("Attendance display: all regression cases passed.");
    }
}
