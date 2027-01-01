package cn.cj.lightcam;

import org.json.*;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Only durable, numeric colour preferences cross the backup boundary. */
final class StyleMemory {
    static final int LIMIT=12;
    final Taste[] saved;
    final int active,base;
    final boolean match;

    StyleMemory(Taste[] items,int slot,int fallback,boolean auto){
        saved=items.clone();
        active=slot>=0&&slot<saved.length&&saved[slot]!=null?slot:-1;
        base=fallback>=0&&fallback<=6?fallback:0;
        match=auto;
    }
    Taste load(int topic){return saved[topic]==null?Taste.initial(topic):saved[topic];}
    Taste selected(){return active<0?Taste.initial(0):load(active);}
    int count(){int n=0;for(Taste t:saved)if(t!=null)n++;return n;}
    StyleMemory save(Taste t,boolean auto){
        Taste[] next=saved.clone();
        next[t.topic]=t.withFilter(t.style(base));
        return new StyleMemory(next,t.topic,base,auto);
    }
    StyleMemory defaults(){return new StyleMemory(saved,-1,0,false);}
    boolean same(StyleMemory other){
        if(active!=other.active||base!=other.base||match!=other.match)return false;
        for(int i=0;i<saved.length;i++){
            Taste a=saved[i],b=other.saved[i];
            if(a!=b&&(a==null||b==null||a.filter!=b.filter||!Arrays.equals(a.v,b.v)))return false;
        }
        return true;
    }
    String encode(){
        try{
            JSONObject doc=new JSONObject().put("lightcamStyles",1).put("active",active)
                .put("baseFilter",base).put("autoMatch",match);
            JSONArray list=new JSONArray();
            for(Taste t:saved)if(t!=null){
                JSONObject o=new JSONObject().put("topic",t.topic).put("filter",t.filter);
                for(int i=0;i<t.v.length;i++)o.put(Taste.KEYS[i],t.v[i]);
                list.put(o);
            }
            return doc.put("profiles",list).toString();
        }catch(JSONException e){throw new IllegalStateException(e);}
    }
    static int number(JSONObject o,String key,int low,int high)throws JSONException{
        Object value=o.get(key);
        if(!(value instanceof Integer)||(Integer)value<low||(Integer)value>high)
            throw new JSONException("Invalid "+key);
        return (Integer)value;
    }
    static StyleMemory parse(String source)throws JSONException{
        if(source.length()>16384)throw new JSONException("File too large");
        // Format contains a root object, one array and flat numeric entries.
        int depth=0;
        for(int i=0;i<source.length();i++){
            char c=source.charAt(i);
            if(c=='{'||c=='['){if(++depth>3)throw new JSONException("Nested value");}
            if(c=='}'||c==']'){if(--depth<0)throw new JSONException("Unexpected end");}
        }
        JSONTokener tokens=new JSONTokener(source);
        JSONObject doc=new JSONObject(tokens);
        if(depth!=0||tokens.nextClean()!=0||doc.length()!=5||!(doc.get("autoMatch") instanceof Boolean))
            throw new JSONException("Invalid backup");
        number(doc,"lightcamStyles",1,1);
        Taste[] entries=new Taste[Taste.NAMES.length];
        int active=number(doc,"active",-1,entries.length-1),base=number(doc,"baseFilter",0,6);
        JSONArray list=doc.getJSONArray("profiles");
        if(list.length()>entries.length)throw new JSONException("Too many profiles");
        for(int i=0;i<list.length();i++){
            JSONObject o=list.getJSONObject(i);
            int topic=number(o,"topic",0,entries.length-1);
            if(entries[topic]!=null||o.length()!=2+Taste.KEYS.length)throw new JSONException("Invalid profile");
            int[] values=new int[Taste.KEYS.length];
            for(int k=0;k<values.length;k++)values[k]=number(o,Taste.KEYS[k],k==5?0:-100,100);
            entries[topic]=new Taste(topic,number(o,"filter",-1,6),values);
        }
        if(active>=0&&entries[active]==null)throw new JSONException("Missing active profile");
        return new StyleMemory(entries,active,base,doc.getBoolean("autoMatch"));
    }
    static StyleMemory read(InputStream in)throws IOException,JSONException{
        if(in==null)throw new IOException("Cannot open file");
        ByteArrayOutputStream data=new ByteArrayOutputStream();
        byte[] buffer=new byte[2048];
        for(int n;(n=in.read(buffer))!=-1;){
            if(data.size()+n>16384)throw new IOException("File too large");
            data.write(buffer,0,n);
        }
        return parse(new String(data.toByteArray(),StandardCharsets.UTF_8));
    }
}
