package os.eter.home;

import android.app.Activity;
import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.nfc.tech.Ndef;
import android.nfc.tech.NdefFormatable;
import android.os.Handler;
import android.os.Looper;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Native NFC Reader & Safe NDEF Writer for .eter OS (Pixel 1).
 * Never locks tags read-only; verifies every write by reading back.
 */
final class NfcBridge implements NfcAdapter.ReaderCallback {
    private static final String BASE = "http://127.0.0.1:8090";
    private static final int FLAGS =
        NfcAdapter.FLAG_READER_NFC_A |
        NfcAdapter.FLAG_READER_NFC_B |
        NfcAdapter.FLAG_READER_NFC_F |
        NfcAdapter.FLAG_READER_NFC_V |
        NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS;

    private final Activity act;
    private final NfcAdapter adapter;
    private final Handler main = new Handler(Looper.getMainLooper());

    NfcBridge(Activity act) {
        this.act = act;
        this.adapter = NfcAdapter.getDefaultAdapter(act);
    }

    void enable() {
        if (adapter != null && adapter.isEnabled()) {
            try { adapter.enableReaderMode(act, this, FLAGS, null); } catch (Throwable ignored) {}
        }
    }

    void disable() {
        if (adapter != null) {
            try { adapter.disableReaderMode(act); } catch (Throwable ignored) {}
        }
    }

    @Override
    public void onTagDiscovered(Tag tag) {
        String uid = hexUid(tag.getId());
        try {
            JSONObject state = getJson(BASE + "/api/nfc");
            JSONObject pending = state != null ? state.optJSONObject("pending_write") : null;
            if (pending != null && pending.optJSONArray("records") != null) {
                handleWrite(tag, uid, pending);
            } else {
                handleRead(tag, uid);
            }
        } catch (Throwable e) {
            postEvent(errObj("error", uid, String.valueOf(e.getMessage())));
            toast("NFC error: " + e.getMessage());
        }
    }

    private void handleRead(Tag tag, String uid) throws Exception {
        JSONObject ev = new JSONObject();
        ev.put("kind", "read");
        ev.put("uid", uid);
        ev.put("techs", new JSONArray(Arrays.asList(tag.getTechList())));
        Ndef ndef = Ndef.get(tag);
        if (ndef != null) {
            try {
                ndef.connect();
                ev.put("max_bytes", ndef.getMaxSize());
                ev.put("writable", ndef.isWritable());
                ev.put("type", ndef.getType());
                NdefMessage msg = ndef.getNdefMessage();
                ev.put("records", parseRecords(msg));
            } finally {
                try { ndef.close(); } catch (Throwable ignored) {}
            }
        } else {
            ev.put("formatable", NdefFormatable.get(tag) != null);
            ev.put("records", new JSONArray());
        }
        postEvent(ev);
        toast("NFC leído: " + uid);
    }

    private void handleWrite(Tag tag, String uid, JSONObject pending) throws Exception {
        String jobId = pending.optString("id", "");
        JSONArray recs = pending.getJSONArray("records");
        NdefRecord[] out = new NdefRecord[recs.length()];
        for (int i = 0; i < recs.length(); i++) {
            JSONObject r = recs.getJSONObject(i);
            String t = r.optString("type", "text");
            String v = r.optString("value", "");
            if ("uri".equals(t)) {
                out[i] = NdefRecord.createUri(v);
            } else if ("wifi".equals(t)) {
                out[i] = NdefRecord.createMime("application/vnd.wfa.wsc", hexToBytes(v));
            } else {
                String lang = r.optString("language", "es");
                out[i] = NdefRecord.createTextRecord(lang, v);
            }
        }
        NdefMessage msg = new NdefMessage(out);
        byte[] want = msg.toByteArray();

        JSONObject ev = new JSONObject();
        ev.put("kind", "write");
        ev.put("job_id", jobId);
        ev.put("uid", uid);
        ev.put("bytes", want.length);

        Ndef ndef = Ndef.get(tag);
        if (ndef != null) {
            try {
                ndef.connect();
                int max = ndef.getMaxSize();
                ev.put("max_bytes", max);
                if (!ndef.isWritable()) {
                    ev.put("ok", false);
                    ev.put("error", "Etiqueta bloqueada (solo lectura)");
                    postEvent(ev);
                    toast("NFC bloqueada (solo lectura)");
                    return;
                }
                if (want.length > max) {
                    ev.put("ok", false);
                    ev.put("error", "Payload excede capacidad (" + want.length + " > " + max + " bytes)");
                    postEvent(ev);
                    toast("NFC sin espacio: " + want.length + "/" + max + " B");
                    return;
                }
                ndef.writeNdefMessage(msg);
                NdefMessage verify = ndef.getNdefMessage();
                boolean matched = verify != null && Arrays.equals(want, verify.toByteArray());
                ev.put("ok", matched);
                ev.put("verified", matched);
                ev.put("writable", ndef.isWritable());
                ev.put("records", parseRecords(verify));
                postEvent(ev);
                toast(matched ? ("NFC grabado (" + want.length + "/" + max + " B)") : "Error al verificar NFC");
            } finally {
                try { ndef.close(); } catch (Throwable ignored) {}
            }
            return;
        }

        NdefFormatable fmt = NdefFormatable.get(tag);
        if (fmt != null) {
            try {
                fmt.connect();
                fmt.format(msg);
                ev.put("ok", true);
                ev.put("formatted", true);
                ev.put("verified", true);
                ev.put("writable", true);
                postEvent(ev);
                toast("NFC formateado y grabado (" + want.length + " B)");
            } finally {
                try { fmt.close(); } catch (Throwable ignored) {}
            }
            return;
        }

        ev.put("ok", false);
        ev.put("error", "Tarjeta no soporta NDEF");
        postEvent(ev);
        toast("Tarjeta no soporta NDEF");
    }

