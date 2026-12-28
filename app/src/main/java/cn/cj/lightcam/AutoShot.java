package cn.cj.lightcam;

/** Metering uses low-resolution preview data only. Neither sample is saved. */
final class AutoShot {
    static final int WIDTH=96,HEIGHT=72;
    static int choose(int[] first,int[] last,int iso,long nanos,boolean bracket,boolean manual){
        if(manual)return Fusion.DETAIL;
        int shadows=0,whites=0,light=0,moved=0;
        if(last!=null)for(int i=0;i<last.length;i++){
            int value=gray(last[i]);light+=value;
            if(value<55)shadows++;
            if(value>239)whites++;
            if(first!=null&&Math.abs(gray(first[i])-value)>24)moved++;
        }
        int total=last==null?1:last.length;
        if(moved>total*.085)return Fusion.DETAIL;
        boolean dim=iso>=800||nanos>=45000000L||last!=null&&light<total*56&&iso>=300;
        boolean backlit=last!=null&&shadows>total*.12&&whites>total*.014;
        if(!dim&&bracket&&backlit&&nanos<27000000L)return Fusion.HDR;
        if(dim)return Fusion.NIGHT;
        if(iso>=200||nanos>=14000000L)return Fusion.STACK;
        return Fusion.DETAIL;
    }
    static int gray(int c){return (54*((c>>16)&255)+183*((c>>8)&255)+19*(c&255))>>8;}
}
