package org.autoding.research;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.TimePickerDialog;
import android.app.DatePickerDialog;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.BatteryManager;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.NumberPicker;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import org.json.JSONArray;
import org.json.JSONObject;

/** Phone-first controls. Opening this page never changes an attendance plan. */
public final class MainActivity extends Activity {
    private static final int INK=0xff182923, MUTED=0xff4f6259, GREEN=0xff096a55, BG=0xfff9faf8;
    private final Handler handler=new Handler();
    private TextView stateTitle,nextTime,nextDetail,dateWindow,todayReceipt,ruleSummary,testState,readiness;
    private TextView datedRecords,manualRecord,livePower;
    private Switch enabled;
    private Button testButton,cancelTest,moreButton;
    private LinearLayout moreContent,homePage,settingsPage;
    private ScrollView scroll;
    private TextView actionNeeded;
    private boolean inSettings;
    private boolean moreExpanded,manualBusy;
    private boolean refreshing;
    private AlertDialog testCountdownDialog;
    private String countdownTrialId;
    private final Runnable tick=new Runnable(){public void run(){refresh();handler.postDelayed(this,1000);}};

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        scroll=new ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(BG);
        LinearLayout page=column();page.setPadding(dp(20),dp(20),dp(20),dp(28));scroll.addView(page);setContentView(scroll);
        homePage=column();settingsPage=column();page.addView(homePage);page.addView(settingsPage);
        LinearLayout heading=row();homePage.addView(heading);
        heading.addView(text("AutoDing",26,INK,true),new LinearLayout.LayoutParams(0,-2,1));
        headerAction(heading,"设置",()->showPage(true));
        buildHome(homePage);
        LinearLayout settingsHeading=row();settingsPage.addView(settingsHeading);
        settingsHeading.addView(text("设置",24,INK,true),new LinearLayout.LayoutParams(0,-2,1));
        headerAction(settingsHeading,"返回首页",()->showPage(false));
        buildMore(settingsPage);
        setMoreExpanded(saved!=null&&saved.getBoolean("more_expanded",false));
        showPage(saved!=null&&saved.getBoolean("settings_page",false));
        refresh();
        if(getIntent().getBooleanExtra("pin_setup",false))startActivity(new Intent(this,PinSetupActivity.class));
    }
    private void buildHome(LinearLayout page){
        LinearLayout hero=card(page,BG),row=row();hero.addView(row);
        stateTitle=text("自动打卡",19,INK,true);row.addView(stateTitle,new LinearLayout.LayoutParams(0,-2,1));
        enabled=new Switch(this);enabled.setTextColor(GREEN);enabled.setTextSize(15);
        enabled.setContentDescription("开启或关闭定时打卡");enabled.setMinHeight(dp(48));row.addView(enabled);
        enabled.setOnCheckedChangeListener((v,on)->{if(!refreshing){refresh();if(on)editSchedule();else stopSchedule();}});
        space(hero,10);hero.addView(text("下一步",16,MUTED,false));
        nextTime=text("—",36,INK,true);hero.addView(nextTime);nextDetail=text("",17,INK,false);hero.addView(nextDetail);
        dateWindow=text("",15,MUTED,false);space(hero,6);hero.addView(dateWindow);
        actionNeeded=text("",15,0xff804613,true);hero.addView(actionNeeded);
        LinearLayout actions=row();hero.addView(actions);
        Button calendar=button(actions,"排班日历",true,this::editCalendar);
        Button times=button(actions,"调整时间",false,this::editSchedule);
        LinearLayout.LayoutParams primary=new LinearLayout.LayoutParams(0,-2,1);primary.topMargin=dp(14);primary.rightMargin=dp(5);calendar.setLayoutParams(primary);
        LinearLayout.LayoutParams secondary=new LinearLayout.LayoutParams(0,-2,1);secondary.topMargin=dp(14);secondary.leftMargin=dp(5);times.setLayoutParams(secondary);
        LinearLayout today=card(page,BG),head=row();today.addView(head);
        head.addView(text("今日考勤",19,INK,true),new LinearLayout.LayoutParams(0,-2,1));
        headerAction(head,"查看记录",this::showHistory);
        todayReceipt=text("",17,INK,false);space(today,6);today.addView(todayReceipt);
        manualCard=button(today,"登记今天的手动上班卡",false,this::registerManualCard);
    }
    private Button manualCard;
    private void registerManualCard(){
        final String day=today();
        android.widget.EditText value=new android.widget.EditText(this);
        value.setSingleLine(true);value.setHint("钉钉回执时间 HH:mm");value.setTextSize(18);
        LinearLayout wrap=column();wrap.setPadding(dp(24),0,dp(24),0);wrap.addView(value);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("登记手动上班卡").setMessage("请输入今天钉钉上班回执的实际时间，只用于安排晚班。")
            .setView(wrap).setNegativeButton("取消",null).setPositiveButton("登记",null).create();
        dialog.setOnShowListener(ignore->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->{
            String entered=value.getText().toString().trim();
            if(!entered.matches("([01]\\d|2[0-3]):[0-5]\\d")){value.setError("请输入 24 小时制 HH:mm");return;}
            try{NativeTrialScheduler.recordVerifiedCheckIn(this,day,entered);dialog.dismiss();refresh();notice("已按实际签到时间安排晚班");}
            catch(Exception e){value.setError("请核对日期、回执时间和排班状态");}
        }));dialog.show();
    }
    private void buildMore(LinearLayout page){
        LinearLayout conditions=card(page,BG);
        conditions.addView(text("打卡规则",18,INK,true));ruleSummary=text("",16,INK,false);space(conditions,6);conditions.addView(ruleSummary);
        button(conditions,"到院检查时段",false,this::editArrivalWindow);
        button(conditions,"工作地点",false,()->startActivity(new Intent(this,SiteLocationActivity.class)));
        button(conditions,"权限与解锁",false,this::showSettings);
        readiness=text("",15,MUTED,false);space(conditions,8);conditions.addView(readiness);
        moreButton=button(page,"测试与诊断",false,()->{
            if(manualBusy&&moreExpanded){notice("当前测试的倒计时和取消按钮保留显示。");return;}
            setMoreExpanded(!moreExpanded);
        });
        moreContent=column();page.addView(moreContent,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout test=card(moreContent,Color.WHITE);test.addView(text("测试手机独立运行",18,INK,true));
        space(test,8);test.addView(text("启动倒计时后拔线、锁屏。支持电池或充电头。",13,MUTED,false));
        testState=text("",14,INK,false);space(test,12);test.addView(testState);
        testButton=button(test,"准备测试",true,this::prepareTest);cancelTest=button(test,"取消这次测试",false,this::cancelManualTest);
        conditions=card(moreContent,BG);conditions.addView(text("解锁与电源",18,INK,true));
        livePower=text("",15,MUTED,false);space(conditions,6);conditions.addView(livePower);
        button(conditions,"仅测试解锁（60 秒后）",false,()->new AlertDialog.Builder(this).setTitle("解锁自检").setMessage("60 秒后仅验证锁屏解锁，随后请求重新锁屏。请安排后按电源键锁屏。不会打开钉钉。").setNegativeButton("取消",null).setPositiveButton("开始自检",(d,w)->{try{UnlockCheck.schedule(this);notice("已安排 60 秒后解锁自检。");}catch(Exception e){notice(errorText(e));}}).show());
        button(conditions,"测试定时定位",false,()->new AlertDialog.Builder(this).setTitle("测试解锁和工作地点").setMessage("60 秒后按定时打卡的方式检查工作地点，到定位结果就结束。不会打开钉钉或提交考勤。想测试锁屏状态，可以在倒计时内锁屏。").setNegativeButton("取消",null).setPositiveButton("开始自检",(d,w)->{try{UnlockCheck.schedule(this,true);notice("已安排 60 秒后自检。");}catch(Exception e){notice(errorText(e));}}).show());
        button(conditions,"取消待执行的自检",false,()->{UnlockCheck.cancelPending(this);refresh();});
        LinearLayout logs=card(moreContent,BG);logs.addView(text("最近运行",18,INK,true));
        datedRecords=text("",15,INK,false);space(logs,6);logs.addView(datedRecords);
        manualRecord=text("",15,MUTED,false);space(logs,10);logs.addView(manualRecord);
        button(moreContent,"导出诊断报告",false,()->startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).setType("application/json").addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE,"AutoDing-diagnostics-"+today()+".json"),61));
        button(moreContent,"高级诊断",false,()->startActivity(new Intent(this,DiagnosticsActivity.class)));
    }
    private void setMoreExpanded(boolean expanded){
        moreExpanded=expanded;
        if(moreContent!=null)moreContent.setVisibility(expanded?View.VISIBLE:View.GONE);
        if(moreButton!=null){label(moreButton,expanded?"收起测试与诊断":"测试与诊断");moreButton.setContentDescription("测试与诊断，"+(expanded?"已展开":"已折叠"));}
    }
    private void showPage(boolean settings){
        inSettings=settings;homePage.setVisibility(settings?View.GONE:View.VISIBLE);settingsPage.setVisibility(settings?View.VISIBLE:View.GONE);
        setTitle(settings?"设置":"AutoDing");scroll.scrollTo(0,0);
    }
    @Override public void onBackPressed(){if(inSettings)showPage(false);else super.onBackPressed();}
    @Override public void onResume(){super.onResume();rememberManual();dismissStaleTestDialog();handler.removeCallbacks(tick);handler.post(tick);}
    @Override public void onPause(){handler.removeCallbacks(tick);rememberManual();super.onPause();}
    @Override protected void onSaveInstanceState(Bundle state){state.putBoolean("more_expanded",moreExpanded);state.putBoolean("settings_page",inSettings);super.onSaveInstanceState(state);}
    @Override protected void onDestroy(){handler.removeCallbacks(tick);if(testCountdownDialog!=null)testCountdownDialog.dismiss();super.onDestroy();}
    private void dismissStaleTestDialog(){
        if(testCountdownDialog==null)return;
        JSONObject trial=ProbeState.saved(this).optJSONObject("trial");
        if(trial==null||!"scheduled".equals(trial.optString("status"))||!trial.optString("id").equals(countdownTrialId)){
            testCountdownDialog.dismiss();testCountdownDialog=null;countdownTrialId=null;
        }
    }
    @Override protected void onNewIntent(Intent intent){super.onNewIntent(intent);setIntent(intent);if(intent.getBooleanExtra("pin_setup",false))startActivity(new Intent(this,PinSetupActivity.class));}

    private void refresh(){
        if(enabled==null)return;
        JSONObject status=ProbeState.status(this),s=NativeTrialScheduler.status(this);
        boolean on=s.optBoolean("enabled");refreshing=true;enabled.setChecked(on);refreshing=false;
        JSONArray jobs=s.optJSONArray("jobs");JSONObject next=null,due=null;boolean running=false,overdue=false;
        long now=System.currentTimeMillis();
        if(jobs!=null)for(int i=0;i<jobs.length();i++){
            JSONObject j=jobs.optJSONObject(i);if(j==null)continue;
            running|="running".equals(j.optString("status"));
            if("pending".equals(j.optString("status"))){
                if(j.optLong("scheduledAt")<=now){
                    if(j.optBoolean("arrivalWindow")&&now<=j.optLong("windowEndAt")){
                        if(due==null||j.optLong("scheduledAt")<due.optLong("scheduledAt"))due=j;
                    }else overdue=true;
                }
                else if(next==null||j.optLong("scheduledAt")<next.optLong("scheduledAt"))next=j;
            }
        }
        if(due!=null)next=due;
        label(enabled,on?"已开启":"已关闭");
        if(on&&running){label(nextTime,"执行中");label(nextDetail,"完成后请查看下方结果");}
        else if(on&&next!=null){
            String heading=AttendanceDisplay.waitingForSite(next)?("site-outside".equals(next.optString("outcome"))?"等待到院":"等待定位"):next==due?"等待检查":time(next.optLong("scheduledAt"),"HH:mm");
            label(nextTime,heading);
            label(nextDetail,dayLabel(next.optString("workDate"))+" · "+kind(next)+(next.optBoolean("arrivalWindow")?"\n"+pendingDetail(next,now):""));
        }
        else {label(nextTime,on?(s.optBoolean("recurring")&&!overdue?"暂无近期排班":"待核对"):"已暂停");label(nextDetail,on?(s.optBoolean("recurring")&&!overdue?"按每周规则自动续排":"请查看下方执行结果"):"开启时将确认待执行的安排");}
        String window=s.optBoolean("recurring")?weekdays(s.optInt("weekdays",31))+" · 北京时间":s.has("startDate")?s.optString("startDate")+" 至 "+s.optString("endDate")+" · 北京时间":"尚未排班";
        label(dateWindow,window);
        boolean arrival=s.optBoolean("arrivalWindows");
        String rules="上班　"+hm(s.optInt("morningMinutes",480))+(arrival?" 至 10:00":"")+"\n下班　最早 "+hm(s.optInt("eveningFloorMinutes",1110))+"，且距签到满 "+duration(s.optInt("durationMinutes",540)+s.optInt("marginMinutes",10)).trim()+(arrival?"；"+hm(s.optInt("eveningEndMinutes"))+" 截止\n时段内先查位置；进入工作地点后核对钉钉，已有卡就跳过。":"");
        label(ruleSummary,rules);
        String date=today();
        JSONObject receipts=s.optJSONObject("receipts"),r=receipts==null?null:receipts.optJSONObject(date);
        java.util.ArrayList<JSONObject> history=AttendanceDisplay.history(s);
        JSONObject morning=AttendanceDisplay.latest(history,date,"MORNING"),evening=AttendanceDisplay.latest(history,date,"EVENING");
        boolean rest=s.optBoolean("recurring")&&!WorkCalendarDialog.isWorkday(LocalDate.now(NativeRunPolicy.ZONE),s.optInt("weekdays",31),s.optJSONObject("overrides"));
        boolean hasIn=r!=null&&!r.isNull("checkIn")&&!r.optString("checkIn").isEmpty();
        if(manualCard!=null)manualCard.setVisibility(on&&arrival&&!rest&&!hasIn?View.VISIBLE:View.GONE);
        boolean hasOut=r!=null&&!r.isNull("checkOut")&&!r.optString("checkOut").isEmpty();
        JSONObject morningJob=AttendanceDisplay.job(jobs,date,"MORNING"),eveningJob=AttendanceDisplay.job(jobs,date,"EVENING");
        String receipt="上班　"+todayShift(on,morningJob,morning,"checkIn",hasIn?r.optString("checkIn"):null,now,rest?"休息日":"尚无今日上班回执");
        String eveningHint=rest?"休息日":!on?"尚无今日下班回执":hasIn?"尚无下班任务":"待核对今日上班回执";
        receipt+="\n下班　"+todayShift(on,eveningJob,evening,"checkOut",hasOut?r.optString("checkOut"):null,now,eveningHint);
        label(todayReceipt,receipt);
        JSONObject trial=status.optJSONObject("trial");boolean manual=trial!=null&&!trial.has("jobId");
        boolean queued=manual&&"scheduled".equals(trial.optString("status")),active=manual&&"running".equals(trial.optString("status"));
        manualBusy=queued||active;if(manualBusy&&!moreExpanded)setMoreExpanded(true);
        if(queued){long left=trial.optLong("scheduledAt")-now;label(testState,left>0?"已安排 · "+time(trial.optLong("scheduledAt"),"HH:mm:ss")+" 开始\n倒计时 "+countdown(left)+" · 请拔线并锁屏":"已到测试时间，等待手机执行");}
        else if(active)label(testState,"正在测试 · "+stage(trial.optString("stage"))+"\n请等待完成后再操作手机");
        else label(testState,manual?"上次测试："+outcome(trial.optString("outcome",trial.optString("status")))+"\n详情见上方最近结果":"仅打开考勤页并读取结果");
        if(testButton!=null)testButton.setEnabled(!queued&&!active&&!running);
        if(cancelTest!=null)cancelTest.setVisibility(queued||active?View.VISIBLE:View.GONE);
        String lockIssue=lockSetupIssue(status);
        String lockState=!lockIssue.isEmpty()?"○ "+lockIssue:Boolean.FALSE.equals(status.opt("secure"))?"✓ 本机无锁屏密码，无需 PIN":"✓ 本机解锁 PIN 已配置";
        String conditions=(status.optBoolean("accessibilityConnected")?"✓ 无障碍已连接":"○ 请开启无障碍服务")+"\n"+(status.optBoolean("exactAlarmAllowed")?"✓ 定时权限已开启":"○ 请开启精确闹钟权限")+"\n"+lockState;
        JSONObject site=SiteLocationStore.status(this);
        String attention=!on?"":!status.optBoolean("accessibilityConnected")?"请在设置中开启无障碍服务":!status.optBoolean("exactAlarmAllowed")?"请在设置中允许精确闹钟":!lockIssue.isEmpty()?lockIssue:!site.optBoolean("activeToday")?"工作地点检查未生效，本次会跳过":overdue?"有任务已到时，请核对记录":"";
        if(manualBusy&&attention.isEmpty())attention="独立测试进行中，详见设置";
        label(actionNeeded,attention);actionNeeded.setVisibility(attention.isEmpty()?View.GONE:View.VISIBLE);
        JSONObject unlock=status.optJSONObject("unlockCheck");
        String checkName=unlock!=null&&unlock.optBoolean("withSite")?"定时定位自检":"解锁自检";
        String checked=unlock==null?"尚未进行自检":"scheduled".equals(unlock.optString("status"))?checkName+"已安排："+time(unlock.optLong("scheduledAt"),"HH:mm:ss"):"running".equals(unlock.optString("status"))?checkName+"进行中":checkName+"："+outcome(unlock.optString("outcome"));
        label(readiness,conditions+"\n"+(site.optBoolean("activeToday")?"✓ 工作地点检查已开启":site.optBoolean("enabled")?"○ 工作地点检查将于 "+site.optString("effectiveFrom")+" 生效":"○ 工作地点未启用")+"\n华为后台运行需允许自启动、关联启动和后台活动。");label(livePower,checked+"\n"+powerLabel());
        label(datedRecords,datedSummary(history));label(manualRecord,manualSummary(lastManual(trial)));
    }
    private static String pendingDetail(JSONObject job,long now){
        long at=job.optLong("scheduledAt"),end=job.optLong("windowEndAt");
        if(end>0&&now>end)return "时段已结束，待核对";
        String when=at>now?time(at,"HH:mm"):"到点";
        String action=AttendanceDisplay.waitingForSite(job)?"复查位置":"检查位置";
        return when+" "+action+(end>0?"，"+time(end,"HH:mm")+" 截止":"");
    }
    private static String todayShift(boolean on,JSONObject job,JSONObject history,String key,String receipt,long now,String fallback){
        if(receipt!=null&&!receipt.isEmpty()){
            AttendanceDisplay.ReceiptOrigin origin=AttendanceDisplay.receiptOrigin(history,key,receipt);
            if(origin==AttendanceDisplay.ReceiptOrigin.NEW)return receipt+" · 本次打卡成功";
            if(origin==AttendanceDisplay.ReceiptOrigin.EXISTING)return receipt+" · 已有记录，未重复打卡";
            return receipt+" · 回执已核实";
        }
        if(on&&job!=null&&"pending".equals(job.optString("status")))
            return job.optBoolean("arrivalWindow")?pendingDetail(job,now):time(job.optLong("scheduledAt"),"HH:mm")+" 待执行";
        return history==null?fallback:AttendanceDisplay.describe(history);
    }
    private void editArrivalWindow(){
        JSONObject s=NativeTrialScheduler.status(this);
        if(!s.optBoolean("enabled")){notice("请先开启排班，再设定到院检查时段。");return;}
        int floor=s.optInt("eveningFloorMinutes",1110);
        int end=s.has("eveningEndMinutes")?s.optInt("eveningEndMinutes"):floor;
        new AlertDialog.Builder(this).setTitle("到院检查时段").setMessage("上班从 "+hm(s.optInt("morningMinutes",480))+" 检查到 10:00。下班按现有工时规则开始，请选择当天最晚检查到几点，00:00 表示当天 24:00。\n\n未到工作地点时，每隔约 5 分钟复查；时段结束就停止。")
            .setNegativeButton("取消",null).setPositiveButton("选择下班截止时间",(d,w)->{
                new TimePickerDialog(this,(picker,h,m)->{
                    int chosen=(h==0&&m==0)?1440:h*60+m;
                    if(chosen<=floor){notice("截止时间请选在最早下班时间之后。");return;}
                    try{NativeTrialScheduler.enableArrivalWindows(this,chosen);notice("已保存，下班检查到 "+hm(chosen)+"。");}catch(Exception e){notice(errorText(e));}finally{refresh();}
                },(end/60)%24,end%60,true).show();
            }).show();
    }
    private JSONObject lastManual(JSONObject trial){
        if(trial!=null&&!trial.has("jobId"))return trial;
        try{return new JSONObject(getSharedPreferences("dashboard_view",MODE_PRIVATE).getString("last_manual_trial","{}"));}catch(Exception ignored){return null;}
    }
    private void rememberManual(){
        JSONObject trial=ProbeState.saved(this).optJSONObject("trial");
        if(trial==null||trial.has("jobId"))return;
        String state=trial.optString("status");
        if(!"finished".equals(state)&&!"cancelled".equals(state))return;
        android.content.SharedPreferences cache=getSharedPreferences("dashboard_view",MODE_PRIVATE);
        String value=trial.toString();
        if(!value.equals(cache.getString("last_manual_trial","")))cache.edit().putString("last_manual_trial",value).apply();
    }
    private String datedSummary(java.util.ArrayList<JSONObject> history){
        if(history.isEmpty())return "尚无定时执行结果，完成后会显示在这里。";
        JSONObject r=history.get(0);
        String result=time(AttendanceDisplay.at(r),"MM-dd HH:mm:ss")+" · "+kind(r)+"\n"+AttendanceDisplay.describe(r);
        if(r.has("jobId"))result+="\n"+startPower(r);
        String receipt=receiptSummary(r);return result+(receipt.isEmpty()?"":"\n"+receipt);
    }
    private String manualSummary(JSONObject r){
        if(r==null||!r.has("id"))return "尚无独立测试记录。";
        String state=r.optString("status"),title=r.optBoolean("checkoutEnabled")?"下班实测":"读取考勤测试";
        long at=r.optLong("firedAt",r.optLong("finishedAt",r.optLong("scheduledAt")));
        String result=title+"\n"+time(at,"MM-dd HH:mm:ss")+"\n"+outcome(r.optString("outcome",state));
        if(r.has("firedAt"))result+="\n"+startPower(r);
        if(r.has("finishedAt")&&r.has("firedAt"))result+="\n耗时 "+String.format(Locale.CHINA,"%.1f",Math.max(0,r.optLong("finishedAt")-r.optLong("firedAt"))/1000.0)+" 秒";
        String receipt=receiptSummary(r);if(!receipt.isEmpty())result+="\n"+receipt;
        return result;
    }
    private static String receiptSummary(JSONObject r){
        JSONObject receipt=r.optJSONObject("after");if(receipt==null||!receipt.optBoolean("accepted"))receipt=r.optJSONObject("before");
        if(receipt==null||!receipt.optBoolean("accepted"))return "";
        String in=receipt.isNull("checkIn")?"待核实":receipt.optString("checkIn","待核实");
        String out=receipt.isNull("checkOut")?"未见回执":receipt.optString("checkOut","未见回执");
        return "回执  "+receipt.optString("date")+"\n上班 "+in+"  ·  下班 "+out;
    }
    private static String startPower(JSONObject r){
        int source=r.optInt("powerSourceAtStart",-1);String supply=source==0?"电池供电":source>0?"连接电源":"供电状态未记录";
        String usb=!r.has("usbConnectedAtStart")||r.isNull("usbConnectedAtStart")?"USB 未记录":r.optBoolean("usbConnectedAtStart")?"USB 已连接":"USB 已断开";
        int level=r.optInt("batteryLevelAtStart",-1),scale=r.optInt("batteryScaleAtStart",100);
        return "执行开始时："+supply+(level>=0&&scale>0?" "+level*100/scale+"%":"")+" · "+usb;
    }

    private static String lockSetupIssue(JSONObject state){
        if(ProbeState.unlockConfigured(state))return "";
        return Boolean.TRUE.equals(state.opt("secure"))?"请设置本机解锁 PIN":"暂未读到系统锁屏状态，请稍后重试";
    }
    private static String setupIssue(JSONObject state){
        if(!state.optBoolean("accessibilityConnected"))return "请先开启 AutoDing 无障碍服务";
        if(!state.optBoolean("exactAlarmAllowed"))return "请先开启精确闹钟权限";
        return lockSetupIssue(state);
    }
    private boolean readyToSave(){
        if(OneShotRunner.isActive()){notice("当前任务正在执行，请完成后再保存。");return false;}
        JSONObject current=ProbeState.status(this);
        String issue=setupIssue(current);if(!issue.isEmpty()){notice(issue);return false;}
        JSONObject trial=current.optJSONObject("trial");
        if(trial!=null&&"scheduled".equals(trial.optString("status"))){notice("请先完成或取消当前独立测试。");return false;}
        return true;
    }
    private void editCalendar(){
        if(OneShotRunner.isActive()){notice("当前任务正在执行，请稍后调整。");return;}
        JSONObject plan=NativeTrialScheduler.status(this);
        int mask=plan.optBoolean("recurring")?plan.optInt("weekdays",31):31;
        WorkCalendarDialog.show(this,mask,weekdays(mask),plan.optJSONObject("overrides"),plan.optBoolean("enabled"),overrides->{
            if(!readyToSave())return false;
            JSONObject live=NativeTrialScheduler.status(this);
            try{
                NativeTrialScheduler.configureRecurring(this,live.optInt("morningMinutes",480),live.optInt("eveningFloorMinutes",1110),live.optInt("durationMinutes",540),live.optInt("marginMinutes",10),mask,overrides);
                notice("排班已保存，定时已开启。");return true;
            }catch(Exception error){notice(errorText(error));return false;}finally{refresh();}
        });
    }
    private void editSchedule(){
        if(OneShotRunner.isActive()){notice("当前任务正在执行，请完成后再设置。");return;}
        JSONObject s=NativeTrialScheduler.status(this);
        final int[] values={s.optInt("morningMinutes",480),s.optInt("eveningFloorMinutes",1110),s.optInt("durationMinutes",540),s.optInt("marginMinutes",10)};
        LocalDate a=LocalDate.now(NativeRunPolicy.ZONE),b=a.plusDays(6);
        try{LocalDate savedStart=LocalDate.parse(s.optString("startDate")),savedEnd=LocalDate.parse(s.optString("endDate"));if(!savedEnd.isBefore(a)){if(savedStart.isAfter(a))a=savedStart;b=savedEnd;}}catch(Exception ignored){}
        boolean recurring=s.optBoolean("recurring")||!s.has("planId")||s.optString("endDate").compareTo(today())<0;
        final LocalDate[] dates={a,b};final int[] days={recurring&&!s.optBoolean("recurring")?31:s.optInt("weekdays",31)};
        LinearLayout form=column();form.setPadding(dp(20),dp(8),dp(20),dp(8));
        form.addView(text(recurring?"每周排班 · 北京时间":"按日期排班 · 最多 31 天",15,INK,true));
        Button startDate=button(form,"",false,()->{}),endDate=button(form,"",false,()->{}),workdays=button(form,"",false,()->{});
        Runnable dateLabels=()->{startDate.setText("开始日期　"+dates[0]);endDate.setText("结束日期　"+dates[1]);workdays.setText("打卡日　"+weekdays(days[0]));};dateLabels.run();
        startDate.setOnClickListener(v->pickDate(dates,0,dateLabels));endDate.setOnClickListener(v->pickDate(dates,1,dateLabels));
        if(recurring){startDate.setVisibility(View.GONE);endDate.setVisibility(View.GONE);}
        workdays.setOnClickListener(v->{boolean[] selected=new boolean[7];for(int k=0;k<7;k++)selected[k]=(days[0]&(1<<k))!=0;new AlertDialog.Builder(this).setTitle("执行日").setMultiChoiceItems(new String[]{"周一","周二","周三","周四","周五","周六","周日"},selected,(d,k,on)->selected[k]=on).setNegativeButton("取消",null).setPositiveButton("确定",(d,w)->{int mask=0;for(int k=0;k<7;k++)if(selected[k])mask|=1<<k;if(mask==0){notice("请至少选择一天。");return;}days[0]=mask;dateLabels.run();}).show();});
        Button morning=button(form,"",false,()->{});
        space(form,16);form.addView(text("下班时间",15,INK,true));
        Button floor=button(form,"",false,()->{}),hours=button(form,"",false,()->{}),margin=button(form,"",false,()->{});
        Runnable labels=()->{morning.setText("上班时间　"+hm(values[0]));floor.setText("最早下班　"+hm(values[1]));hours.setText("工作时长　"+duration(values[2]).trim());margin.setText("额外等候　"+values[3]+" 分钟");};labels.run();
        morning.setOnClickListener(v->pickTime(values,0,labels));floor.setOnClickListener(v->pickTime(values,1,labels));
        hours.setOnClickListener(v->pickNumber("工作时长（分钟）",1,1440,values,2,labels));margin.setOnClickListener(v->pickNumber("额外等候（分钟）",0,120,values,3,labels));
        space(form,12);form.addView(text("从实际签到起算，满工作时长和等候时间后打卡，且不早于最早下班时间。",14,MUTED,false));
        ScrollView editor=new ScrollView(this);editor.addView(form);
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("打卡时间").setView(editor).setNegativeButton("取消",null).setPositiveButton(s.optBoolean("enabled")?"保存":"保存并开启",null).create();
        dialog.setOnShowListener(v->dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w->{
            if(!readyToSave())return;
            try{
                String start=dates[0].toString(),end=dates[1].toString();
                JSONObject live=NativeTrialScheduler.status(this),rs=live.optJSONObject("receipts"),r=rs==null?null:rs.optJSONObject(today());
                String in=r==null||r.isNull("checkIn")?null:r.optString("checkIn",null);
                boolean keep=in!=null&&today().compareTo(start)>=0&&today().compareTo(end)<=0;
                if(recurring){
                    JSONObject overrides=live.optJSONObject("overrides");
                    NativeTrialScheduler.configureRecurring(this,values[0],values[1],values[2],values[3],days[0],overrides==null?new JSONObject():overrides);
                }else NativeTrialScheduler.configure(this,start,end,values[0],values[1],values[2],values[3],keep?today():null,keep?in:null,days[0]);
                dialog.dismiss();notice(NativeTrialScheduler.status(this).optBoolean("enabled")?"时间已保存，定时已开启。":"时间已保存；所选日期已无待执行任务。");
            }catch(Exception error){notice(errorText(error));}finally{refresh();}
        }));dialog.show();
    }
    private void pickDate(LocalDate[] dates,int index,Runnable changed){
        LocalDate value=dates[index];DatePickerDialog picker=new DatePickerDialog(this,(v,y,m,d)->{dates[index]=LocalDate.of(y,m+1,d);changed.run();},value.getYear(),value.getMonthValue()-1,value.getDayOfMonth());
        picker.getDatePicker().setMinDate(LocalDate.now(NativeRunPolicy.ZONE).atStartOfDay(NativeRunPolicy.ZONE).toInstant().toEpochMilli());
        picker.getDatePicker().setMaxDate(LocalDate.now(NativeRunPolicy.ZONE).plusDays(60).atStartOfDay(NativeRunPolicy.ZONE).toInstant().toEpochMilli());picker.show();
    }
    private static String weekdays(int mask){if(mask==127)return "每天";if(mask==31)return "周一至周五";StringBuilder s=new StringBuilder();String[] names={"一","二","三","四","五","六","日"};for(int k=0;k<7;k++)if((mask&(1<<k))!=0){if(s.length()>0)s.append("、");s.append("周").append(names[k]);}return s.toString();}
    private void showHistory(){
        java.util.ArrayList<JSONObject> happened=AttendanceDisplay.history(NativeTrialScheduler.status(this));
        LinearLayout list=column();list.setPadding(dp(24),dp(8),dp(24),dp(12));
        String previous=null;
        for(JSONObject j:happened){
            String date=j.optString("workDate");
            if(!date.equals(previous)){space(list,10);list.addView(text((date.equals(today())?"今天 · ":"")+date,15,MUTED,true));previous=date;}
            space(list,8);
            String when=j.has("startedAt")?"开始 "+time(j.optLong("startedAt"),"HH:mm"):"计划 "+time(j.optLong("scheduledAt"),"HH:mm");
            list.addView(text(kind(j)+"　"+when,16,INK,true));
            list.addView(text(AttendanceDisplay.describe(j),15,INK,false));
        }
        if(happened.isEmpty())list.addView(text("暂无打卡记录。首次任务执行后，可在这里查看结果。",16,MUTED,false));
        ScrollView box=new ScrollView(this);box.addView(list);
        new AlertDialog.Builder(this).setTitle("执行记录").setView(box).setPositiveButton("关闭",null).show();
    }
    @Override protected void onActivityResult(int request,int result,Intent data){
        super.onActivityResult(request,result,data);
        if(request!=61||result!=RESULT_OK||data==null||data.getData()==null)return;
        try(java.io.OutputStream stream=getContentResolver().openOutputStream(data.getData())){
            if(stream==null)throw new java.io.IOException();
            JSONObject report=new JSONObject();report.put("version",installedVersion());report.put("exportedAt",System.currentTimeMillis());
            report.put("schedule",NativeTrialScheduler.status(this));report.put("trial",ProbeState.saved(this).optJSONObject("trial"));
            report.put("site",SiteLocationStore.status(this));report.put("lastSiteCheck",ProbeState.saved(this).optJSONObject("lastSiteCheck"));report.put("unlockCheck",ProbeState.saved(this).optJSONObject("unlockCheck"));
            stream.write(report.toString(2).getBytes(java.nio.charset.StandardCharsets.UTF_8));notice("诊断报告已导出，包含考勤时间，不含 PIN 或坐标。");
        }catch(Exception e){notice("导出未完成，请重新选择保存位置。");}
    }
    private void stopSchedule(){
        new AlertDialog.Builder(this).setTitle("关闭定时打卡？").setMessage("将取消待执行的定时任务并停止当前运行。已核实的记录和时间设置会保留。").setNegativeButton("保留开启",null).setPositiveButton("关闭定时",(d,w)->{
            try{NativeTrialScheduler.cancelChecked(this);notice("定时已关闭。");}catch(Exception error){notice("关闭未完成，请查看当前状态后重试。");}finally{refresh();}
        }).show();
    }
    private void prepareTest(){
        new AlertDialog.Builder(this).setTitle("只读取考勤测试").setMessage("1. 点下方按钮，开始 3 分钟倒计时。\n2. 拔掉电脑 USB；测试电池时也拔掉充电头。\n3. 按电源键锁屏，等满 6 分钟再接回电脑。\n\n此次仅导航和读取，App 不点击打卡；钉钉自身的极速打卡仍可能在打开时触发。").setNegativeButton("稍后",null).setPositiveButton("开始 3 分钟倒计时",(d,w)->{
            try{
                JSONObject state=ProbeState.status(this);
                String issue=setupIssue(state);if(!issue.isEmpty()){notice(issue);return;}
                JSONObject s=NativeTrialScheduler.status(this);JSONArray jobs=s.optJSONArray("jobs");long now=System.currentTimeMillis();
                if(s.optBoolean("enabled")&&jobs!=null)for(int i=0;i<jobs.length();i++){JSONObject j=jobs.optJSONObject(i);if(j!=null&&("running".equals(j.optString("status"))||("pending".equals(j.optString("status"))&&j.optLong("scheduledAt")<=now+600000&&j.optLong("scheduledAt")>=now-900000)))throw new IllegalStateException("near-scheduled-job");}
                countdownTrialId=OneShotRunner.schedule(this,false,180,true);refresh();
                testCountdownDialog=new AlertDialog.Builder(this).setTitle("已安排 · 3 分钟后开始").setMessage("现在拔掉电脑 USB；测试电池时，也拔掉充电头，然后按电源键锁屏。\n\n等满 6 分钟再接回电脑。倒计时和结果显示在本页。").setPositiveButton("知道了",null).create();
                testCountdownDialog.show();
            }catch(Exception error){notice(errorText(error));refresh();}
        }).show();
    }
    private void cancelManualTest(){
        JSONObject t=ProbeState.saved(this).optJSONObject("trial");
        if(t!=null&&!t.has("jobId")&&("scheduled".equals(t.optString("status"))||"running".equals(t.optString("status")))){OneShotRunner.cancelManual(this);notice("本次独立测试已取消。");}refresh();
    }
    private void showSettings(){String pin=Boolean.FALSE.equals(ProbeState.deviceSecure(this))?"本机无锁屏密码 · 无需 PIN":"本机解锁 PIN";
        new AlertDialog.Builder(this).setTitle("权限与解锁设置").setItems(new String[]{"无障碍服务","精确闹钟权限",pin,"应用设置 / 后台运行"},(d,w)->{
        if(w==0)startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        else if(w==1)startActivity(new Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,Uri.parse("package:"+getPackageName())));
        else if(w==2)startActivity(new Intent(this,PinSetupActivity.class));
        else startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));
    }).setNegativeButton("返回",null).show();}
    private void pickTime(int[] values,int at,Runnable labels){new TimePickerDialog(this,(v,h,m)->{int value=h*60+m;if(at==0&&(value<360||value>600)){notice("上班时间请设在北京时间 06:00–10:00 之间。");return;}values[at]=value;labels.run();},values[at]/60,values[at]%60,true).show();}
    private void pickNumber(String title,int min,int max,int[] values,int at,Runnable labels){NumberPicker picker=new NumberPicker(this);picker.setMinValue(min);picker.setMaxValue(max);picker.setValue(values[at]);picker.setWrapSelectorWheel(false);new AlertDialog.Builder(this).setTitle(title).setView(picker).setNegativeButton("取消",null).setPositiveButton("确定",(d,w)->{picker.clearFocus();values[at]=picker.getValue();labels.run();}).show();}
    private String powerLabel(){Intent b=registerReceiver(null,new IntentFilter(Intent.ACTION_BATTERY_CHANGED)),u=registerReceiver(null,new IntentFilter("android.hardware.usb.action.USB_STATE"));int source=b==null?-1:b.getIntExtra(BatteryManager.EXTRA_PLUGGED,-1),level=b==null?-1:b.getIntExtra(BatteryManager.EXTRA_LEVEL,-1),scale=b==null?100:b.getIntExtra(BatteryManager.EXTRA_SCALE,100);return (u==null?"USB 状态待确认":u.getBooleanExtra("connected",false)?"USB 已连接":"USB 已断开")+" · "+(source==0?"电池供电":source>0?"正在充电":"电源待确认")+(level>=0&&scale>0?" "+level*100/scale+"%":"");}
    private String errorText(Exception e){String code=e.getMessage();if("invalid-bounded-trial".equals(code)||"trial-start-not-current".equals(code))return "开始日期请选未来 30 天内，结束日期应在开始日期后 30 天内。";if("morning-outside-window".equals(code))return "上班时间请设在北京时间 06:00–10:00 之间。";if("near-scheduled-job".equals(code))return "定时任务即将执行，请在完成后测试。";if("setup-required".equals(code)){String issue=setupIssue(ProbeState.status(this));return issue.isEmpty()?"请检查权限与解锁设置":issue;}if("exact-alarm-required".equals(code))return "请先开启精确闹钟权限。";if("no-future-jobs".equals(code))return "所选日期没有待安排任务，请调整时间。";if("evening-already-due".equals(code))return "今天的下班时间已过，请核对记录后调整安排。";if("trial-already-running".equals(code)||"job-running".equals(code))return "当前任务正在运行，请完成后再试。";return "设置未完成，请检查权限、时间和当前任务后重试。";}
    private static String outcome(String code){if(code.startsWith("site-"))return SiteLocationActivity.message(code.substring(5));if("pending".equals(code))return "等待执行";if("unlock-check-failed".equals(code))return "解锁自检未通过，请检查权限与锁屏设置";if("unlock-verified".equals(code))return "解锁自检通过";if("morning-outside-window".equals(code))return "已超出上班窗口（06:00–10:00），本次未执行";if("read-only-verified".equals(code))return "读取成功，回执已核实";if("morning-verified".equals(code))return "上班回执已核实";if("evening-verified".equals(code))return "下班回执已核实";if("evening-deferred".equals(code))return "已按实际签到顺延下班时间";if("cancelled".equals(code))return "已取消";if("trial-timeout".equals(code))return "执行超时，需检查后台运行";if("wall-trial-usb-still-connected".equals(code))return "测试未执行：USB 仍连接";if("wall-trial-lockscreen-unconfirmed".equals(code))return "测试未执行：到点时未锁屏息屏";if("native-unlock-failed".equals(code))return "解锁未完成，请检查本机设置";if("scheduled".equals(code))return "已安排，等待执行";if("running".equals(code))return "正在执行";if("overdue-not-replayed".equals(code)||"missed".equals(code))return "已过执行时间，请核对考勤";if("interrupted-not-replayed".equals(code))return "运行中断，请核对考勤";if("checkout-update-verified".equals(code))return "下班更新回执已核实";if("alarm-registration-failed".equals(code))return "定时未安排成功，请检查权限";if(code.isEmpty())return "尚无结果";return "结果待核实，请查看钉钉记录";}
    private static String stage(String s){if("check-location".equals(s))return "检查手机真实位置";if("unlock".equals(s))return "唤醒并解锁";if("navigate".equals(s))return "打开考勤页";if("read-receipt".equals(s))return "读取考勤回执";if("verify-receipt".equals(s))return "核实结果";return "执行中";}
    private String installedVersion(){try{return getPackageManager().getPackageInfo(getPackageName(),0).versionName;}catch(Exception ignored){return "Beta";}}
    private static String today(){return LocalDate.now(NativeRunPolicy.ZONE).toString();}
    private static String dayLabel(String date){if(date.equals(today()))return "今天";if(date.equals(LocalDate.now(NativeRunPolicy.ZONE).plusDays(1).toString()))return "明天";try{return LocalDate.parse(date).format(DateTimeFormatter.ofPattern("M月d日 E",Locale.CHINA));}catch(Exception e){return date;}}
    private static String kind(JSONObject j){return "MORNING".equals(j.optString("kind"))?"上班打卡":"下班打卡";}
    private static String hm(int v){return String.format(Locale.CHINA,"%02d:%02d",v/60,v%60);}
    private static String duration(int v){return (v/60>0?v/60+" 小时":"")+(v%60>0?" "+v%60+" 分钟":"");}
    private static String time(long at,String pattern){return at>0?Instant.ofEpochMilli(at).atZone(NativeRunPolicy.ZONE).format(DateTimeFormatter.ofPattern(pattern)):"—";}
    private static String remaining(long ms){long minutes=Math.max(1,(ms+59999)/60000);return minutes>=60?minutes/60+" 小时 "+minutes%60+" 分钟后":minutes+" 分钟后";}
    private static String countdown(long ms){long seconds=Math.max(0,(ms+999)/1000);return String.format(Locale.CHINA,"%02d:%02d",seconds/60,seconds%60);}
    private static void label(TextView view,String value){if(view!=null&&!android.text.TextUtils.equals(view.getText(),value))view.setText(value);}
    private void notice(String message){Toast.makeText(this,message,Toast.LENGTH_LONG).show();}
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private LinearLayout column(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.VERTICAL);return v;}
    private LinearLayout row(){LinearLayout v=new LinearLayout(this);v.setOrientation(LinearLayout.HORIZONTAL);v.setGravity(Gravity.CENTER_VERTICAL);return v;}
    private TextView text(String value,int size,int color,boolean bold){TextView v=new TextView(this);v.setText(value);v.setTextSize(size);v.setTextColor(color);v.setLineSpacing(dp(3),1);if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return v;}
    private LinearLayout card(LinearLayout parent,int color){View line=new View(this);line.setBackgroundColor(0xffd3dbd6);LinearLayout.LayoutParams divider=new LinearLayout.LayoutParams(-1,dp(1));divider.topMargin=dp(12);parent.addView(line,divider);LinearLayout v=column();v.setPadding(0,dp(12),0,dp(6));parent.addView(v,new LinearLayout.LayoutParams(-1,-2));return v;}
    private void headerAction(LinearLayout heading,String label,Runnable action){Button b=new Button(this,null,android.R.attr.borderlessButtonStyle);b.setText(label);b.setTextSize(16);b.setTextColor(GREEN);b.setAllCaps(false);b.setMinHeight(dp(48));b.setMinWidth(dp(56));b.setPadding(dp(8),0,dp(8),0);heading.addView(b);b.setOnClickListener(v->action.run());}
    private Button button(LinearLayout parent,String label,boolean primary,Runnable action){Button b=new Button(this);b.setText(label);b.setTextSize(14);b.setAllCaps(false);b.setTextColor(primary?Color.WHITE:GREEN);b.setMinHeight(dp(48));GradientDrawable bg=new GradientDrawable();bg.setColor(primary?GREEN:0xffedf5f3);bg.setCornerRadius(dp(12));b.setBackground(bg);LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(12);parent.addView(b,lp);b.setOnClickListener(v->action.run());return b;}
    private void space(LinearLayout parent,int height){View gap=new View(this);parent.addView(gap,new LinearLayout.LayoutParams(1,dp(height)));}
    static void scheduleProbe(Context c){DiagnosticsActivity.scheduleProbe(c);}
    static void scheduleProbe(Context c,boolean alarmClock){DiagnosticsActivity.scheduleProbe(c,alarmClock);}
}
