package org.autoding.research;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import org.json.JSONArray;
import org.json.JSONObject;

/** Read-only presentation of scheduler records. A click request is not an attendance receipt. */
final class AttendanceDisplay {
    private AttendanceDisplay() {}

    static String code(JSONObject entry) {
        String state=entry.optString("status");
        if("pending".equals(state)||"running".equals(state))return state; // A deferred job can still carry its old outcome.
        String outcome=entry.optString("outcome");
        return outcome.isEmpty()?state:outcome;
    }
    static long at(JSONObject entry) {
        if("running".equals(code(entry)))return entry.optLong("startedAt");
        if(entry.optLong("finishedAt")>0)return entry.optLong("finishedAt");
        if(entry.optLong("firedAt")>0)return entry.optLong("firedAt");
        return entry.optLong("startedAt")>0?entry.optLong("startedAt"):entry.optLong("scheduledAt");
    }
    static ArrayList<JSONObject> history(JSONObject schedule) {
        ArrayList<JSONObject> rows=new ArrayList<>();
        HashMap<String,JSONObject> latest=new HashMap<>();
        JSONArray reports=schedule.optJSONArray("reports"),jobs=schedule.optJSONArray("jobs");
        for(int i=0;reports!=null&&i<reports.length();i++){
            JSONObject r=reports.optJSONObject(i);
            if(r==null||r.optString("jobId").isEmpty())continue;
            rows.add(r);
            String id=r.optString("jobId");JSONObject prior=latest.get(id);
            if(prior==null||at(r)>=at(prior))latest.put(id,r);
        }
        for(int i=0;jobs!=null&&i<jobs.length();i++){
            JSONObject j=jobs.optJSONObject(i);
            if(j==null||"pending".equals(code(j)))continue;
            JSONObject r=latest.get(j.optString("id"));
            if(r!=null&&"finished".equals(j.optString("status"))&&code(r).equals(code(j))
                    &&r.optString("workDate").equals(j.optString("workDate"))
                    &&r.optString("kind").equals(j.optString("kind")))continue;
            rows.add(j);
        }
        rows.sort(Comparator.comparingLong(AttendanceDisplay::at).reversed());
        return rows;
    }
    static JSONObject latest(ArrayList<JSONObject> rows,String date,String kind) {
        for(JSONObject row:rows)if(date.equals(row.optString("workDate"))&&kind.equals(row.optString("kind")))return row;
        return null;
    }
    static JSONObject job(JSONArray jobs,String date,String kind) {
        for(int i=0;jobs!=null&&i<jobs.length();i++){
            JSONObject j=jobs.optJSONObject(i);
            if(j!=null&&date.equals(j.optString("workDate"))&&kind.equals(j.optString("kind")))return j;
        }
        return null;
    }
    static boolean waitingForSite(JSONObject j){
        return j!=null&&"pending".equals(j.optString("status"))&&j.optBoolean("arrivalWindow")&&j.optInt("arrivalRetries")>0;
    }
    enum ReceiptOrigin { EXISTING, NEW, UNKNOWN }
    static ReceiptOrigin receiptOrigin(JSONObject row,String key,String time){
        if(row==null||!("checkIn".equals(key)?"morning-verified":"evening-verified").equals(code(row)))return ReceiptOrigin.UNKNOWN;
        if(row.optBoolean("existingPunch")||row.optBoolean("confirmedFromReceipt"))return ReceiptOrigin.EXISTING;
        JSONObject after=row.optJSONObject("after"),modal=row.optJSONObject("successModal");
        if(after==null||!after.optBoolean("accepted")||!row.optString("workDate").equals(after.optString("date"))||after.isNull(key)||after.optString(key).isEmpty()||
            (time!=null&&!time.equals(after.optString(key))))return ReceiptOrigin.UNKNOWN;
        boolean successModal=modal!=null&&after.optString("date").equals(modal.optString("date"))&&after.optString(key).equals(modal.optString(key));
        return row.optInt("clickCount")>0||successModal?ReceiptOrigin.NEW:ReceiptOrigin.UNKNOWN;
    }
    private static String verified(JSONObject row,String shift){
        ReceiptOrigin origin=receiptOrigin(row,"上班".equals(shift)?"checkIn":"checkOut",null);
        if(origin==ReceiptOrigin.EXISTING)return "已有"+shift+"回执，未重复打卡";
        if(origin==ReceiptOrigin.NEW)return "本次"+shift+"打卡成功，新回执已核实";
        return shift+"回执已核实";
    }
    static String describe(JSONObject row) {
        String value=code(row);
        switch(value){
            case "morning-verified": return verified(row,"上班");
            case "evening-verified": return verified(row,"下班");
            case "evening-deferred": return "已按签到时间顺延下班打卡";
            case "pending": return "等待执行";
            case "running": return "正在执行";
            case "site-location-timeout": return "定位超时，未确认手机是否在范围内；未发起打卡";
            case "site-location-provider-timeout": return "已开始定位，但未及时收到位置；未发起打卡";
            case "site-location-service-unavailable": return "定位服务未能启动；请检查位置权限及华为后台运行设置";
            case "site-location-page-not-opened": case "site-location-page-unavailable": return "定位页未打开，未发起打卡；请检查应用后台运行设置";
            case "site-location-page-not-visible": case "site-location-page-left": return "定位页未停留在前台，未发起打卡";
            case "site-outside": return "手机在工作地点 100 米范围外，未发起打卡";
            case "site-location-permission-required": return "未获得精确定位权限，未发起打卡";
            case "site-location-disabled": return "手机定位未开启，未发起打卡";
            case "site-check-inactive": return "工作地点检查未生效，未发起打卡";
            case "site-location-uncertain": return "定位精度不足以判断是否在范围内，未发起打卡";
            case "native-unlock-failed":
                switch(row.optString("unlockOutcome")){
                    case "pin-system-window-required": case "pin-system-window-not-seen": case "pin-window-unavailable": return "未确认系统密码输入界面，未发起打卡";
                    case "pin-system-window-lost": return "系统锁屏界面在解锁前消失，未发起打卡";
                    case "pin-screen-not-interactive": return "唤醒后屏幕仍未就绪，未发起打卡";
                    default: return "手机解锁未完成，未发起打卡";
                }
            default: break;
        }
        if(value.startsWith("site-"))return "未确认手机位置，未发起打卡";
        String click=row.optString("clickOutcome");
        if("checkin-node-click-requested".equals(click)||"checkout-node-click-requested".equals(click)
                ||"checkin-gesture-completed".equals(click)||"checkout-gesture-completed".equals(click))
            return "已发出打卡点击，回执未核实；请查看钉钉记录";
        if(row.optInt("clickCount")>0)return "已尝试点击，未确认是否成功；请查看钉钉记录";
        if(row.optBoolean("mutationPossible"))return "钉钉可能已极速打卡，回执未核实；请查看钉钉记录";
        switch(value){
            case "arrival-window-expired": case "arrival-window-closed": return "打卡时段已结束，未再尝试";
            case "evening-checkin-unconfirmed": return "未核实今日上班回执，请在钉钉确认";
            case "morning-outside-window": return "已超过上班打卡时段，未执行";
            case "date-zone-or-lateness-rejected": return "触发时间与班表不符，已跳过";
            case "missed": case "overdue-not-replayed": return "已错过定时时间，未补打";
            case "interrupted-not-replayed": return "执行中断，请查看钉钉记录";
            case "cancelled": return "已取消";
            default: return "结果未核实，请查看钉钉记录";
        }
    }
}