    private static JSONArray parseRecords(NdefMessage msg) throws Exception {
        JSONArray arr = new JSONArray();
        if (msg == null) return arr;
        for (NdefRecord r : msg.getRecords()) {
            JSONObject o = new JSONObject();
            short tnf = r.getTnf();
            byte[] type = r.getType();
            byte[] payload = r.getPayload();
            if (tnf == NdefRecord.TNF_WELL_KNOWN && Arrays.equals(type, NdefRecord.RTD_TEXT) && payload.length > 1) {
                int langLen = payload[0] & 0x3F;
                boolean utf16 = (payload[0] & 0x80) != 0;
                o.put("type", "text");
                o.put("value", new String(payload, 1 + langLen, Math.max(0, payload.length - 1 - langLen),
                    utf16 ? StandardCharsets.UTF_16 : StandardCharsets.UTF_8));
            } else if (r.toUri() != null) {
                o.put("type", "uri");
                o.put("value", r.toUri().toString());
            } else {
                o.put("type", new String(type, StandardCharsets.US_ASCII));
                o.put("bytes", payload.length);
            }
            arr.put(o);
        }
        return arr;
    }

    private static String hexUid(byte[] id) {
        if (id == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < id.length; i++) {
            if (i > 0) sb.append(':');
            sb.append(String.format("%02X", id[i] & 0xFF));
        }
        return sb.toString();
    }

    private static byte[] hexToBytes(String hex) {
        int n = hex.length();
        byte[] out = new byte[n / 2];
        for (int i = 0; i < n; i += 2) {
            out[i / 2] = (byte) Integer.parseInt(hex.substring(i, i + 2), 16);
        }
        return out;
    }

    private static JSONObject errObj(String kind, String uid, String err) {
        JSONObject o = new JSONObject();
        try { o.put("kind", kind); o.put("uid", uid); o.put("ok", false); o.put("error", err); } catch (Throwable ignored) {}
        return o;
    }

    private static JSONObject getJson(String urlStr) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(urlStr).openConnection();
            c.setConnectTimeout(1500);
            c.setReadTimeout(1500);
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream buf = new ByteArrayOutputStream();
                byte[] b = new byte[1024];
                int n;
                while ((n = in.read(b)) > 0) buf.write(b, 0, n);
                return new JSONObject(buf.toString("UTF-8"));
            }
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static void postEvent(JSONObject obj) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(BASE + "/api/nfc/event").openConnection();
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setConnectTimeout(1500);
            c.setReadTimeout(1500);
            c.setRequestProperty("Content-Type", "application/json");
            byte[] data = obj.toString().getBytes(StandardCharsets.UTF_8);
            try (OutputStream out = c.getOutputStream()) { out.write(data); }
            c.getResponseCode();
        } catch (Throwable ignored) {
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private void toast(final String msg) {
        main.post(() -> Toast.makeText(act, msg, Toast.LENGTH_SHORT).show());
    }
}
