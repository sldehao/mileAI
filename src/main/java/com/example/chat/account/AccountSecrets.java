package com.example.chat.account;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** 密码使用带独立随机盐的 PBKDF2；高熵会话及恢复码只保存 SHA-256 摘要。 */
public final class AccountSecrets {
    private static final SecureRandom RANDOM=new SecureRandom();
    private static final int ITERATIONS=600000;
    private AccountSecrets() {}
    public static String token() {byte[] b=new byte[32];RANDOM.nextBytes(b);return Base64.getUrlEncoder().withoutPadding().encodeToString(b);}
    public static String digest(String value) {
        try{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));}
        catch(GeneralSecurityException e){throw new IllegalStateException(e);}
    }
    public static String hashPassword(String password) {
        byte[] salt=new byte[16];RANDOM.nextBytes(salt);
        return ITERATIONS+":"+Base64.getEncoder().encodeToString(salt)+":"+Base64.getEncoder().encodeToString(derive(password,salt,ITERATIONS));
    }
    public static boolean verify(String password,String encoded) {
        try {String[] fields=encoded.split(":");int iterations=Integer.parseInt(fields[0]);
            if(iterations!=ITERATIONS)return false;
            return MessageDigest.isEqual(Base64.getDecoder().decode(fields[2]),derive(password,Base64.getDecoder().decode(fields[1]),iterations));
        }catch(RuntimeException e){return false;}
    }
    public static boolean equal(String a,String b) {return a!=null&&b!=null&&MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8),b.getBytes(StandardCharsets.UTF_8));}
    private static byte[] derive(String password,byte[] salt,int iterations) {
        var spec=new PBEKeySpec(password.toCharArray(),salt,iterations,256);
        try{return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();}
        catch(GeneralSecurityException e){throw new IllegalStateException(e);}finally{spec.clearPassword();}
    }
}
