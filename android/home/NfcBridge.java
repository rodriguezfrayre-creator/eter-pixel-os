package os.eter.home;

import android.nfc.NdefMessage;
import android.nfc.NdefRecord;
import android.nfc.NfcAdapter;
import android.nfc.Tag;
import android.nfc.tech.MifareUltralight;
import android.nfc.tech.Ndef;
import android.nfc.tech.NdefFormatable;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/**
 * Lector y grabador NDEF del launcher. Nunca bloquea una tarjeta.
 * El servidor local decide de forma atómica si un toque lee, graba o se rechaza.
 */
final class NfcBridge implements NfcAdapter.ReaderCallback {
    private static final String BASE = "http://127.0.0.1:8090/api/nfc/";
    private static final int FLAGS =
        NfcAdapter.FLAG_READER_NFC_A |
        NfcAdapter.FLAG_READER_NFC_B |
        NfcAdapter.FLAG_READER_NFC_F |
        NfcAdapter.FLAG_READER_NFC_V |
        NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS;

    private final NotebookActivity act;
    private final NfcAdapter adapter;
    private final NfcSeal seal;
    private volatile Thread watcher;
    private volatile HttpURLConnection waiting;

    NfcBridge(NotebookActivity act) {
        this.act = act;
        adapter = NfcAdapter.getDefaultAdapter(act);
        seal = new NfcSeal(act, this::cancel);
    }

    void enable() {
        if (adapter == null) return;
        if (adapter.isEnabled()) {
            try { adapter.enableReaderMode(act, this, FLAGS, null); } catch (RuntimeException ignored) {}
        }
        seal.resume();
        Thread next = new Thread(this::watch, "eter-nfc-watch");
        watcher = next;
        next.start();
    }

    void disable() {
        if (adapter == null) return;
        try { adapter.disableReaderMode(act); } catch (RuntimeException ignored) {}
        Thread old = watcher;
        watcher = null;
        HttpURLConnection open = waiting;
        if (old != null) old.interrupt();
        // Cerrar el socket puede bloquear. Nunca en el hilo de la interfaz.
        if (open != null) new Thread(open::disconnect).start();
        seal.pause();
    }

    /** Espera abierta contra loopback: muestra la orden preparada en el PC sin sondear. */
    private void watch() {
        String boot = "", mark = "";
        long seq = 0;
        while (watcher == Thread.currentThread()) {
            JSONObject state = call("wait", json("boot", boot, "since", seq, "job", mark), 30000);
            if (watcher != Thread.currentThread()) return;
            if (state == null || state.has("error")) {
                seal.pending(null, false);
                try { Thread.sleep(4000); } catch (InterruptedException stop) { return; }
                continue;
            }
            boot = state.optString("boot");
            seq = state.optLong("seq");
            mark = state.optString("mark");
            seal.pending(state.optJSONObject("job"), state.optBoolean("station"));
        }
    }

    private void cancel(String id) {
        new Thread(() -> {
            JSONObject reply = call("cancel", json("id", id), 3000);
            if (reply == null || reply.has("error"))
                seal.show(NfcSeal.WARN, "No se canceló", reply == null ? "Servicio sin respuesta" : reply.optString("error"), null);
        }).start();
    }

    @Override
    public void onTagDiscovered(Tag tag) {
        String uid = hex(tag.getId(), ":");
        JSONObject plan = call("claim", json("uid", uid), 2000);
        if (plan == null || plan.has("error")) {
            // Sin respuesta no se sabe si hay una escritura preparada: no tocar la tarjeta.
            seal.show(NfcSeal.WARN, "Sin servicio", "La tarjeta no se ha leído", null);
            return;
        }
        switch (plan.optString("action")) {
            case "read": read(tag, uid); break;
            case "write": write(tag, uid, plan.optJSONObject("job")); break;
            case "refuse":
                seal.show(NfcSeal.WARN, "Es otra tarjeta", "Se esperaba " + plan.optString("expected") + ". No se ha escrito nada.", null);
                break;
            default: break;
        }
    }

