package org.autoding.research;
import android.content.Context;
import android.location.Location;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.security.KeyStore;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONObject;

/** Site coordinates stay in private encrypted storage and never enter diagnostics. */
final class SiteLocationStore {
    private static final String ALIAS="autoding_site_v1",PREF="site_location";
    private static SecretKey key(boolean create)throws Exception{
        KeyStore ks=KeyStore.getInstance("AndroidKeyStore");ks.load(null);
        if(ks.containsAlias(ALIAS))return (SecretKey)ks.getKey(ALIAS,null);
        if(!create)throw new IllegalStateException("site-key-missing");
        KeyGenerator generator=KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES,"AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT).setKeySize(256).setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
        return generator.generateKey();
    }
    static void save(Context c,Location point)throws Exception{
        if(!valid(point)||point.isMock()||android.os.SystemClock.elapsedRealtimeNanos()<point.getElapsedRealtimeNanos()||android.os.SystemClock.elapsedRealtimeNanos()-point.getElapsedRealtimeNanos()>120000000000L)throw new IllegalArgumentException("site-accuracy-low");
        JSONObject value=new JSONObject();value.put("lat",point.getLatitude());value.put("lon",point.getLongitude());value.put("accuracy",point.getAccuracy());
        byte[] bytes=value.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        try{
            Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.ENCRYPT_MODE,key(true));cipher.updateAAD(ALIAS.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            byte[] encrypted=cipher.doFinal(bytes);
            if(!c.getSharedPreferences(PREF,0).edit().putString("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP)).putString("cipher",Base64.encodeToString(encrypted,Base64.NO_WRAP)).putInt("radius",100).putLong("savedAt",System.currentTimeMillis()).commit())throw new IllegalStateException("site-save-failed");
        }finally{Arrays.fill(bytes,(byte)0);}
    }
    static Location read(Context c)throws Exception{
        android.content.SharedPreferences p=c.getSharedPreferences(PREF,0);
        Cipher cipher=Cipher.getInstance("AES/GCM/NoPadding");cipher.init(Cipher.DECRYPT_MODE,key(false),new GCMParameterSpec(128,Base64.decode(p.getString("iv",""),Base64.NO_WRAP)));cipher.updateAAD(ALIAS.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        byte[] bytes=cipher.doFinal(Base64.decode(p.getString("cipher",""),Base64.NO_WRAP));
        try{JSONObject j=new JSONObject(new String(bytes,java.nio.charset.StandardCharsets.UTF_8));Location site=new Location("saved-site");site.setLatitude(j.getDouble("lat"));site.setLongitude(j.getDouble("lon"));site.setAccuracy((float)j.getDouble("accuracy"));if(!valid(site))throw new IllegalStateException("site-invalid");return site;}finally{Arrays.fill(bytes,(byte)0);}
    }
    static boolean saved(Context c){return c.getSharedPreferences(PREF,0).contains("cipher");}
    static boolean active(Context c){android.content.SharedPreferences p=c.getSharedPreferences(PREF,0);if(!p.getBoolean("enabled",false))return false;try{return !java.time.LocalDate.now(NativeRunPolicy.ZONE).isBefore(java.time.LocalDate.parse(p.getString("from","")));}catch(Exception error){return true;}}
    static void enableFrom(Context c,String date)throws Exception{
        read(c);java.time.LocalDate.parse(date);
        if(!c.getSharedPreferences(PREF,0).edit().putBoolean("enabled",true).putString("from",date).commit())throw new IllegalStateException("site-save-failed");
    }
    private static boolean valid(Location p){return p!=null&&Double.isFinite(p.getLatitude())&&Math.abs(p.getLatitude())<=90&&Double.isFinite(p.getLongitude())&&Math.abs(p.getLongitude())<=180&&p.hasAccuracy()&&Float.isFinite(p.getAccuracy())&&p.getAccuracy()>0&&p.getAccuracy()<=50;}
    static void disable(Context c)throws Exception{if(!c.getSharedPreferences(PREF,0).edit().putBoolean("enabled",false).commit())throw new IllegalStateException("site-save-failed");}
    static JSONObject status(Context c){JSONObject j=new JSONObject();try{android.content.SharedPreferences p=c.getSharedPreferences(PREF,0);j.put("siteSaved",saved(c));j.put("label","工作地点");j.put("radiusMeters",100);j.put("enabled",p.getBoolean("enabled",false));j.put("effectiveFrom",p.getString("from",""));j.put("activeToday",active(c));j.put("fixedOutsideEnabled",false);}catch(Exception ignored){}return j;}
}
