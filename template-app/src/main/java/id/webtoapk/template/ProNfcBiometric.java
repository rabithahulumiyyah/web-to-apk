package id.webtoapk.template;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.nfc.tech.Ndef;
import android.nfc.tech.NdefFormatable;
import android.os.Build;
import android.os.CancellationSignal;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.nio.charset.StandardCharsets;
import java.security.KeyStore;
import java.util.Arrays;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Kelompok nfc_biometric (10). Biometrik memakai framework
 * android.hardware.biometrics.BiometricPrompt (API 28+); di bawah itu method
 * reject not_supported. Tidak ada dependensi androidx.biometric, jadi APK
 * tanpa kelompok ini tidak membawa library tambahan.
 */
final class ProNfcBiometric {
    private static final String KEY_ALIAS = "vexnesia_pro_secure";
    private static final String PREFS = "vexnesia_secure";

    private final ProBridge bridge;
    private final Activity act;
    private boolean nfcReading;
    private PendingNfcWrite pendingWrite;

    private static final class PendingNfcWrite {
        final NdefMessage message;
        final ProBridge.Cb cb;
        PendingNfcWrite(NdefMessage message, ProBridge.Cb cb) {
            this.message = message;
            this.cb = cb;
        }
    }

    ProNfcBiometric(ProBridge bridge) {
        this.bridge = bridge;
        this.act = bridge.act;
    }

    void destroy() {
        stopReadingInternal();
        pendingWrite = null;
    }

    boolean handle(String method, BridgeUtil.Args a, ProBridge.Cb cb) {
        switch (method) {
            case "nfcState": nfcState(cb); return true;
            case "nfcStartReading": nfcStartReading(a, cb); return true;
            case "nfcStopReading":
                stopReadingInternal();
                cb.ok(true);
                return true;
            case "nfcWriteNdef": nfcWriteNdef(a, cb); return true;
            case "nfcCancelWrite": {
                boolean had = pendingWrite != null;
                if (pendingWrite != null) {
                    pendingWrite.cb.err("cancelled", "Penulisan NFC dibatalkan.");
                    pendingWrite = null;
                }
                if (!nfcReading) stopReadingInternal();
                cb.ok(BridgeUtil.json("cancelled", had));
                return true;
            }
            case "biometricStatus": biometricStatus(cb); return true;
            case "biometricAuthenticate": biometricAuthenticate(a, cb, null, null);
                return true;
            case "secureStore": secureStore(a, cb); return true;
            case "secureLoad": secureLoad(a, cb); return true;
            case "secureDelete": secureDelete(a, cb); return true;
            default: return false;
        }
    }

    // ---- NFC ----
    private NfcAdapter adapter() {
        return NfcAdapter.getDefaultAdapter(act);
    }

    private void nfcState(ProBridge.Cb cb) {
        NfcAdapter adapter = adapter();
        cb.ok(BridgeUtil.json(
                "supported", adapter != null,
                "enabled", adapter != null && adapter.isEnabled(),
                "reading", nfcReading));
    }

    private void enableReaderMode(ProBridge.Cb cb, Runnable onReady) {
        NfcAdapter adapter = adapter();
        if (adapter == null) {
            cb.err("not_supported", "Perangkat tidak punya NFC.");
            return;
        }
        if (!adapter.isEnabled()) {
            cb.err("nfc_off", "NFC mati. Nyalakan NFC di pengaturan.");
            return;
        }
        int flags = NfcAdapter.FLAG_READER_NFC_A | NfcAdapter.FLAG_READER_NFC_B
                | NfcAdapter.FLAG_READER_NFC_F | NfcAdapter.FLAG_READER_NFC_V
                | NfcAdapter.FLAG_READER_NFC_BARCODE
                | NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS;
        adapter.enableReaderMode(act, this::onTagDiscovered, flags, null);
        nfcReading = true;
        onReady.run();
    }

    private void nfcStartReading(BridgeUtil.Args a, ProBridge.Cb cb) {
        enableReaderMode(cb, () -> cb.ok(BridgeUtil.json("reading", true)));
    }

