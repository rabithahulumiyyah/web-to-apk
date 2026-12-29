package id.webtoapk.template;

import android.util.Base64;
import android.webkit.MimeTypeMap;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Helper JSON/argumen/IO bersama untuk bridge Fitur Pro. */
final class BridgeUtil {
    private BridgeUtil() {}

    /**
     * Argumen dari JavaScript. Dua gaya diterima untuk semua method:
     * objek bernama  AndroidAPI.showToast({text:"Halo"})
     * posisional     AndroidAPI.showToast("Halo")
     * Akses s(key, pos, def): bila argumen pertama objek, ambil field key;
     * bila tidak, ambil argumen posisional ke-pos.
     */
    static final class Args {
        final JSONArray raw;
        final JSONObject obj; // argumen pertama bila objek, selain itu null

        Args(JSONArray raw) {
            this.raw = raw == null ? new JSONArray() : raw;
            JSONObject o = this.raw.optJSONObject(0);
            this.obj = o;
        }

        boolean has(String key) {
            return obj != null && obj.has(key) && !obj.isNull(key);
        }

        String s(String key, int pos, String def) {
            if (obj != null && obj.has(key) && !obj.isNull(key)) {
                Object v = obj.opt(key);
                return v == null ? def : String.valueOf(v);
            }
            if (obj == null && pos >= 0 && pos < raw.length() && !raw.isNull(pos)) {
                Object v = raw.opt(pos);
                if (v instanceof JSONObject || v instanceof JSONArray) return def;
                return String.valueOf(v);
            }
            return def;
        }

        String s(String key, String def) { return s(key, -1, def); }

        long l(String key, int pos, long def) {
            try {
                if (obj != null && obj.has(key) && !obj.isNull(key)) return obj.optLong(key, def);
                if (obj == null && pos >= 0 && pos < raw.length() && !raw.isNull(pos)) {
                    return raw.optLong(pos, def);
                }
            } catch (Exception ignored) {}
            return def;
        }

        long l(String key, long def) { return l(key, -1, def); }

        int i(String key, int pos, int def) {
            long v = l(key, pos, def);
            if (v > Integer.MAX_VALUE) return Integer.MAX_VALUE;
            if (v < Integer.MIN_VALUE) return Integer.MIN_VALUE;
            return (int) v;
        }

        int i(String key, int def) { return i(key, -1, def); }

        double d(String key, int pos, double def) {
            try {
                if (obj != null && obj.has(key) && !obj.isNull(key)) return obj.optDouble(key, def);
                if (obj == null && pos >= 0 && pos < raw.length() && !raw.isNull(pos)) {
                    return raw.optDouble(pos, def);
                }
            } catch (Exception ignored) {}
            return def;
        }

        double d(String key, double def) { return d(key, -1, def); }

        boolean b(String key, int pos, boolean def) {
            if (obj != null && obj.has(key) && !obj.isNull(key)) return obj.optBoolean(key, def);
            if (obj == null && pos >= 0 && pos < raw.length() && !raw.isNull(pos)) {
                return raw.optBoolean(pos, def);
            }
            return def;
        }

        boolean b(String key, boolean def) { return b(key, -1, def); }

        JSONArray arr(String key, int pos) {
            if (obj != null && obj.optJSONArray(key) != null) return obj.optJSONArray(key);
            if (obj == null && pos >= 0) return raw.optJSONArray(pos);
            return null;
        }

        JSONObject object(String key, int pos) {
            if (obj != null && obj.optJSONObject(key) != null) return obj.optJSONObject(key);
            if (obj == null && pos >= 0) return raw.optJSONObject(pos);
            return null;
        }
    }

    static JSONObject json(Object... kv) {
        JSONObject o = new JSONObject();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            try {
                o.put(String.valueOf(kv[i]), kv[i + 1] == null ? JSONObject.NULL : kv[i + 1]);
            } catch (JSONException ignored) {}
        }
        return o;
    }

    static void put(JSONObject o, String key, Object value) {
        try {
            o.put(key, value == null ? JSONObject.NULL : value);
        } catch (JSONException ignored) {}
    }

    static String b64(byte[] data) {
        return Base64.encodeToString(data, Base64.NO_WRAP);
    }

    static byte[] unb64(String s) {
        if (s == null) return new byte[0];
        String v = s.trim();
        int comma = v.indexOf(',');
        if (v.startsWith("data:") && comma >= 0) v = v.substring(comma + 1);
        return Base64.decode(v, Base64.DEFAULT);
    }

    static byte[] readAll(InputStream in, long maxBytes) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        long total = 0;
        int n;
        while ((n = in.read(buf)) > 0) {
            total += n;
            if (maxBytes > 0 && total > maxBytes) {
                throw new IOException("file_too_large");
            }
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    static byte[] readFile(File f, long maxBytes) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            return readAll(in, maxBytes);
        }
    }

    static void writeFile(File f, byte[] data) throws IOException {
        File parent = f.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("cannot_create_directory");
        }
        try (OutputStream out = new FileOutputStream(f)) {
            out.write(data);
        }
    }

    static String sanitizeFileName(String name, String def) {
        String n = name == null ? "" : name.trim();
        n = n.replaceAll("[\\\\/:*?\"<>|\\x00-\\x1f]", "_");
        while (n.startsWith(".")) n = n.substring(1);
        if (n.isEmpty()) n = def;
        if (n.length() > 120) n = n.substring(0, 120);
        return n;
    }

    static String mimeOf(String name, String def) {
        if (name != null) {
            int dot = name.lastIndexOf('.');
            if (dot > 0 && dot < name.length() - 1) {
                String ext = name.substring(dot + 1).toLowerCase();
                String mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
                if (mime != null) return mime;
            }
        }
        return def == null ? "application/octet-stream" : def;
    }

    static String extOf(String mime, String def) {
        if (mime != null) {
            String ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime);
            if (ext != null && !ext.isEmpty()) return ext;
        }
        return def;
    }

    static String hex(byte[] data) {
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data) sb.append(String.format("%02x", b & 0xff));
        return sb.toString();
    }

    static byte[] unhex(String s) {
        if (s == null) return new byte[0];
        String v = s.replaceAll("[^0-9a-fA-F]", "");
        if (v.length() % 2 == 1) v = "0" + v;
        byte[] out = new byte[v.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(v.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    static String utf8(byte[] data) {
        return new String(data, StandardCharsets.UTF_8);
    }

    static byte[] utf8(String s) {
        return (s == null ? "" : s).getBytes(StandardCharsets.UTF_8);
    }

    static String errMessage(Throwable t) {
        String m = t == null ? null : t.getMessage();
        if (m == null || m.isEmpty()) {
            m = t == null ? "unknown_error" : t.getClass().getSimpleName();
        }
        return m;
    }
}
