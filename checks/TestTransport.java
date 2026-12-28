package cn.cj.lightcam;
import javax.net.ssl.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.security.cert.Certificate;
import org.json.*;
import java.util.Collections;

/** No sockets or real credentials. Provide local HTTP fixtures to the production client. */
public class TestTransport {
    static int status;
    static String response;
    static Fake last;
    static class Fake extends HttpsURLConnection {
        ByteArrayOutputStream buffer=new ByteArrayOutputStream();
        Fake(URL url){super(url);last=this;}
        public void disconnect(){}
        public void connect(){}
        public boolean usingProxy(){return false;}
        public String getCipherSuite(){return "";}
        public Certificate[] getServerCertificates(){return null;}
        public Certificate[] getLocalCertificates(){return null;}
        public int getResponseCode(){return status;}
        public InputStream getInputStream(){return new ByteArrayInputStream(response.getBytes(StandardCharsets.UTF_8));}
        public OutputStream getOutputStream(){return buffer;}
    }
    public static void main(String[] args)throws Exception{
        URL.setURLStreamHandlerFactory(protocol->"https".equals(protocol)?new URLStreamHandler(){
            protected URLConnection openConnection(URL url){return new Fake(url);}
        }:null);
        ModelApi.Config cfg=new ModelApi.Config("https://example.org/v1","test-model","fake-token");
        ModelApi api=new ModelApi();status=200;
        response="{\"choices\":[{\"message\":{\"content\":\"{\\\"zoom\\\":2,\\\"filter\\\":\\\"leica\\\"}\"}}]}";
        Commands p=api.ask(cfg,"back",Collections.emptyList(),"两倍徕卡滤镜");
        if(p.zoom!=2||p.filter!=1||last.getInstanceFollowRedirects()||!"POST".equals(last.getRequestMethod()))throw new AssertionError();
        if(!"Bearer fake-token".equals(last.getRequestProperty("Authorization")))throw new AssertionError();
        JSONObject body=new JSONObject(last.buffer.toString("UTF-8"));
        if(!body.getString("model").equals("test-model")||body.toString().contains(cfg.key))throw new AssertionError();
        response="not json";
        for(int i:new int[]{200,302,401,402,403,429,503}){
            status=i;
            try{api.ask(cfg,"back",Collections.emptyList(),"拍照");throw new AssertionError(i);}
            catch(IOException expected){if(expected.getMessage().contains(cfg.key))throw new AssertionError();}
        }
        System.out.println("PASS offline HTTP fixtures, headers, redirects and failure handling");
    }
}