    private void stopReadingInternal() {
        NfcAdapter adapter = adapter();
        if (adapter != null && nfcReading) {
            try { adapter.disableReaderMode(act); } catch (Exception ignored) {}
        }
        nfcReading = false;
    }

    private void onTagDiscovered(Tag tag) {
        JSONObject o = BridgeUtil.json(
                "idHex", BridgeUtil.hex(tag.getId()),
                "techList", new JSONArray(Arrays.asList(tag.getTechList())));
        Ndef ndef = Ndef.get(tag);
        if (ndef != null) {
            try {
                ndef.connect();
                NdefMessage message = ndef.getNdefMessage();
                BridgeUtil.put(o, "writable", ndef.isWritable());
                BridgeUtil.put(o, "maxSize", ndef.getMaxSize());
                if (message != null) {
                    BridgeUtil.put(o, "records", recordsJson(message));
                }
                ndef.close();
            } catch (Exception e) {
                BridgeUtil.put(o, "readError", BridgeUtil.errMessage(e));
            }
        }
        bridge.emit("nfcTag", o);

        PendingNfcWrite pending = pendingWrite;
        if (pending != null) {
            pendingWrite = null;
            bridge.io.execute(() -> {
                try {
                    writeTag(tag, pending.message);
                    pending.cb.ok(BridgeUtil.json("written", true,
                            "idHex", BridgeUtil.hex(tag.getId())));
                } catch (Exception e) {
                    pending.cb.err("nfc_write_failed", BridgeUtil.errMessage(e));
                } finally {
                    if (!nfcReading) {
                        bridge.main.post(this::stopReadingInternal);
                    }
                }
            });
        }
    }

    private JSONArray recordsJson(NdefMessage message) {
        JSONArray arr = new JSONArray();
        for (NdefRecord record : message.getRecords()) {
            JSONObject o = BridgeUtil.json(
                    "tnf", record.getTnf(),
                    "type", BridgeUtil.utf8(record.getType()),
                    "payloadHex", BridgeUtil.hex(record.getPayload()),
                    "payloadBase64", BridgeUtil.b64(record.getPayload()));
            if (record.getTnf() == NdefRecord.TNF_WELL_KNOWN
                    && Arrays.equals(record.getType(), NdefRecord.RTD_TEXT)) {
                byte[] payload = record.getPayload();
                if (payload.length > 0) {
                    int langLen = payload[0] & 0x3f;
                    boolean utf16 = (payload[0] & 0x80) != 0;
                    if (payload.length > 1 + langLen) {
                        String text = new String(payload, 1 + langLen,
                                payload.length - 1 - langLen,
                                utf16 ? StandardCharsets.UTF_16
                                        : StandardCharsets.UTF_8);
                        BridgeUtil.put(o, "text", text);
                        BridgeUtil.put(o, "kind", "text");
                    }
                }
            } else if (record.getTnf() == NdefRecord.TNF_WELL_KNOWN
                    && Arrays.equals(record.getType(), NdefRecord.RTD_URI)) {
                try {
                    BridgeUtil.put(o, "uri", record.toUri() == null ? null
                            : record.toUri().toString());
                    BridgeUtil.put(o, "kind", "uri");
                } catch (Exception ignored) {}
            }
            arr.put(o);
        }
        return arr;
    }

    private void nfcWriteNdef(BridgeUtil.Args a, ProBridge.Cb cb) {
        NdefRecord record;
        String uri = a.s("uri", null);
        String text = a.s("text", 0, null);
        String mime = a.s("mime", null);
        String base64 = a.s("base64", null);
        try {
            if (uri != null) {
                record = NdefRecord.createUri(uri);
            } else if (mime != null && base64 != null) {
                record = NdefRecord.createMime(mime, BridgeUtil.unb64(base64));
            } else if (text != null) {
                record = NdefRecord.createTextRecord(
                        a.s("language", "id"), text);
            } else {
                cb.err("invalid_arguments",
                        "Berikan text, uri, atau mime+base64 untuk ditulis ke tag NFC.");
                return;
            }
        } catch (Exception e) {
            cb.err("invalid_arguments", BridgeUtil.errMessage(e));
            return;
        }
        if (pendingWrite != null) {
            pendingWrite.cb.err("cancelled", "Digantikan permintaan tulis baru.");
        }
        pendingWrite = new PendingNfcWrite(new NdefMessage(record), cb);
        if (!nfcReading) {
            enableReaderMode(cb, () -> bridge.emit("nfcTag",
                    BridgeUtil.json("waitingForTag", true)));
        } else {
            bridge.emit("nfcTag", BridgeUtil.json("waitingForTag", true));
        }
        long timeout = Math.max(5000, Math.min(120000, a.l("timeoutMs", 60000)));
        bridge.main.postDelayed(() -> {
            if (pendingWrite != null && pendingWrite.cb == cb) {
                pendingWrite = null;
                cb.err("nfc_timeout", "Tag NFC tidak ditempel dalam batas waktu.");
            }
        }, timeout);
    }

