package org.autoding.research;
public final class SiteLocationPolicyHarness {
    static int count;
    static void check(String want,double d,double a,double b,double r,long age,boolean mock){String got=SiteLocationPolicy.classify(d,a,b,r,age,mock);if(!want.equals(got))throw new AssertionError(want+" != "+got);count++;}
    public static void main(String[] args){
        check("inside",0,15,15,100,0,false);
        check("inside",70,15,15,100,120000,false);
        check("location-uncertain",70.001,15,15,100,1,false);
        check("location-uncertain",130,15,15,100,1,false);
        check("outside",130.001,15,15,100,1,false);
        check("location-uncertain",0,150,15,100,1,false);
        check("location-uncertain",1000,85,15,100,1,false);
        check("location-unreliable",0,15,15,100,120001,false);
        check("location-unreliable",0,15,15,100,-1,false);
        check("mock-location-unexpected",0,15,15,100,1,true);
        for(double invalid:new double[]{Double.NaN,Double.POSITIVE_INFINITY,Double.NEGATIVE_INFINITY,-1}){
            check("location-unreliable",invalid,15,15,100,1,false);
            check("location-unreliable",0,invalid,15,100,1,false);
            check("location-unreliable",0,15,invalid,100,1,false);
            check("location-unreliable",0,15,15,invalid,1,false);
        }
        check("location-unreliable",0,0,15,100,1,false);
        check("location-unreliable",0,15,0,100,1,false);
        check("location-unreliable",0,15,15,0,1,false);
        System.out.println("PASS: "+count+" site location boundary checks");
    }
}
