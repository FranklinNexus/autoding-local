package org.autoding.research;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;
import android.view.WindowManager;
import android.view.View;
import android.view.Gravity;
import android.widget.Button;
import android.widget.PopupMenu;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.time.LocalDate;
import java.util.UUID;
import org.json.JSONObject;

/** Brief visible location read: no background location permission or coordinate logging. */
public final class SiteLocationActivity extends Activity {
    interface Callback { void done(JSONObject result); }
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static Callback pending;
    private static String pendingId;
    private static boolean pageCreated;
    private static long requestedAt,readStartedAt;
    private static SiteLocationActivity foreground;
    private static SiteLocationReader scheduledReader;
    private static ScheduledSiteService locationService;
    private static int serviceStartId;
    private static boolean serviceMode;
    private SiteLocationReader reader;
    private static final int INK=0xff182923,MUTED=0xff4f6259,GREEN=0xff096a55,BG=0xfff9faf8;
    private TextView status,detail;
    private Button primary,more;
    private LinearLayout backgroundAccess;
    private Button openPermissions;
    private boolean automatic, reading, completed;
    private String requestId;
    static boolean isChecking(){return pending!=null||(foreground!=null&&foreground.reading);}
    static void check(Context c,Callback callback){
        if(pending!=null){callback.done(result("location-busy"));return;}
        String id=UUID.randomUUID().toString();pending=callback;pendingId=id;pageCreated=false;
        requestedAt=SystemClock.elapsedRealtime();readStartedAt=0;
        serviceMode=c.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)==PackageManager.PERMISSION_GRANTED;
        if(serviceMode){
            MAIN.postDelayed(()->serviceUnavailable(id),12000);
            try{c.startForegroundService(new Intent(c,ScheduledSiteService.class).putExtra("request",id));}
            catch(RuntimeException error){serviceUnavailable(id);}
            return;
        }
        // The page has its own deadline. It must not consume the provider's time budget.
        MAIN.postDelayed(()->{if(id.equals(pendingId))deliver(id,result(pageCreated?"location-page-not-visible":"location-page-not-opened"));},12000);
        Context launcher=ProbeAccessibilityService.active;
        if(launcher==null)launcher=c;
        try{launcher.startActivity(new Intent(launcher,SiteLocationActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).putExtra("request",id));}
        catch(Exception e){deliver(id,result("location-page-unavailable"));}
    }
    static void cancelCheck(){
        pending=null;pendingId=null;MAIN.removeCallbacksAndMessages(null);
        stopScheduledRead();
        if(foreground!=null&&foreground.automatic){foreground.completed=true;if(foreground.reader!=null)foreground.reader.cancel();foreground.finish();}
    }
    private static JSONObject result(String reason){JSONObject j=new JSONObject();try{j.put("classification",reason);j.put("checkedAt",System.currentTimeMillis());j.put("radiusMeters",100);}catch(Exception ignored){}return j;}
    static void serviceUnavailable(String id){
        if(id!=null&&id.equals(pendingId)&&serviceMode)deliver(id,result("location-service-unavailable"));
    }
    static void readFromService(ScheduledSiteService service,String id,int startId){
        if(id==null||!id.equals(pendingId)||!serviceMode||pending==null){service.stopSelfResult(startId);return;}
        if(scheduledReader!=null){serviceStartId=startId;return;}
        locationService=service;serviceStartId=startId;MAIN.removeCallbacksAndMessages(null);
        if(service.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)!=PackageManager.PERMISSION_GRANTED ||
           service.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED){
            deliver(id,result("location-permission-required"));return;
        }
        android.location.Location anchor;
        try{anchor=SiteLocationStore.read(service);}catch(Exception error){deliver(id,result("site-unavailable"));return;}
        readStartedAt=SystemClock.elapsedRealtime();
        SiteLocationReader reader=new SiteLocationReader();scheduledReader=reader;
        reader.read(service,point->{
            String classification=classify(point,anchor);
            return point.getAccuracy()<=35&&("inside".equals(classification)||"outside".equals(classification));
        },(point,code)->{
            if(!id.equals(pendingId))return;
            JSONObject report=result(point==null?code:classify(point,anchor));
            try{report.put("providerUpdates",reader.updateCount());if(point!=null){report.put("accuracyMeters",Math.round(point.getAccuracy()));report.put("ageMs",(SystemClock.elapsedRealtimeNanos()-point.getElapsedRealtimeNanos())/1000000);}}catch(Exception ignored){}
            ProbeState.put(service,"lastSiteCheck",report);deliver(id,report);
        });
    }
    private static void stopScheduledRead(){
        if(scheduledReader!=null){scheduledReader.cancel();scheduledReader=null;}
        if(locationService!=null){locationService.stopForeground(android.app.Service.STOP_FOREGROUND_REMOVE);locationService.stopSelfResult(serviceStartId);locationService=null;}
    }
    private static void deliver(String id,JSONObject value){
        if(id==null||!id.equals(pendingId))return;
        long now=SystemClock.elapsedRealtime();
        try{
            value.put("pageCreated",pageCreated);value.put("readStarted",readStartedAt!=0);
            value.put("readMode",serviceMode?"scheduled-location-service":"visible-page");
            value.put("elapsedMs",now-requestedAt);
            if(readStartedAt!=0)value.put("readMs",now-readStartedAt);
        }catch(Exception ignored){}
        Callback callback=pending;pending=null;pendingId=null;MAIN.removeCallbacksAndMessages(null);
        stopScheduledRead();
        if(foreground!=null&&id.equals(foreground.requestId)){foreground.completed=true;foreground.reading=false;if(foreground.reader!=null)foreground.reader.cancel();foreground.finish();}
        callback.done(value);
    }
    @Override public void onCreate(Bundle b){
        super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE|WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        requestId=getIntent().getStringExtra("request");automatic=requestId!=null;
        if(automatic&&requestId.equals(pendingId))pageCreated=true;
        getWindow().setStatusBarColor(BG);getWindow().setNavigationBarColor(BG);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        LinearLayout page=new LinearLayout(this);page.setOrientation(LinearLayout.VERTICAL);page.setPadding(dp(20),dp(20),dp(20),dp(24));
        android.widget.ScrollView scroll=new android.widget.ScrollView(this);scroll.setFillViewport(true);scroll.setBackgroundColor(BG);scroll.addView(page);setContentView(scroll);
        LinearLayout bar=new LinearLayout(this);bar.setGravity(Gravity.CENTER_VERTICAL);page.addView(bar);
        if(!automatic){Button back=tool("‹","返回设置");back.setOnClickListener(v->finish());bar.addView(back);}
        TextView title=label("工作地点",24,INK,true);title.setAccessibilityHeading(true);bar.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        if(!automatic){more=tool("⋮","更多地点选项");more.setOnClickListener(v->menu());bar.addView(more);}
        View line=new View(this);line.setBackgroundColor(0xffd3dbd6);LinearLayout.LayoutParams divider=new LinearLayout.LayoutParams(-1,dp(1));divider.topMargin=dp(12);page.addView(line,divider);
        status=label("",20,INK,true);status.setPadding(0,dp(22),0,dp(4));status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);page.addView(status);
        detail=label("打卡范围：工作地点周围 100 米",16,MUTED,false);page.addView(detail);
        if(!automatic){
            primary=new Button(this);primary.setTextSize(16);primary.setAllCaps(false);primary.setTextColor(Color.WHITE);primary.setMinHeight(dp(48));
            GradientDrawable shape=new GradientDrawable();shape.setColor(GREEN);shape.setCornerRadius(dp(12));
            primary.setBackground(new RippleDrawable(ColorStateList.valueOf(0x33ffffff),shape,null));
            LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(20);page.addView(primary,lp);primary.setOnClickListener(v->primaryAction());
            addBackgroundAccess(page);refresh();
        }
    }
    private void addBackgroundAccess(LinearLayout page){
        backgroundAccess=new LinearLayout(this);backgroundAccess.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);lp.topMargin=dp(20);page.addView(backgroundAccess,lp);
        backgroundAccess.addView(label("锁屏时检查位置",17,INK,true));
        backgroundAccess.addView(label("请在系统设置的「权限 → 位置信息」中选「始终允许」。AutoDing 只在定时任务或你主动检查时短暂定位。",15,MUTED,false));
        openPermissions=new Button(this,null,android.R.attr.borderlessButtonStyle);openPermissions.setText("打开系统设置");openPermissions.setTextColor(GREEN);openPermissions.setMinHeight(dp(48));
        backgroundAccess.addView(openPermissions,new LinearLayout.LayoutParams(-2,-2));
        openPermissions.setOnClickListener(v->{
            try{startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.fromParts("package",getPackageName(),null)));}
            catch(android.content.ActivityNotFoundException e){status.setText("请到系统设置 → 应用 → AutoDing → 权限，设置位置信息");}
        });
    }
    private int dp(int value){return Math.round(value*getResources().getDisplayMetrics().density);}
    private TextView label(String text,int sp,int color,boolean bold){TextView v=new TextView(this);v.setText(text);v.setTextSize(sp);v.setTextColor(color);v.setLineSpacing(dp(2),1);if(bold)v.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return v;}
    private Button tool(String mark,String name){
        Button b=new Button(this,null,android.R.attr.borderlessButtonStyle);b.setText(mark);b.setTextColor(GREEN);b.setTextSize(26);b.setPadding(0,0,0,0);
        b.setMinWidth(0);b.setMinimumWidth(0);b.setLayoutParams(new LinearLayout.LayoutParams(dp(48),dp(48)));b.setContentDescription(name);b.setTooltipText(name);return b;
    }
    private boolean fine(){return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED;}
    private void primaryAction(){
        if(reading)return;
        if(!fine()){requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION},51);return;}
        JSONObject s=SiteLocationStore.status(this);
        if(!s.optBoolean("siteSaved"))confirmSave();
        else if(!s.optBoolean("enabled"))toggleCheck(true);
        else read(false);
    }
    private void confirmSave(){
        new AlertDialog.Builder(this).setTitle("使用当前位置？").setMessage("请在公司现场保存。新地点明天起生效，今天余下的定时打卡会跳过。").setNegativeButton("取消",null).setPositiveButton("保存工作地点",(d,w)->read(true)).show();
    }
    private void toggleCheck(boolean on){
        if(reading||OneShotRunner.isActive()||UnlockCheck.busy()){status.setText("任务进行中，请稍后再试");return;}
        try{
            if(on){
                LocalDate today=LocalDate.now(NativeRunPolicy.ZONE);String from=SiteLocationStore.status(this).optString("effectiveFrom");
                if(from.isEmpty())throw new IllegalStateException();
                LocalDate date=LocalDate.parse(from);SiteLocationStore.enableFrom(this,(date.isAfter(today)?date:today).toString());
            }else SiteLocationStore.disable(this);
            refresh();
        }catch(Exception e){status.setText("设置未保存，请重试");}
    }
    private void menu(){
        if(reading)return;
        PopupMenu menu=new PopupMenu(this,more);menu.getMenu().add(0,1,0,"更换工作地点");
        if(SiteLocationStore.status(this).optBoolean("enabled"))menu.getMenu().add(0,2,1,"暂停地点检查");
        menu.setOnMenuItemClickListener(item->{
            if(item.getItemId()==1)confirmSave();
            else new AlertDialog.Builder(this).setTitle("暂停地点检查？").setMessage("暂停期间将跳过定时打卡，已保存的地点会保留。").setNegativeButton("取消",null).setPositiveButton("暂停",(d,w)->toggleCheck(false)).show();
            return true;
        });menu.show();
    }
    private void refreshControls(JSONObject s){
        primary.setText(!fine()?"允许精确定位":!s.optBoolean("siteSaved")?"设置工作地点":!s.optBoolean("enabled")?"恢复地点检查":"检查当前位置");
        primary.setEnabled(!reading);primary.setAlpha(reading?.55f:1f);
        more.setVisibility(s.optBoolean("siteSaved")&&fine()?View.VISIBLE:View.INVISIBLE);more.setEnabled(!reading);
        boolean needsBackground=fine()&&checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)!=PackageManager.PERMISSION_GRANTED;
        backgroundAccess.setVisibility(needsBackground?View.VISIBLE:View.GONE);openPermissions.setEnabled(!reading);
    }
    private void refresh(){
        JSONObject s=SiteLocationStore.status(this);refreshControls(s);
        status.setText(!fine()?"需要精确定位":!s.optBoolean("siteSaved")?"尚未设置工作地点":s.optBoolean("activeToday")?"地点检查已开启":s.optBoolean("enabled")?s.optString("effectiveFrom")+" 起生效":"地点检查已暂停");
        detail.setText(!fine()?"获得权限后才能检查打卡范围。":!s.optBoolean("siteSaved")?"请在公司现场保存当前位置。":!s.optBoolean("enabled")?"已保留工作地点，暂停期间不打卡。":"打卡范围：工作地点周围 100 米");
    }
    @Override public void onResume(){super.onResume();foreground=this;if(!automatic&&!reading)refresh();if(automatic&&!reading&&!completed){if(!requestId.equals(pendingId)){completed=true;finish();return;}read(false);}}
    @Override public void onRequestPermissionsResult(int code,String[] permissions,int[] grants){super.onRequestPermissionsResult(code,permissions,grants);if(code==51&&!automatic)refresh();}
    private void read(boolean capture){
        if(reading)return;
        if(!automatic&&(OneShotRunner.isActive()||UnlockCheck.busy())){status.setText("当前任务正在运行，请完成后设置。");return;}
        if(automatic){MAIN.removeCallbacksAndMessages(null);readStartedAt=SystemClock.elapsedRealtime();}
        android.location.Location anchor;
        try{anchor=capture?null:SiteLocationStore.read(this);}
        catch(Exception e){
            JSONObject report=result("site-unavailable");ProbeState.put(this,"lastSiteCheck",report);
            if(automatic)deliver(requestId,report);else status.setText(message("site-unavailable"));return;
        }
        reading=true;if(!automatic)refreshControls(SiteLocationStore.status(this));status.setText("正在定位…");reader=new SiteLocationReader();
        reader.read(this,p->{
            if(p.getAccuracy()>35)return false;
            if(capture)return true;
            String classification=classify(p,anchor);
            return "inside".equals(classification)||"outside".equals(classification);
        },(point,reason)->{
            reading=false;JSONObject report=result(reason);
            try{
                if(point!=null){
                    if(capture){SiteLocationStore.save(this,point);SiteLocationStore.enableFrom(this,LocalDate.now(NativeRunPolicy.ZONE).plusDays(1).toString());report=result("site-saved");}
                    else{
                        long age=(SystemClock.elapsedRealtimeNanos()-point.getElapsedRealtimeNanos())/1000000;
                        report=result(classify(point,anchor));report.put("accuracyMeters",Math.round(point.getAccuracy()));report.put("ageMs",age);
                    }
                }
            }catch(Exception e){report=result(capture?"site-save-failed":"site-unavailable");}
            try{report.put("providerUpdates",reader.updateCount());}catch(Exception ignored){}
            ProbeState.put(this,"lastSiteCheck",report);
            if(automatic){deliver(requestId,report);return;}
            refresh();
            status.setText(message(report.optString("classification")));
        });
    }
    private static String classify(android.location.Location point,android.location.Location anchor){
        long age=(SystemClock.elapsedRealtimeNanos()-point.getElapsedRealtimeNanos())/1000000;
        return SiteLocationPolicy.classify(point.distanceTo(anchor),point.getAccuracy(),anchor.getAccuracy(),100,age,point.isMock());
    }
    static String message(String value){
        if("check-inactive".equals(value))return "工作地点检查未生效，本次定时打卡已跳过";
        if("inside".equals(value))return "手机在工作地点 100 米范围内";
        if("outside".equals(value))return "手机超出 100 米范围，本次停止";
        if("site-saved".equals(value))return "工作地点已保存，明天起生效";
        if("location-permission-required".equals(value))return "请允许精确位置权限";
        if("location-disabled".equals(value))return "请打开手机定位开关";
        if("location-timeout".equals(value))return "上次等待位置超时，未能判断手机是否在工作地点";
        if("location-page-not-opened".equals(value)||"location-page-unavailable".equals(value))return "定位页未打开，请检查手机是否允许 AutoDing 从后台打开页面";
        if("location-page-not-visible".equals(value)||"location-page-left".equals(value))return "定位页未能保持在前台，请解锁后在「工作地点」检查当前位置";
        if("location-provider-timeout".equals(value))return "定位页已打开，40 秒内未收到位置。请在「工作地点」重试";
        if("location-uncertain".equals(value))return "位置误差覆盖打卡边界，未能判断是否在工作地点";
        if("location-unreliable".equals(value))return "未收到有效的近期位置，请到信号较好的地方再检查";
        if("location-read-failed".equals(value))return "手机定位服务未能启动，请检查手机定位设置";
        if("site-unavailable".equals(value))return "请先设置工作地点";
        if("site-save-failed".equals(value))return "地点未保存。请到信号较好的位置重试";
        return "未确定手机位置，请检查定位权限和信号";
    }
    @Override public void onStop(){
        if(reader!=null)reader.cancel();reading=false;
        if(automatic&&!completed)deliver(requestId,result("location-page-left"));
        if(foreground==this)foreground=null;super.onStop();
    }
}