    private void writeTag(Tag tag, NdefMessage message) throws Exception {
        Ndef ndef = Ndef.get(tag);
        if (ndef != null) {
            ndef.connect();
            try {
                if (!ndef.isWritable()) {
                    throw new IllegalStateException("Tag NFC tidak bisa ditulis");
                }
                if (message.toByteArray().length > ndef.getMaxSize()) {
                    throw new IllegalStateException("Data melebihi kapasitas tag NFC");
                }
                ndef.writeNdefMessage(message);
            } finally {
                ndef.close();
            }
            return;
        }
        NdefFormatable formatable = NdefFormatable.get(tag);
        if (formatable != null) {
            formatable.connect();
            try {
                formatable.format(message);
            } finally {
                formatable.close();
            }
            return;
        }
        throw new IllegalStateException("Tag tidak mendukung NDEF");
    }

    // ---- Biometrik ----
    private void biometricStatus(ProBridge.Cb cb) {
        if (Build.VERSION.SDK_INT < 28) {
            cb.ok(BridgeUtil.json(
                    "supported", false,
                    "available", false,
                    "status", "not_supported",
                    "message", "Biometrik butuh Android 9 (API 28) ke atas."));
            return;
        }
        BiometricManager manager = (BiometricManager)
                act.getSystemService(Context.BIOMETRIC_SERVICE);
        if (manager == null) {
            cb.ok(BridgeUtil.json("supported", false, "available", false,
                    "status", "no_hardware"));
            return;
        }
        int result = Build.VERSION.SDK_INT >= 30
                ? manager.canAuthenticate(
                        BiometricManager.Authenticators.BIOMETRIC_WEAK
                                | BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                : manager.canAuthenticate();
        String status;
        switch (result) {
            case BiometricManager.BIOMETRIC_SUCCESS: status = "available"; break;
            case BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE:
                status = "no_hardware"; break;
            case BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE:
                status = "hardware_unavailable"; break;
            case BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED:
                status = "none_enrolled"; break;
            case BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED:
                status = "security_update_required"; break;
            default: status = "unknown"; break;
        }
        cb.ok(BridgeUtil.json(
                "supported", result != BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE,
                "available", result == BiometricManager.BIOMETRIC_SUCCESS,
                "status", status,
                "code", result));
    }

    /**
     * Autentikasi biometrik framework. Bila cryptoObject tidak null, hasil
     * sukses meneruskan CryptoObject hasil autentikasi ke onCryptoSuccess
     * (dipakai secureStore/secureLoad yang terikat biometrik).
     */
    private void biometricAuthenticate(BridgeUtil.Args a, ProBridge.Cb cb,
            BiometricPrompt.CryptoObject cryptoObject,
            java.util.function.Consumer<BiometricPrompt.CryptoObject> onCryptoSuccess) {
        if (Build.VERSION.SDK_INT < 28) {
            cb.err("not_supported",
                    "Biometrik butuh Android 9 (API 28) ke atas.");
            return;
        }
        boolean allowDeviceCredential = a.b("allowDeviceCredential", false)
                && cryptoObject == null;
        BiometricPrompt.Builder builder = new BiometricPrompt.Builder(act)
                .setTitle(a.s("title", "Verifikasi Biometrik"))
                .setSubtitle(a.s("subtitle", null))
                .setDescription(a.s("description",
                        a.s("reason", "Gunakan sidik jari atau wajah untuk melanjutkan")));
        if (Build.VERSION.SDK_INT >= 30) {
            int authenticators = BiometricManager.Authenticators.BIOMETRIC_WEAK;
            if (allowDeviceCredential) {
                authenticators |= BiometricManager.Authenticators.DEVICE_CREDENTIAL;
            }
            builder.setAllowedAuthenticators(authenticators);
        } else if (allowDeviceCredential) {
            builder.setDeviceCredentialAllowed(true);
        }
        if (!allowDeviceCredential) {
            builder.setNegativeButton(a.s("negativeButtonText", "Batal"),
                    act.getMainExecutor(),
                    (dialog, which) -> cb.err("cancelled",
                            "Autentikasi biometrik dibatalkan."));
        }
        BiometricPrompt prompt = builder.build();
        CancellationSignal cancellation = new CancellationSignal();
        BiometricPrompt.AuthenticationCallback callback =
                new BiometricPrompt.AuthenticationCallback() {
                    @Override public void onAuthenticationSucceeded(
                            BiometricPrompt.AuthenticationResult result) {
                        if (onCryptoSuccess != null) {
                            onCryptoSuccess.accept(result.getCryptoObject());
                        } else {
                            cb.ok(BridgeUtil.json("authenticated", true));
                        }
                    }
                    @Override public void onAuthenticationError(int errorCode,
                            CharSequence errString) {
                        cb.err(errorCode
                                        == BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED
                                        || errorCode == 13 // tombol negatif
                                        ? "cancelled" : "biometric_failed",
                                errString == null ? "Autentikasi gagal"
                                        : errString.toString());
                    }
                    @Override public void onAuthenticationFailed() {
                        bridge.emit("biometric", BridgeUtil.json(
                                "state", "failed_attempt"));
                    }
                };
        if (cryptoObject != null) {
            prompt.authenticate(cryptoObject, cancellation,
                    act.getMainExecutor(), callback);
        } else {
            prompt.authenticate(cancellation, act.getMainExecutor(), callback);
        }
    }

    // ---- Penyimpanan aman (AndroidKeyStore AES-GCM) ----
    private SecretKey secretKey(String alias, boolean requireBiometric)
            throws Exception {
        KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
        keyStore.load(null);
        if (keyStore.containsAlias(alias)) {
            return (SecretKey) keyStore.getKey(alias, null);
        }
        KeyGenerator generator = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        KeyGenParameterSpec.Builder spec = new KeyGenParameterSpec.Builder(alias,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256);
        if (requireBiometric) {
            spec.setUserAuthenticationRequired(true);
            if (Build.VERSION.SDK_INT >= 30) {
                spec.setUserAuthenticationParameters(0,
                        KeyProperties.AUTH_BIOMETRIC_STRONG);
            } else {
                spec.setUserAuthenticationValidityDurationSeconds(-1);
            }
            spec.setInvalidatedByBiometricEnrollment(true);
        }
        generator.init(spec.build());
        return generator.generateKey();
    }

    private String aliasFor(String key, boolean requireBiometric) {
        return requireBiometric ? KEY_ALIAS + "_bio_" + key.hashCode() : KEY_ALIAS;
    }

    private void secureStore(BridgeUtil.Args a, ProBridge.Cb cb) {
        String key = a.s("key", 0, null);
        String value = a.s("value", 1, null);
        if (key == null || value == null) {
            cb.err("invalid_arguments", "key dan value wajib diisi.");
            return;
        }
        boolean requireBiometric = a.b("requireBiometric", false);
        if (requireBiometric && Build.VERSION.SDK_INT < 28) {
            cb.err("not_supported",
                    "Penyimpanan terikat biometrik butuh Android 9 ke atas.");
            return;
        }
        bridge.io.execute(() -> {
            try {
                SecretKey secret = secretKey(aliasFor(key, requireBiometric),
                        requireBiometric);
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.ENCRYPT_MODE, secret);
                if (requireBiometric) {
                    bridge.main.post(() -> biometricAuthenticate(a, cb,
                            new BiometricPrompt.CryptoObject(cipher),
                            crypto -> bridge.io.execute(() -> {
                                try {
                                    storeEncrypted(key,
                                            crypto.getCipher(), value, true);
                                    cb.ok(BridgeUtil.json("stored", true,
                                            "key", key, "requireBiometric", true));
                                } catch (Exception e) {
                                    cb.err("secure_store_failed",
                                            BridgeUtil.errMessage(e));
                                }
                            })));
                } else {
                    storeEncrypted(key, cipher, value, false);
                    cb.ok(BridgeUtil.json("stored", true, "key", key,
                            "requireBiometric", false));
                }
            } catch (Exception e) {
                cb.err("secure_store_failed", BridgeUtil.errMessage(e));
            }
        });
    }

