package io.github.aw1y2z.sesame.model.task.antGame;

import android.util.Base64;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;

import javax.crypto.Cipher;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * C-1 城主别慌（lewan/shryou）：XR 宿主 {@code CryptoUtil.lwEncrypt/lwDecrypt} 的 Java 对等实现。
 * <p>XR 依据：GameTask.js [11] {@code fa} / [12] {@code ha}；宿主实现 jadx {@code hi3.java}
 *（case 26/27）+ {@code lk2.java}（MD5 版 EVP_BytesToKey）。
 * <p>算法：AES/CBC/PKCS5Padding + MD5 EVP_BytesToKey（count=1，拼至 48 字节；
 * key = 前 32 字节，IV = 后 16 字节）；每次加密 {@code SecureRandom} 取 12 字节盐；
 * 线格式 {@code Base64("St_EgxM_" + 盐12 + 密文)}。
 * <p>不要与 OpenSSL 兼容套（hi3 case 22/23，8 字节盐、{@code "Salted__"} 头，B-23 指尖幻影用）
 * 混淆——那是另一对方法。
 */
public final class LwCrypto {

    private static final byte[] MAGIC = "St_EgxM_".getBytes(StandardCharsets.US_ASCII);
    private static final int SALT_LEN = 12;
    private static final int KEY_LEN = 32;
    private static final int IV_LEN = 16;

    private LwCrypto() {
    }

    /** MD5 小写 hex（与 MiniGameVendorReporter 私有 {@code md5()} 同值；桥方法需要 public 入口）。 */
    public static String md5Encode(String s) {
        if (s == null) {
            return null;
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("MD5");
            return hex(digest.digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** AES-256-CBC 加密：{@code Base64("St_EgxM_" + 12 字节随机盐 + 密文)}；失败返回 null。 */
    public static String lwEncrypt(String plain, String password) {
        if (plain == null || password == null) {
            return null;
        }
        try {
            byte[] salt = new byte[SALT_LEN];
            new SecureRandom().nextBytes(salt);
            byte[] keyIv = evpBytesToKey(password.getBytes(StandardCharsets.UTF_8), salt);
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.ENCRYPT_MODE,
                    new SecretKeySpec(keyIv, 0, KEY_LEN, "AES"),
                    new IvParameterSpec(keyIv, KEY_LEN, IV_LEN));
            byte[] encrypted = cipher.doFinal(plain.getBytes(StandardCharsets.UTF_8));
            byte[] out = new byte[MAGIC.length + SALT_LEN + encrypted.length];
            System.arraycopy(MAGIC, 0, out, 0, MAGIC.length);
            System.arraycopy(salt, 0, out, MAGIC.length, SALT_LEN);
            System.arraycopy(encrypted, 0, out, MAGIC.length + SALT_LEN, encrypted.length);
            return Base64.encodeToString(out, Base64.NO_WRAP);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 解密 {@link #lwEncrypt} 的产物；长度不足、magic 不符或解密失败返回 null。 */
    public static String lwDecrypt(String base64, String password) {
        if (base64 == null || password == null) {
            return null;
        }
        try {
            byte[] raw = Base64.decode(base64, Base64.DEFAULT);
            if (raw.length < MAGIC.length + SALT_LEN) {
                return null;
            }
            for (int i = 0; i < MAGIC.length; i++) {
                if (raw[i] != MAGIC[i]) {
                    return null;
                }
            }
            byte[] salt = new byte[SALT_LEN];
            System.arraycopy(raw, MAGIC.length, salt, 0, SALT_LEN);
            byte[] keyIv = evpBytesToKey(password.getBytes(StandardCharsets.UTF_8), salt);
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(Cipher.DECRYPT_MODE,
                    new SecretKeySpec(keyIv, 0, KEY_LEN, "AES"),
                    new IvParameterSpec(keyIv, KEY_LEN, IV_LEN));
            byte[] plain = cipher.doFinal(raw, MAGIC.length + SALT_LEN,
                    raw.length - MAGIC.length - SALT_LEN);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** MD5 版 EVP_BytesToKey（count=1）：{@code D_i = MD5(D_{i-1} + password + salt)}，拼至 48 字节。 */
    private static byte[] evpBytesToKey(byte[] password, byte[] salt) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("MD5");
        byte[] keyIv = new byte[KEY_LEN + IV_LEN];
        byte[] prev = new byte[0];
        int filled = 0;
        while (filled < keyIv.length) {
            digest.reset();
            digest.update(prev);
            digest.update(password);
            digest.update(salt);
            prev = digest.digest();
            int n = Math.min(prev.length, keyIv.length - filled);
            System.arraycopy(prev, 0, keyIv, filled, n);
            filled += n;
        }
        return keyIv;
    }

    private static String hex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}
