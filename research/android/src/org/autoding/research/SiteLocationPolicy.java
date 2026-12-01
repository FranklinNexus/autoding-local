package org.autoding.research;

/** Conservative circle check; uncertainty is never treated as outside. */
public final class SiteLocationPolicy {
    private SiteLocationPolicy(){}
    public static String classify(double distance,double accuracy,double anchorAccuracy,double radius,long ageMs,boolean mock){
        if(mock)return "mock-location-unexpected";
        if(!Double.isFinite(distance)||!Double.isFinite(accuracy)||!Double.isFinite(anchorAccuracy)||!Double.isFinite(radius)||distance<0||accuracy<=0||anchorAccuracy<=0||radius<=0||ageMs<0||ageMs>120000)return "location-unreliable";
        double error=accuracy+anchorAccuracy;
        if(error>=radius)return "location-uncertain";
        if(distance+error<=radius)return "inside";
        if(distance-error>radius)return "outside";
        return "location-uncertain";
    }
}