    private void storeEncrypted(String key, Cipher cipher, String value,
                                boolean requireBiometric) throws Exception {
        byte[] iv = cipher.getIV();
        byte[] encrypted = cipher.doFinal(value.getBytes(StandardCharsets.UTF_8));
        JSONObject stored = BridgeUtil.json(
                "iv", Base64.encodeToString(iv, Base64.NO_WRAP),
                "data", Base64.encodeToString(encrypted, Base64.NO_WRAP),
                "requireBiometric", requireBiometric);
        act.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(key, stored.toString()).apply();
    }

    private void secureLoad(BridgeUtil.Args a, ProBridge.Cb cb) {
        String key = a.s("key", 0, null);
        if (key == null) {
            cb.err("invalid_arguments", "key wajib diisi.");
            return;
        }
        SharedPreferences prefs = act.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String raw = prefs.getString(key, null);
        if (raw == null) {
            cb.ok(null);
            return;
        }
        bridge.io.execute(() -> {
            try {
                JSONObject stored = new JSONObject(raw);
                boolean requireBiometric = stored.optBoolean("requireBiometric");
                byte[] iv = Base64.decode(stored.optString("iv"), Base64.DEFAULT);
                byte[] data = Base64.decode(stored.optString("data"), Base64.DEFAULT);
                SecretKey secret = secretKey(aliasFor(key, requireBiometric),
                        requireBiometric);
                Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                cipher.init(Cipher.DECRYPT_MODE, secret, new GCMParameterSpec(128, iv));
                if (requireBiometric) {
                    if (Build.VERSION.SDK_INT < 28) {
                        cb.err("not_supported",
                                "Penyimpanan terikat biometrik butuh Android 9 ke atas.");
                        return;
                    }
                    bridge.main.post(() -> biometricAuthenticate(a, cb,
                            new BiometricPrompt.CryptoObject(cipher),
                            crypto -> bridge.io.execute(() -> {
                                try {
                                    byte[] plain = crypto.getCipher().doFinal(data);
                                    cb.ok(new String(plain, StandardCharsets.UTF_8));
                                } catch (Exception e) {
                                    cb.err("secure_load_failed",
                                            BridgeUtil.errMessage(e));
                                }
                            })));
                } else {
                    byte[] plain = cipher.doFinal(data);
                    cb.ok(new String(plain, StandardCharsets.UTF_8));
                }
            } catch (Exception e) {
                cb.err("secure_load_failed", BridgeUtil.errMessage(e));
            }
        });
    }

    private void secureDelete(BridgeUtil.Args a, ProBridge.Cb cb) {
        String key = a.s("key", 0, null);
        if (key == null) {
            cb.err("invalid_arguments", "key wajib diisi.");
            return;
        }
        SharedPreferences prefs = act.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        boolean existed = prefs.contains(key);
        prefs.edit().remove(key).apply();
        // Kunci terikat biometrik per-key ikut dihapus.
        try {
            KeyStore keyStore = KeyStore.getInstance("AndroidKeyStore");
            keyStore.load(null);
            String alias = aliasFor(key, true);
            if (keyStore.containsAlias(alias)) keyStore.deleteEntry(alias);
        } catch (Exception ignored) {}
        cb.ok(BridgeUtil.json("deleted", existed, "key", key));
    }
}
