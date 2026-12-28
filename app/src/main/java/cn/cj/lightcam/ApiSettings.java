package cn.cj.lightcam;

import android.content.*;
import android.security.keystore.*;
import android.util.Base64;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import java.io.*;
import java.security.KeyStore;

/** Keep the API key bound to its HTTPS endpoint. No raw keys in saved view state or prefs. */
final class ApiSettings {
    static final String ALIAS="lightcam.dialog.apikey.1";
    final SharedPreferences p;
    ApiSettings(Context app){p=app.getSharedPreferences("assistant16",Context.MODE_PRIVATE);}
    String endpoint(){return p.getString("endpoint",ModelApi.DEFAULT);}
    String model(){return p.getString("model",ModelApi.MODEL);}
    boolean enabled(){return p.getBoolean("enabled",false)&&p.contains("box");}
    boolean automatic(){return p.getBoolean("autoSend",false);}
    private static KeyStore store()throws Exception{
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");store.load(null);return store;
    }
    private static SecretKey secret(boolean create)throws Exception{
        KeyStore s=store();
        if(s.containsAlias(ALIAS))return (SecretKey)s.getKey(ALIAS,null);
        if(!create)throw new IOException();
        KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256).build());
        return generator.generateKey();
    }
    ModelApi.Config resolve(String url,String name,String input)throws IOException{
        String address=ModelApi.endpoint(url);
        if(!input.trim().isEmpty())return new ModelApi.Config(address,name,input);
        if(!p.contains("box"))throw new IOException("请填写 API Key");
        if(!address.equals(endpoint()))throw new IOException("更换服务地址时，请重新填写对应的密钥");
        try{
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE,secret(false),new GCMParameterSpec(128,Base64.decode(p.getString("iv",""),Base64.NO_WRAP)));
            cipher.updateAAD(address.getBytes("UTF-8"));
            String token=new String(cipher.doFinal(Base64.decode(p.getString("box",""),Base64.NO_WRAP)),"UTF-8");
            return new ModelApi.Config(address,name,token);
        }catch(Exception e){throw new IOException("无法读取本机密钥，请重新设置");}
    }
    ModelApi.Config current()throws IOException{
        if(!enabled())throw new IOException("模型对话未启用");
        return resolve(endpoint(),model(),"");
    }
    void save(boolean use,boolean auto,String url,String name,String value)throws IOException{
        if(!use&&value.trim().isEmpty()){
            p.edit().putBoolean("enabled",false).putBoolean("autoSend",auto).apply();return;
        }
        ModelApi.Config cfg=resolve(url,name,value);
        try{
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.ENCRYPT_MODE,secret(true));
            cipher.updateAAD(cfg.endpoint.getBytes("UTF-8"));
            byte[] box=cipher.doFinal(cfg.key.getBytes("UTF-8"));
            p.edit().putString("box",Base64.encodeToString(box,Base64.NO_WRAP))
                .putString("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP))
                .putString("endpoint",cfg.endpoint).putString("model",cfg.model)
                .putBoolean("enabled",use).putBoolean("autoSend",auto).apply();
        }catch(Exception e){throw new IOException("系统密钥库不可用，未保存密钥");}
    }
    void clear(){
        p.edit().clear().apply();
        try{store().deleteEntry(ALIAS);}catch(Exception ignored){}
    }
}
