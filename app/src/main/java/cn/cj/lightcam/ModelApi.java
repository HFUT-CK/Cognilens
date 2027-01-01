package cn.cj.lightcam;

import org.json.*;
import javax.net.ssl.HttpsURLConnection;
import java.io.*;
import java.net.*;
import java.util.*;

/** Separate text and consented visual requests, compatible with the chat completions API. */
final class ModelApi {
    static final String DEFAULT="https://api.deepseek.com",MODEL="deepseek-flash";
    static final class Config {
        final String endpoint,model,key;
        Config(String address,String model,String key)throws IOException{
            this.endpoint=endpoint(address);
            this.model=model.trim();this.key=key.trim();
            if(this.model.isEmpty()||this.model.length()>160)throw new IOException("请填写模型名称");
            if(this.key.isEmpty()||!this.key.matches("[!-~]{1,2048}"))throw new IOException("请填写有效的 API Key");
        }
    }
    static String endpoint(String address)throws IOException{
        try{
            URI uri=new URI(address.trim());
            if(!"https".equalsIgnoreCase(uri.getScheme())||uri.getHost()==null||uri.getRawUserInfo()!=null||
                uri.getRawQuery()!=null||uri.getRawFragment()!=null||uri.getPort()>65535||uri.getPort()==0)
                throw new IllegalArgumentException();
            String v=uri.toASCIIString().replaceFirst("/+$","");
            return v.endsWith("/chat/completions")?v:v+"/chat/completions";
        }catch(Exception e){throw new IOException("请填 HTTPS 服务地址，不要包含账号、查询参数或密钥");}
    }
    static JSONObject line(String role,String content)throws JSONException{
        return new JSONObject().put("role",role).put("content",content);
    }
    static JSONObject body(Config cfg,String state,List<String> history,String message)throws Exception{
        JSONArray messages=new JSONArray().put(line("system",Commands.SYSTEM+"\n当前相机状态 "+state));
        int first=Math.max(0,history.size()-8);
        for(int i=first;i<history.size();i++)messages.put(line(i%2==0?"user":"assistant",history.get(i)));
        messages.put(line("user",message));
        JSONObject req=new JSONObject().put("model",cfg.model).put("messages",messages)
            .put("stream",false).put("max_tokens",1000);
        if("api.deepseek.com".equalsIgnoreCase(new URL(cfg.endpoint).getHost())){
            req.put("response_format",new JSONObject().put("type","json_object"));
            if(cfg.model.startsWith("deepseek-flash")||cfg.model.startsWith("deepseek-v4"))
                req.put("thinking",new JSONObject().put("type","disabled"));
        }
        return req;
    }
    static Commands read(String result)throws Exception{
        String raw=new JSONObject(result).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content");
        return Commands.parse(raw);
    }
    private volatile HttpsURLConnection active;
    private volatile boolean cancelled;
    void cancel(){
        cancelled=true;
        HttpsURLConnection c=active;
        if(c!=null)new Thread(c::disconnect,"Camera-chat-close").start();
    }
    Commands ask(Config cfg,String state,List<String> history,String message)throws IOException{
        try{return read(exchange(cfg,body(cfg,state,history,message)));}
        catch(IOException e){throw e;}
        catch(Exception e){throw new IOException("模型未返回有效的相机指令，没有执行操作");}
    }
    static JSONObject visualBody(Config cfg,String system,String context,String jpeg)throws Exception{
        JSONArray content=new JSONArray().put(new JSONObject().put("type","text").put("text",context))
            .put(new JSONObject().put("type","image_url").put("image_url",new JSONObject().put("url","data:image/jpeg;base64,"+jpeg)));
        JSONObject req=body(cfg,"",Collections.emptyList(),"");
        return req.put("messages",new JSONArray().put(line("system",system)).put(new JSONObject().put("role","user").put("content",content)));
    }
    String vision(Config cfg,String system,String context,String jpeg)throws Exception{
        return new JSONObject(exchange(cfg,visualBody(cfg,system,context,jpeg)))
            .getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content");
    }
    private String exchange(Config cfg,JSONObject request)throws IOException{
        HttpsURLConnection c=null;
        try{
            byte[] payload=request.toString().getBytes("UTF-8");
            if(cancelled)throw new IOException("已取消");
            c=(HttpsURLConnection)new URL(cfg.endpoint).openConnection();active=c;
            c.setConnectTimeout(8500);c.setReadTimeout(25000);
            c.setUseCaches(false);c.setInstanceFollowRedirects(false);c.setRequestMethod("POST");
            c.setRequestProperty("Authorization","Bearer "+cfg.key);
            c.setRequestProperty("Content-Type","application/json; charset=utf-8");
            c.setRequestProperty("Accept","application/json");c.setDoOutput(true);c.setFixedLengthStreamingMode(payload.length);
            if(cancelled)throw new IOException("已取消");
            try(OutputStream out=c.getOutputStream()){out.write(payload);}
            int code=c.getResponseCode();
            if(code==401||code==403)throw new IOException("密钥无效或模型没有访问权限");
            if(code==402)throw new IOException("模型账户余额不足");
            if(code==429)throw new IOException("模型请求过于频繁，请稍后再试");
            if(code<200||code>=300)throw new IOException("服务返回 HTTP "+code+"，请检查地址和模型名");
            ByteArrayOutputStream buf=new ByteArrayOutputStream();
            try(InputStream in=c.getInputStream()){
                byte[] bytes=new byte[4096];int n;
                while((n=in.read(bytes))!=-1){
                    if(buf.size()+n>131072||cancelled)throw new IOException("结果过长或已取消");
                    buf.write(bytes,0,n);
                }
            }
            return buf.toString("UTF-8");
        }catch(SocketTimeoutException e){throw new IOException("等待模型超时，请重试");}
        catch(IOException e){
            if(e.getClass()==IOException.class)throw e;
            throw new IOException("无法连接模型，请检查网络、证书和服务地址");
        }catch(Exception e){throw new IOException("模型请求失败，请检查配置");}
        finally{if(c!=null)c.disconnect();active=null;}
    }
}
