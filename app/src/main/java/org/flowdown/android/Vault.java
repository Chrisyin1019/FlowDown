// SPDX-License-Identifier: GPL-3.0-only
package org.flowdown.android;

import android.content.*;
import android.security.keystore.*;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;
import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;
import org.json.*;

final class Vault {
    private final SharedPreferences prefs;
    private SecretKey key;
    private static final String ALIAS="flowdown.private.v1";
    Vault(Context c) throws Exception {
        prefs=c.getSharedPreferences("vault",0);
        KeyStore store=KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        key=(SecretKey)store.getKey(ALIAS,null);
        if(key==null){
            KeyGenerator g=KeyGenerator.getInstance("AES","AndroidKeyStore");
            g.init(new KeyGenParameterSpec.Builder(ALIAS,KeyProperties.PURPOSE_ENCRYPT|KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            key=g.generateKey();
        }
    }
    String read(String name,String fallback) throws Exception {
        String text=prefs.getString(name,null);
        if(text==null)return fallback;
        byte[] bytes=Base64.decode(text,Base64.NO_WRAP);
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE,key,new GCMParameterSpec(128,bytes,0,12));
        c.updateAAD(name.getBytes(StandardCharsets.UTF_8));
        return new String(c.doFinal(bytes,12,bytes.length-12),StandardCharsets.UTF_8);
    }
    void write(String name,String value) throws Exception {
        Cipher c=Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE,key);
        c.updateAAD(name.getBytes(StandardCharsets.UTF_8));
        byte[] sealed=c.doFinal(value.getBytes(StandardCharsets.UTF_8));
        byte[] blob=Arrays.copyOf(c.getIV(),12+sealed.length);
        System.arraycopy(sealed,0,blob,12,sealed.length);
        if(!prefs.edit().putString(name,Base64.encodeToString(blob,Base64.NO_WRAP)).commit())
            throw new java.io.IOException("storage");
    }
}

