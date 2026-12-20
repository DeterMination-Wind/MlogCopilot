package mlogcopilot.util;

import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

public final class Hashing{
    private static final Charset UTF_8 = Charset.forName("UTF-8");

    private Hashing(){
    }

    public static String sha256(String value){
        try{
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest((value == null ? "" : value).getBytes(UTF_8));
            StringBuilder result = new StringBuilder(bytes.length * 2);
            for(byte b : bytes){
                result.append(Character.forDigit((b >>> 4) & 0xf, 16));
                result.append(Character.forDigit(b & 0xf, 16));
            }
            return result.toString();
        }catch(NoSuchAlgorithmException e){
            throw new IllegalStateException("SHA-256 is required", e);
        }
    }
}