    private void read(Tag tag, String uid) {
        JSONObject ev = json("kind", "read", "uid", uid);
        Ndef ndef = Ndef.get(tag);
        try {
            if (ndef != null) {
                ndef.connect();
                put(ev, "max_bytes", ndef.getMaxSize(), "writable", ndef.isWritable(), "type", ndef.getType());
                describe(ev, ndef.getNdefMessage());
            } else {
                put(ev, "formatable", NdefFormatable.get(tag) != null, "records", new JSONArray());
            }
        } catch (Exception lost) {
            put(ev, "kind", "error", "error", "La tarjeta se retiró antes de terminar");
        } finally {
            close(ndef);
        }
        JSONObject reply = call("event", ev, 2000);
        JSONObject card = reply == null ? null : reply.optJSONObject("card");
        if ("error".equals(ev.optString("kind"))) {
            seal.show(NfcSeal.WARN, "Mantenla un momento", ev.optString("error"), card);
        } else if (reply == null || !reply.optBoolean("ok")) {
            seal.show(NfcSeal.WARN, "Sin servicio", "La lectura no se ha registrado", card);
        } else {
            boolean pc = reply.optBoolean("pc");
            seal.show(pc ? NfcSeal.OK : NfcSeal.WARN, card == null ? "Tarjeta nueva" : card.optString("label"),
                !pc ? "El PC no está conectado" : card == null ? "Asígnala desde el PC" : "Enviada al PC", card);
        }
    }

    private void write(Tag tag, String uid, JSONObject job) {
        JSONObject ev = json("kind", "write", "uid", uid, "job_id", job.optString("id"), "ok", false);
        JSONObject card = json("label", job.optString("label"), "number", job.optInt("number"));
        Ndef ndef = Ndef.get(tag);
        NdefFormatable blank = ndef == null ? NdefFormatable.get(tag) : null;
        try {
            NdefMessage msg = message(job.getJSONArray("records"));
            byte[] want = msg.toByteArray();
            put(ev, "bytes", want.length);
            if (ndef != null) {
                ndef.connect();
                put(ev, "max_bytes", ndef.getMaxSize(), "writable", ndef.isWritable());
                NdefMessage before = ndef.getNdefMessage();
                if (before != null) put(ev, "before", hex(before.toByteArray(), ""));
                if (!ndef.isWritable()) {
                    put(ev, "error", "La tarjeta es de solo lectura");
                } else if (want.length > ndef.getMaxSize()) {
                    put(ev, "error", "No cabe: " + want.length + " de " + ndef.getMaxSize() + " B");
                } else {
                    ndef.writeNdefMessage(msg);
                    NdefMessage now = ndef.getNdefMessage();
                    boolean same = now != null && Arrays.equals(want, now.toByteArray());
                    put(ev, "ok", same, "verified", same);
                    if (same) describe(ev, now); else put(ev, "error", "El contenido releído no coincide");
                }
            } else if (blank != null) {
                blank.connect();
                blank.format(msg);
                close(blank);
                // Android no ofrece Ndef hasta el siguiente toque. Releer las páginas en crudo.
                byte[] raw = pages(tag, want.length);
                boolean same = raw != null && Arrays.equals(want, raw);
                put(ev, "ok", raw == null || same, "verified", same, "formatted", true);
                if (raw == null || same) describe(ev, msg); else put(ev, "error", "El contenido releído no coincide");
            } else {
                put(ev, "error", "La tarjeta no admite NDEF");
            }
        } catch (IOException lost) {
            put(ev, "retry", true, "error", "Se retiró antes de terminar. Vuelve a acercarla.");
        } catch (Exception bad) {
            put(ev, "error", "El contenido no es válido");
        } finally {
            close(ndef);
            close(blank);
        }
        JSONObject reply = call("event", ev, 2000);
        boolean sent = reply != null && reply.optBoolean("ok");
        if (ev.optBoolean("ok")) {
            String detail = ev.optBoolean("verified") ? "Grabada y verificada" : "Grabada. Tócala otra vez para comprobarla";
            seal.show(sent ? NfcSeal.OK : NfcSeal.WARN, job.optString("label"), sent ? detail : detail + ". El PC no lo sabe", card);
        } else seal.show(NfcSeal.WARN, "No se grabó", ev.optString("error"), card);
    }

