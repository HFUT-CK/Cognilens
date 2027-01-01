package cn.cj.lightcam;

/** 24 point optics. Paths use move, line, cubic and close commands only. */
final class Symbols {
    static final int GUIDE=81;
    static final int LIGHT=0,LENS=1,FILTER=2,FRAME=3,MIC=4,FLIP=5,ALBUM=6,QUALITY=7,MORE=8,SOUND=9,AI=10,CHAT=11;
    static String path(int icon,boolean on){
        switch(icon){
            case CHAT:return "M 5 17 C 0 13 2 4 12 4 C 24 4 25 19 12 19 L 9 18.5 L 4 21 Z M 7.5 10 L 16 10 M 7.5 13.5 L 13 13.5";
            case GUIDE:return "M 3 9 L 3 4 L 8 4 M 16 4 L 21 4 L 21 9 M 21 15 L 21 20 L 16 20 M 8 20 L 3 20 L 3 15 M 12 7 L 13.4 10.6 L 17 12 L 13.4 13.4 L 12 17 L 10.6 13.4 L 7 12 L 10.6 10.6 Z";
            case AI:return "M 4 6 L 13 6 M 16 6 L 20 6 M 4 12 L 7 12 M 10 12 L 20 12 M 4 18 L 13 18 M 16 18 L 20 18 "+circle(14.5,6,2.1)+" "+circle(8.5,12,2.1)+" "+circle(14.5,18,2.1);
            case LIGHT:return "M 13.8 2 L 4.5 13.7 L 11 13.7 L 10 22 L 19.5 10.3 L 13 10.3 Z";
            case LENS:return circle(12,12,9.3)+" "+circle(12,12,5.7)+" M 9.1 11.3 C 9.4 10.1 10.2 9.3 11.3 9.1";
            case FILTER:return circle(12,8.45,5.8)+" "+circle(7.95,15.35,5.8)+" "+circle(16.05,15.35,5.8);
            case FRAME:return box(2.1,3.65,21.9,20.35,3.1)+" M 2.4 15.25 L 21.5 15.25 M 5.9 11.6 L 8.9 8.6 L 12.3 12 L 14.1 10.2 L 16.05 12.15";
            case MIC:return box(8.35,2,15.65,14.9,3.65)+" M 5 10.8 C 5 20.5 19 20.5 19 10.8 M 12 18.1 L 12 22 M 9.25 22 L 14.75 22";
            case FLIP:return "M 2.65 10 C 4.35 2.15 15.65 .9 20.2 8.25 M 20.3 3.9 L 20.3 8.6 L 15.6 8.6 M 21.35 14 C 19.65 21.85 8.35 23.1 3.8 15.75 M 3.7 20.1 L 3.7 15.4 L 8.4 15.4";
            case ALBUM:return box(2.5,3.5,21.5,20.5,3.2)+" "+circle(15.7,8.8,1.65)+" M 2.9 16.5 L 8 11.5 L 16.7 20.1 M 13.2 16.8 L 17.6 12.5 L 21.2 16.1";
            case QUALITY:return "M 12 2 L 14.7 9.3 L 22 12 L 14.7 14.7 L 12 22 L 9.3 14.7 L 2 12 L 9.3 9.3 Z";
            case MORE:return on?"M 5 15 L 12 8.25 L 19 15":"M 5 9 L 12 15.75 L 19 9";
            case SOUND:return "M 2.6 9 L 6.6 9 L 11.9 4.25 L 11.9 19.75 L 6.6 15 L 2.6 15 Z "+(on?
                "M 15.7 8.6 C 17.7 10.65 17.7 13.35 15.7 15.4 M 18.65 5.75 C 22 9.25 22 14.75 18.65 18.25":
                "M 16.5 9.75 L 21 14.25 M 21 9.75 L 16.5 14.25");
            default:return "";
        }
    }
    static String circle(double x,double y,double r){return box(x-r,y-r,x+r,y+r,r);}
    static String box(double x,double y,double u,double v,double r){
        double l=x+r,t=y+r,b=v-r,a=u-r,k=r*.55228475;
        return "M "+l+" "+y+" L "+a+" "+y+" C "+(a+k)+" "+y+" "+u+" "+(t-k)+" "+u+" "+t+
          " L "+u+" "+b+" C "+u+" "+(b+k)+" "+(a+k)+" "+v+" "+a+" "+v+
          " L "+l+" "+v+" C "+(l-k)+" "+v+" "+x+" "+(b+k)+" "+x+" "+b+
          " L "+x+" "+t+" C "+x+" "+(t-k)+" "+(l-k)+" "+y+" "+l+" "+y+" Z";
    }
    static float weight(int icon){return icon==MORE?2.35f:icon==FILTER?1.58f:1.78f;}
}
