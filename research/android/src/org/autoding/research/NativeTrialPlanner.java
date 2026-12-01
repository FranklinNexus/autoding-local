package org.autoding.research;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

/** Bounded trial calendar, always interpreted in the office time zone. */
public final class NativeTrialPlanner {
    private NativeTrialPlanner() {}
    public static void validate(String start, String end, int morning, int floor, int duration, int margin) {
        if(morning<360 || morning>600)throw new IllegalArgumentException("morning-outside-window");
        LocalDate a=LocalDate.parse(start), b=LocalDate.parse(end);
        long days=ChronoUnit.DAYS.between(a,b);
        if(days<0 || days>30 || floor<0 || floor>=1440 ||
            duration<1 || duration>1440 || margin<0 || margin>120)
            throw new IllegalArgumentException("invalid-bounded-trial");
    }
    public static boolean selectedDay(String date,int weekdays){
        if(weekdays<1||weekdays>127)throw new IllegalArgumentException("weekdays-required");
        return (weekdays & (1 << (LocalDate.parse(date).getDayOfWeek().getValue()-1)))!=0;
    }
    public static long morningAt(String date,int minutes) {
        if(minutes<360 || minutes>600) throw new IllegalArgumentException("morning-outside-window");
        return LocalDate.parse(date).atStartOfDay(NativeRunPolicy.ZONE).plusMinutes(minutes).toInstant().toEpochMilli();
    }
    public static long eveningAt(String date,String checkIn,int floor,int duration,int margin) {
        return NativeRunPolicy.eveningAt(date,checkIn,floor,duration,margin);
    }
    public static boolean due(long at,long now) {return now>=at && now-at<=900000;}
}
