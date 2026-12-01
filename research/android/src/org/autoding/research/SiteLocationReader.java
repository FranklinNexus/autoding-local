package org.autoding.research;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.ArrayList;

/** One bounded foreground read; all subscriptions and callbacks run on the main looper. */
final class SiteLocationReader {
    interface Callback { void done(Location value,String reason); }
    interface Decisive { boolean test(Location value); }
    static final long READ_MS=40000;
    private static final long MAX_AGE_NS=120000000000L;
    private static final long RECENT_NS=15000000000L;
    private final ArrayList<LocationListener> subscriptions=new ArrayList<>();
    private final Handler main=new Handler(Looper.getMainLooper());
    private LocationManager manager;
    private Location best;
    private boolean started,finished,sawUpdate;
    private int updates;
    int updateCount(){return updates;}

    void read(Context c,Decisive decisive,Callback callback){
        if(started||finished)throw new IllegalStateException("location-reader-single-use");
        started=true;
        if(c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED){
            finish(callback,null,"location-permission-required");return;
        }
        manager=(LocationManager)c.getSystemService(Context.LOCATION_SERVICE);
        try{
            if(!manager.isLocationEnabled()){finish(callback,null,"location-disabled");return;}
            ArrayList<String> enabled=new ArrayList<>();
            for(String name:new String[]{LocationManager.FUSED_PROVIDER,LocationManager.NETWORK_PROVIDER,LocationManager.GPS_PROVIDER}){
                try{if(manager.isProviderEnabled(name))enabled.add(name);}catch(IllegalArgumentException ignored){}
            }
            if(enabled.isEmpty()){finish(callback,null,"location-disabled");return;}
            main.postDelayed(()->{
                Location value=valid(best,MAX_AGE_NS)?best:null;
                if(value==null&&!sawUpdate){
                    // Some devices have a current system fix even when a new subscription is silent.
                    // Re-read at the deadline. Never accept an old pre-check fix or override a live observation.
                    for(String name:enabled){
                        try{
                            Location recent=manager.getLastKnownLocation(name);
                            if(valid(recent,RECENT_NS)&&better(recent,value))value=recent;
                        }catch(SecurityException e){finish(callback,null,"location-permission-required");return;}
                        catch(RuntimeException ignored){}
                    }
                }
                finish(callback,value,value!=null?"fresh-real-location":sawUpdate?"location-unreliable":"location-provider-timeout");
            },READ_MS);
            for(String name:enabled){
                if(finished)break;
                LocationListener listener=location->{
                    if(finished)return;
                    sawUpdate=true;updates++;
                    if(!valid(location,MAX_AGE_NS))return;
                    if(!valid(best,MAX_AGE_NS)||better(location,best))best=new Location(location);
                    if(decisive.test(location))finish(callback,location,"fresh-real-location");
                };
                try{
                    manager.requestLocationUpdates(name,1000L,0f,listener,Looper.getMainLooper());
                    if(finished)manager.removeUpdates(listener);else subscriptions.add(listener);
                }catch(SecurityException e){throw e;}
                catch(RuntimeException ignored){/* One unavailable provider must not disable the others. */}
            }
            if(!finished&&subscriptions.isEmpty())finish(callback,null,"location-read-failed");
        }catch(SecurityException e){finish(callback,null,"location-permission-required");}
        catch(RuntimeException e){finish(callback,null,"location-read-failed");}
    }
    private static boolean better(Location a,Location b){
        return b==null||a.getAccuracy()<b.getAccuracy()||
            (a.getAccuracy()==b.getAccuracy()&&a.getElapsedRealtimeNanos()>b.getElapsedRealtimeNanos());
    }
    private static boolean valid(Location value,long maxAge){
        if(value==null||value.isMock()||!value.hasAccuracy())return false;
        long age=SystemClock.elapsedRealtimeNanos()-value.getElapsedRealtimeNanos();
        return age>=0&&age<=maxAge&&Float.isFinite(value.getAccuracy())&&value.getAccuracy()>0&&
            Double.isFinite(value.getLatitude())&&Math.abs(value.getLatitude())<=90&&
            Double.isFinite(value.getLongitude())&&Math.abs(value.getLongitude())<=180;
    }
    private void finish(Callback callback,Location value,String reason){
        if(finished)return;
        cancel();callback.done(value,reason);
    }
    void cancel(){
        if(finished)return;
        finished=true;
        for(LocationListener listener:subscriptions){
            try{manager.removeUpdates(listener);}catch(RuntimeException ignored){}
        }
        subscriptions.clear();main.removeCallbacksAndMessages(null);best=null;
    }
}
