package cn.cj.lightcam;
import java.io.*;
import java.util.*;

/** Resolve retail names without identifiers, network access or hidden Android APIs. */
final class Handset {
    private static String trim(String s){return s==null?"":s.trim().replaceAll("\\s+"," ");}
    private static String key(String s){return trim(s).toLowerCase(Locale.ROOT);}
    private static String brandName(String br){
        switch(key(br)){
            case "oneplus":case "一加":return "OnePlus";
            case "oppo":return "OPPO";
            case "huawei":return "HUAWEI";
            case "google":return "Google";
            case "samsung":return "Samsung";
            case "xiaomi":return "Xiaomi";
            case "redmi":return "Redmi";
            case "vivo":return "vivo";
            case "iqoo":return "iQOO";
            case "realme":return "realme";
            case "honor":return "HONOR";
            case "poco":return "POCO";
            case "motorola":return "Motorola";
            case "lge":case "lg":return "LG";
            case "sony":return "Sony";
            case "lenovo":return "Lenovo";
            case "nothing":return "Nothing";
            case "zte":return "ZTE";
            case "honor device co., ltd.":return "HONOR";
            case "asus":return "ASUS";
            case "generic":case "unknown":case "":return "Android";
            default:return trim(br);
        }
    }
    static String retail(String brand,String value){
        String b=brandName(brand),name=trim(value).replaceFirst("(?i)^一加\\s*","OnePlus ");
        if(name.isEmpty())return b;
        if(name.regionMatches(true,0,b,0,b.length())){
            String tail=name.substring(b.length()).trim();return tail.isEmpty()?b:b+" "+tail;
        }
        if(name.matches("(?i)^(Xiaomi|Redmi|POCO|OnePlus|OPPO|iQOO|vivo|realme|HONOR|HUAWEI|Samsung|Google|Motorola|ASUS)\\b.*"))return name;
        return b.equals("Android")?name:b+" "+name;
    }
    static String fallback(String brand,String model){
        String b=brandName(brand),s=trim(model);
        if(s.regionMatches(true,0,b,0,b.length()))s=s.substring(b.length()).trim();
        if(s.matches("(?i)^(galaxy|pixel|find|reno|ace|xiaomi|redmi|poco|mate|nova|magic|honor|zenfone|xperia|edge|moto|note|nothing phone|oppo find|oneplus)\\s*.*")||
            s.matches("(?i)^\\d{1,2}(?:[a-z]{0,2})(?: (?:pro|plus|ultra|max|5G|mini|lite|fe|t|s))*$"))return retail(b,s);
        return b;
    }
    static String resolve(InputStream input,String brand,String maker,String model,String device)throws IOException{
        String m=key(model),d=key(device),b=key(brandName(brand)),o=key(brandName(maker));
        String display=brandName(brand);
        if(b.equals("android")){b=o;display=brandName(maker);}
        String shortModel=m.startsWith(b+" ")?m.substring(b.length()+1).trim():m;
        String picked=null;boolean ambiguous=false;int best=0;
        try(BufferedReader in=new BufferedReader(new InputStreamReader(input,"UTF-8"),65536)){
            String row;
            while((row=in.readLine())!=null){
                int t=row.indexOf('\t');
                boolean exact=t==m.length()&&row.startsWith(m);
                if(!exact&&(t!=shortModel.length()||!row.startsWith(shortModel)))continue;
                String[] v=row.split("\t",-1);
                if(v.length!=4||v[3].trim().isEmpty())continue;
                String group=key(brandName(v[1]));
                boolean hardware=!d.isEmpty()&&v[2].equals(d);
                int score=group.equals(b)?8:group.equals(o)?4:0;
                if(score==0&&!hardware)continue;
                if(hardware)score+=16;
                if(exact)score+=32;
                String candidate=retail(display,v[3]);
                if(key(candidate).equals(b+" "+shortModel)&&fallback(display,shortModel).equals(display))continue;
                if(score>best){best=score;picked=candidate;ambiguous=false;}
                else if(score==best&&!candidate.equalsIgnoreCase(picked))ambiguous=true;
            }
        }
        if(!ambiguous&&picked!=null)return picked;
        return fallback(display,model);
    }
}
