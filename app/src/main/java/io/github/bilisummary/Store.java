package io.github.bilisummary;

import android.content.*;
import android.security.keystore.*;
import android.util.*;
import android.util.Base64;

import io.github.bilisummary.core.*;

import org.json.*;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.*;

import javax.crypto.*;
import javax.crypto.spec.GCMParameterSpec;

public final class Store {
    private final SharedPreferences prefs, secrets;
    private final File history;

    public Store(Context c) {
        prefs = c.getSharedPreferences("settings", 0);
        secrets = c.getSharedPreferences("vault", 0);
        history = new File(c.getFilesDir(), "history");
        history.mkdirs();
    }

    public synchronized Settings settings() throws Exception {
        JSONObject j = new JSONObject(prefs.getString("config", "{}"));
        j.put("apiKey", secret("summaryKey")).put("transcriptionApiKey", secret("asrKey"));
        return Settings.from(j);
    }

    public synchronized void save(Settings s) throws Exception {
        String a = encrypt(s.apiKey), b = encrypt(s.transcriptionApiKey);
        if (!secrets.edit().putString("summaryKey", a).putString("asrKey", b).commit())
            throw new IOException("密钥保存失败。");
        if (!prefs.edit().putString("config", s.json(false).toString()).commit())
            throw new IOException("配置保存失败。");
    }

    public synchronized String cookie() throws Exception {
        return secret("cookie");
    }

    public synchronized void cookie(String cookie) throws Exception {
        if (!secrets.edit().putString("cookie", encrypt(cookie)).commit())
            throw new IOException("登录状态保存失败。");
    }

    public synchronized void logout() {
        secrets.edit().remove("cookie").apply();
        prefs.edit().remove("username").apply();
    }

    public String username() {
        return prefs.getString("username", "");
    }

    public void username(String name) {
        prefs.edit().putString("username", name).apply();
    }

    private String secret(String key) throws Exception {
        String value = secrets.getString(key, "");
        if (value.isEmpty()) return "";
        try {
            String[] parts = value.split(":");
            Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
            c.init(
                    Cipher.DECRYPT_MODE,
                    vaultKey(),
                    new GCMParameterSpec(128, Base64.decode(parts[0], Base64.NO_WRAP)));
            return new String(
                    c.doFinal(Base64.decode(parts[1], Base64.NO_WRAP)), StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new IOException("本机密钥无法解密，请在设置中重置本地凭据并重新配置。", e);
        }
    }

    public void resetSecrets() {
        secrets.edit().clear().apply();
        prefs.edit().remove("username").apply();
    }

    private String encrypt(String value) throws Exception {
        if (value.isEmpty()) return "";
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, vaultKey());
        return Base64.encodeToString(c.getIV(), Base64.NO_WRAP)
                + ":"
                + Base64.encodeToString(
                        c.doFinal(value.getBytes(StandardCharsets.UTF_8)), Base64.NO_WRAP);
    }

    private javax.crypto.SecretKey vaultKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (!ks.containsAlias("bili-summary-v1")) {
            KeyGenerator g =
                    KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            g.init(
                    new KeyGenParameterSpec.Builder(
                                    "bili-summary-v1",
                                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                            .build());
            g.generateKey();
        }
        return (javax.crypto.SecretKey) ks.getKey("bili-summary-v1", null);
    }

    private File file(String key) {
        if (!key.matches("BV[A-Za-z0-9]{10}:[0-9]+")) throw new IllegalArgumentException("无效视频标识");
        return new File(history, key.replace(':', '_') + ".json");
    }

    public synchronized void put(JSONObject record) throws Exception {
        Video v = Video.from(record.getJSONObject("video"));
        AtomicFile f = new AtomicFile(file(v.key()));
        FileOutputStream out = null;
        try {
            out = f.startWrite();
            out.write(record.toString().getBytes(StandardCharsets.UTF_8));
            f.finishWrite(out);
        } catch (Exception e) {
            if (out != null) f.failWrite(out);
            throw e;
        }
        List<File> files = files();
        for (int i = 100; i < files.size(); i++) new AtomicFile(files.get(i)).delete();
    }

    public synchronized JSONObject get(String key) throws Exception {
        File f = file(key);
        if (!f.exists()) return null;
        return new JSONObject(new String(new AtomicFile(f).readFully(), StandardCharsets.UTF_8));
    }

    public synchronized List<JSONObject> records() {
        List<JSONObject> result = new ArrayList<>();
        for (File f : files())
            try {
                result.add(
                        new JSONObject(
                                new String(new AtomicFile(f).readFully(), StandardCharsets.UTF_8)));
            } catch (Exception ignored) {
            }
        return result;
    }

    private List<File> files() {
        File[] files = history.listFiles((d, n) -> n.endsWith(".json"));
        List<File> list = new ArrayList<>(Arrays.asList(files == null ? new File[0] : files));
        list.sort(Comparator.comparingLong(File::lastModified).reversed());
        return list;
    }

    public synchronized void delete(String key) {
        new AtomicFile(file(key)).delete();
    }

    public synchronized void clearHistory() {
        for (File f : files()) new AtomicFile(f).delete();
    }
}
