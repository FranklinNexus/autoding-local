package android.location;
import android.os.Looper;
import java.util.*;
public class LocationManager {
    public static final String FUSED_PROVIDER="fused",NETWORK_PROVIDER="network",GPS_PROVIDER="gps";
    public boolean enabled=true;
    public Set<String> unavailable=new HashSet<>(),reject=new HashSet<>();
    public Map<String,LocationListener> callbacks=new HashMap<>();
    public Map<String,Location> cache=new HashMap<>();
    public Set<LocationListener> removed=new HashSet<>();
    public boolean isLocationEnabled(){return enabled;}
    public boolean isProviderEnabled(String p){return !unavailable.contains(p);}
    public Location getLastKnownLocation(String p){return cache.get(p);}
    public void requestLocationUpdates(String p,long ms,float distance,LocationListener listener,Looper looper){
        if(reject.contains(p))throw new IllegalArgumentException("provider");
        callbacks.put(p,listener);
    }
    public void removeUpdates(LocationListener listener){removed.add(listener);}
    // A result may already be queued even after removeUpdates.
    public void send(String p,Location l){callbacks.get(p).onLocationChanged(l);}
    public boolean cancelled(){return removed.containsAll(callbacks.values());}
}
