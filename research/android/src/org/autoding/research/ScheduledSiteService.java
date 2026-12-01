package org.autoding.research;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/** One visible, bounded location read; never opens the attendance app. */
public final class ScheduledSiteService extends Service {
    @Override public IBinder onBind(Intent ignored){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        String id=intent==null?null:intent.getStringExtra("request");
        try{
            NotificationManager nm=getSystemService(NotificationManager.class);
            nm.createNotificationChannel(new NotificationChannel("workplace_check","工作地点检查",NotificationManager.IMPORTANCE_LOW));
            Notification note=new Notification.Builder(this,"workplace_check")
                .setSmallIcon(android.R.drawable.ic_menu_mylocation).setContentTitle("正在检查工作地点")
                .setContentText("本次检查结束后自动停止定位").setOnlyAlertOnce(true).setOngoing(true).build();
            startForeground(592,note);
            SiteLocationActivity.readFromService(this,id,startId);
        }catch(RuntimeException error){SiteLocationActivity.serviceUnavailable(id);stopSelfResult(startId);}
        return START_NOT_STICKY;
    }
}
