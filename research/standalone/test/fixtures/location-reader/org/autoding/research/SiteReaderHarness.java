package org.autoding.research;
import android.content.Context;import android.location.Location;import android.os.Handler;
public class SiteReaderHarness {
 static int checks,calls;static Location value;static String reason;
 static void check(boolean ok,String name){if(!ok)throw new AssertionError(name);checks++;}
 static SiteLocationReader begin(Context c){calls=0;value=null;reason=null;SiteLocationReader r=new SiteLocationReader();r.read(c,p->p.accuracy<=35,(p,code)->{calls++;value=p;reason=code;});return r;}
 static Location point(float accuracy){Location p=new Location();p.accuracy=accuracy;return p;}
 public static void main(String[] args){
  Context c=new Context();begin(c);c.manager.send("network",point(150));check(calls==0,"coarse network waits");c.manager.send("network",point(10));check(calls==1&&value.accuracy==10&&c.manager.cancelled(),"improved update from same indoor provider wins");Handler.drain();check(calls==1,"timeout after success has no callback");
  c=new Context();SiteLocationReader r=begin(c);r.cancel();c.manager.send("gps",point(10));Handler.drain();check(calls==0&&c.manager.cancelled(),"cancel ignores queued result");
  c=new Context();begin(c);Location mock=point(5);mock.mock=true;c.manager.send("network",mock);c.manager.cache.put("gps",point(10));Handler.drain();check(calls==1&&value==null&&reason.equals("location-unreliable"),"mock never accepted and cache cannot overrule live response");
  c=new Context();begin(c);c.manager.send("network",point(150));Handler.drain();check(calls==1&&value.accuracy==150&&c.manager.cancelled(),"deadline returns coarse fix for uncertain classification");
  c=new Context();begin(c);Location stale=point(5);stale.elapsed=1;c.manager.send("gps",stale);Handler.drain();check(value==null&&calls==1,"stale live point rejected");
  c=new Context();begin(c);Location future=point(5);future.elapsed=300000000001L;c.manager.send("gps",future);Handler.drain();check(value==null&&calls==1,"future point rejected before rounding");
  c=new Context();begin(c);c.manager.send("gps",point(Float.NaN));Handler.drain();check(value==null&&calls==1,"nonfinite accuracy rejected");
  c=new Context();c.permission=-1;begin(c);check(calls==1&&reason.equals("location-permission-required")&&c.manager.callbacks.isEmpty(),"no permission no provider access");
  c=new Context();c.manager.enabled=false;begin(c);check(calls==1&&reason.equals("location-disabled"),"disabled location gives reason");
  c=new Context();c.manager.reject.add("fused");begin(c);c.manager.send("network",point(20));check(calls==1&&value.accuracy==20&&c.manager.cancelled(),"one provider failure leaves others usable");
  c=new Context();begin(c);c.manager.send("fused",point(22));check(calls==1&&value.accuracy==22&&c.manager.cancelled(),"system fused source can resolve indoor check");
  c=new Context();begin(c);Handler.drain();check(calls==1&&value==null&&reason.equals("location-provider-timeout")&&c.manager.cancelled(),"silent live providers reported distinctly");
  c=new Context();begin(c);c.manager.cache.put("network",point(15));Handler.drain();check(calls==1&&value.accuracy==15&&c.manager.cancelled(),"very recent system fix at the deadline");
  c=new Context();begin(c);Location old=point(5);old.elapsed=280000000000L;c.manager.cache.put("gps",old);c.manager.cache.put("fused",mock);Handler.drain();check(calls==1&&value==null&&reason.equals("location-provider-timeout"),"stale and mock cache rejected");
  c=new Context();c.manager.reject.addAll(java.util.Arrays.asList("gps","network","fused"));begin(c);check(calls==1&&reason.equals("location-read-failed"),"all providers reject registration");
  Handler.drain();System.out.println("PASS: "+checks+" location reader lifecycle checks");
 }
}
