package com.kumu.billagg;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.security.KeyStore;
import java.util.Arrays;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * Encrypted storage for the meal-card account/password (v10 auto re-login).
 *
 * The AES/GCM key lives in AndroidKeyStore (alias fixed, never leaves the
 * device keystore); SharedPreferences holds only Base64(IV || ciphertext)
 * plus a masked account string for display (last 2 chars). Plaintext is
 * never written to disk, logs, notes, or diagnostic exports, and is only
 * decrypted in memory at the moment of auto-fill. Deleting removes both
 * the ciphertext and the keystore key. If the key is invalidated or
 * decryption fails, the stored blob is cleared and the caller prompts the
 * user to set the credentials again.
 */
public class CardCredentialStore {

    private static final String PREFS = "card_credentials";
    private static final String KEY_BLOB = "blob";
    private static final String KEY_MASKED = "masked_account";
    // v20 anti-lockout state, persisted with the credential so a stop
    // survives page entries and app restarts (v19 kept it in memory and
    // reset the attempt budget on every entry into the card page, which
    // is how repeated submits walked into a 10-minute lockout).
    private static final String KEY_VERIFIED = "verified";
    private static final String KEY_STOPPED = "stopped";
    private static final String KEY_STOP_REASON = "stop_reason";
    private static final String KEY_STOP_NOTE = "stop_note";
    private static final String KEY_ATTEMPTS = "attempts";
    private static final String KEY_SUBMIT_PENDING_TS = "submit_pending_ts";
    private static final String KEY_ALIAS = "billagg_card_login";
    private static final int GCM_IV_BYTES = 12;
    private static final int GCM_TAG_BITS = 128;

    private final SharedPreferences prefs;