    private static NdefMessage message(JSONArray items) throws Exception {
        NdefRecord[] out = new NdefRecord[items.length()];
        for (int i = 0; i < out.length; i++) {
            JSONObject r = items.getJSONObject(i);
            String value = r.getString("value");
            switch (r.getString("type")) {
                case "raw": return new NdefMessage(bytes(value));
                case "uri": out[i] = NdefRecord.createUri(value); break;
                case "wifi": out[i] = NdefRecord.createMime("application/vnd.wfa.wsc", bytes(value)); break;
                default: out[i] = NdefRecord.createTextRecord(r.optString("language", "es"), value);
            }
        }
        return new NdefMessage(out);
    }

    /** Mensaje NDEF leído de la memoria tipo 2, a partir de la página 4. */
    private static byte[] pages(Tag tag, int length) {
        MifareUltralight mu = MifareUltralight.get(tag);
        if (mu == null) return null;
        try {
            mu.connect();
            ByteArrayOutputStream mem = new ByteArrayOutputStream();
            for (int page = 4; mem.size() < length + 24; page += 4) mem.write(mu.readPages(page));
            byte[] m = mem.toByteArray();
            for (int i = 0; i + 4 < m.length; ) {
                int type = m[i++] & 0xff;
                if (type == 0) continue;
                if (type == 0xfe) return new byte[0];
                int size = m[i++] & 0xff;
                if (size == 0xff) { size = (m[i] & 0xff) << 8 | m[i + 1] & 0xff; i += 2; }
                if (type == 3) return i + size <= m.length ? Arrays.copyOfRange(m, i, i + size) : new byte[0];
                i += size;
            }
            return new byte[0];
        } catch (IOException | RuntimeException unread) {
            return null;
        } finally {
            close(mu);
        }
    }

    private static void describe(JSONObject ev, NdefMessage msg) {
        JSONArray arr = new JSONArray();
        if (msg != null) {
            put(ev, "raw", hex(msg.toByteArray(), ""));
            for (NdefRecord r : msg.getRecords()) {
                byte[] type = r.getType(), load = r.getPayload();
                if (r.getTnf() == NdefRecord.TNF_WELL_KNOWN && Arrays.equals(type, NdefRecord.RTD_TEXT) && load.length > 1) {
                    int from = Math.min(load.length, 1 + (load[0] & 0x3f));
                    arr.put(json("type", "text", "value", new String(load, from, load.length - from,
                        (load[0] & 0x80) != 0 ? StandardCharsets.UTF_16 : StandardCharsets.UTF_8)));
                } else if (r.toUri() != null) {
                    arr.put(json("type", "uri", "value", r.toUri().toString()));
                } else {
                    arr.put(json("type", new String(type, StandardCharsets.US_ASCII), "bytes", load.length));
                }
            }
        }
        put(ev, "records", arr);
    }

    static JSONObject json(Object... pairs) { return put(new JSONObject(), pairs); }

    private static JSONObject put(JSONObject o, Object... pairs) {
        try {
            for (int i = 0; i < pairs.length; i += 2) o.put((String) pairs[i], pairs[i + 1]);
        } catch (org.json.JSONException impossible) { throw new IllegalArgumentException(impossible); }
        return o;
    }

    private static void close(java.io.Closeable tech) {
        if (tech != null) try { tech.close(); } catch (IOException | RuntimeException ignored) {}
    }

    private static String hex(byte[] data, String gap) {
        StringBuilder out = new StringBuilder();
        for (byte b : data) out.append(out.length() > 0 ? gap : "").append(String.format("%02X", b & 0xff));
        return out.toString();
    }

    private static byte[] bytes(String hex) {
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) out[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
        return out;
    }

    /** Respuesta JSON del servidor local, también con código de error. Null si no contesta. */
    private JSONObject call(String path, JSONObject data, int timeout) {
        HttpURLConnection c = null;
        boolean waits = path.equals("wait");
        try {
            c = (HttpURLConnection) new URL(BASE + path).openConnection();
            if (waits) waiting = c;
            c.setConnectTimeout(1500);
            c.setReadTimeout(timeout);
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            try (OutputStream out = c.getOutputStream()) { out.write(data.toString().getBytes(StandardCharsets.UTF_8)); }
            try (InputStream in = c.getResponseCode() < 400 ? c.getInputStream() : c.getErrorStream()) {
                return new JSONObject(NotebookActivity.read(in));
            }
        } catch (Exception offline) {
            return null;
        } finally {
            if (waits) waiting = null;
            if (c != null) c.disconnect();
        }
    }
}