    public CardCredentialStore(Context ctx) {
        prefs = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public boolean hasCredentials() {
        String blob = prefs.getString(KEY_BLOB, null);
        return blob != null && !blob.isEmpty();
    }

    /** Masked account for display (last 2 chars), or "" when unset. */
    public String maskedAccount() {
        String m = prefs.getString(KEY_MASKED, "");
        return m == null ? "" : m;
    }

    /**
     * Save a new credential. v20: a freshly saved credential is
     * UNVERIFIED — it will only be filled into the login form, never
     * auto-submitted, until the user manually logs in with it once.
     * Saving is also one of only two ways to clear a persisted stop
     * (the other is the confirmed 立即重登 button).
     */
    public void save(String account, String password) throws Exception {
        String blob = CardLoginLogic.encodeCredentials(keyStoreBox(), account, password);
        prefs.edit()
                .putString(KEY_BLOB, blob)
                .putString(KEY_MASKED, CardLoginLogic.maskAccount(account))
                .putBoolean(KEY_VERIFIED, false)
                .putBoolean(KEY_STOPPED, false)
                .remove(KEY_STOP_REASON)
                .remove(KEY_STOP_NOTE)
                .putInt(KEY_ATTEMPTS, 0)
                .remove(KEY_SUBMIT_PENDING_TS)
                .apply();
    }

    /** True only after a manual login with this credential succeeded. */
    public boolean isVerified() {
        return prefs.getBoolean(KEY_VERIFIED, false);
    }

    public void setVerified(boolean verified) {
        prefs.edit().putBoolean(KEY_VERIFIED, verified).apply();
    }

    /** Persisted hard stop: no auto fill/submit until explicitly cleared. */
    public boolean isStopped() {
        return prefs.getBoolean(KEY_STOPPED, false);
    }

    public String stopReasonName() {
        String r = prefs.getString(KEY_STOP_REASON, "");
        return r == null ? "" : r;
    }

    public String stopNote() {
        String n = prefs.getString(KEY_STOP_NOTE, "");
        return n == null ? "" : n;
    }

    public void setStopped(String reasonName, String note) {
        prefs.edit()
                .putBoolean(KEY_STOPPED, true)
                .putString(KEY_STOP_REASON, reasonName == null ? "" : reasonName)
                .putString(KEY_STOP_NOTE, note == null ? "" : note)
                .remove(KEY_SUBMIT_PENDING_TS)
                .apply();
    }

    public void clearStopped() {
        prefs.edit()
                .putBoolean(KEY_STOPPED, false)
                .remove(KEY_STOP_REASON)
                .remove(KEY_STOP_NOTE)
                .apply();
    }

    /** Auto submits spent on this credential (budget: 1, see CardLoginLogic). */
    public int attempts() {
        return prefs.getInt(KEY_ATTEMPTS, 0);
    }

    public void setAttempts(int attempts) {
        prefs.edit().putInt(KEY_ATTEMPTS, Math.max(0, attempts)).apply();
    }

    /**
     * Timestamp of a submit whose outcome is not yet known (set before
     * the click is injected, so an app kill mid-submit cannot cause a
     * second submit on restart), or 0 when none is pending.
     */
    public long submitPendingTs() {
        return prefs.getLong(KEY_SUBMIT_PENDING_TS, 0L);
    }

    public void setSubmitPendingTs(long ts) {
        if (ts <= 0) {
            prefs.edit().remove(KEY_SUBMIT_PENDING_TS).apply();
        } else {
            prefs.edit().putLong(KEY_SUBMIT_PENDING_TS, ts).apply();
        }
    }

    /** Login succeeded: clear stop/attempts/pending in one write. */
    public void clearFailureState() {
        prefs.edit()
                .putBoolean(KEY_STOPPED, false)
                .remove(KEY_STOP_REASON)
                .remove(KEY_STOP_NOTE)
                .putInt(KEY_ATTEMPTS, 0)
                .remove(KEY_SUBMIT_PENDING_TS)
                .apply();
    }

    /**
     * Decrypt to {account, password}, or null when unset. On key
     * invalidation / corruption the bad blob is cleared and null returned
     * with {@link #lastLoadFailed()} true so UI can prompt re-setup.
     */
    private boolean lastLoadFailed = false;

    public boolean lastLoadFailed() {
        return lastLoadFailed;
    }

    public String[] load() {
        lastLoadFailed = false;
        String blob = prefs.getString(KEY_BLOB, null);
        if (blob == null || blob.isEmpty()) return null;
        try {
            return CardLoginLogic.decodeCredentials(keyStoreBox(), blob);
        } catch (Exception e) {
            // Key invalidated (e.g. lock-screen change) or blob corrupted:
            // clear everything rather than retrying a broken credential.
            clearPrefs();
            deleteKeyQuietly();
            lastLoadFailed = true;
            return null;
        }
    }

    /** Delete ciphertext and the keystore key. */
    public void delete() {
        clearPrefs();
        deleteKeyQuietly();
    }

    private void clearPrefs() {
        prefs.edit().remove(KEY_BLOB).remove(KEY_MASKED)
                .remove(KEY_VERIFIED).remove(KEY_STOPPED)
                .remove(KEY_STOP_REASON).remove(KEY_STOP_NOTE)
                .remove(KEY_ATTEMPTS).remove(KEY_SUBMIT_PENDING_TS)
                .apply();
    }

    private void deleteKeyQuietly() {
        try {
            KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
            ks.load(null);
            if (ks.containsAlias(KEY_ALIAS)) ks.deleteEntry(KEY_ALIAS);
        } catch (Exception ignored) {
        }
    }

    private SecretKey getOrCreateKey() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        if (ks.containsAlias(KEY_ALIAS)) {
            return (SecretKey) ks.getKey(KEY_ALIAS, null);
        }
        KeyGenerator gen = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        gen.init(new KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return gen.generateKey();
    }

    /** AES/GCM box: encrypt returns IV(12) || ciphertext+tag. */
    private CardLoginLogic.CipherBox keyStoreBox() {
        return new CardLoginLogic.CipherBox() {
            @Override
            public byte[] encrypt(byte[] plain) throws Exception {
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey());
                byte[] iv = cipher.getIV();
                byte[] body = cipher.doFinal(plain);
                byte[] out = new byte[iv.length + body.length];
                System.arraycopy(iv, 0, out, 0, iv.length);
                System.arraycopy(body, 0, out, iv.length, body.length);
                return out;
            }

            @Override
            public byte[] decrypt(byte[] data) throws Exception {
                if (data == null || data.length <= GCM_IV_BYTES) {
                    throw new IllegalStateException("ciphertext too short");
                }
                byte[] iv = Arrays.copyOfRange(data, 0, GCM_IV_BYTES);
                byte[] body = Arrays.copyOfRange(data, GCM_IV_BYTES, data.length);
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(),
                        new GCMParameterSpec(GCM_TAG_BITS, iv));
                return cipher.doFinal(body);
            }
        };
    }
}
