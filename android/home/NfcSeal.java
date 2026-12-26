package os.eter.home;

import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.*;
import android.os.BatteryManager;
import android.os.SystemClock;
import android.view.*;
import android.widget.*;

import org.json.JSONObject;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.function.Consumer;

/** Sello editorial de lectura y grabación, y Estación NFC. Usa la paleta y el marco del cuaderno. */
final class NfcSeal {
    static final String OK = "\ue876", WARN = "!";
    private static final int IDLE = 60000, SHOWN = 2200, NOTICE = 4200;

    private final NotebookActivity act;
    private final Consumer<String> cancel;
    private final FrameLayout host;
    private LinearLayout sheet;
    private FrameLayout station;
    private TextView clock, last;
    private View bar;
    private TextView remaining;
    private JSONObject job;
    private boolean stationOn, active, notice;
    private long touched;
    private String lastCard = "";

    private final Runnable settle = () -> { notice = false; if (job != null) armed(); else leave(); };
    private final Runnable tick = this::countdown;
    private final Runnable idle = this::rest;
    private final Runnable minute = this::drift;

    NfcSeal(NotebookActivity act, Consumer<String> cancel) {
        this.act = act;
        this.cancel = cancel;
        host = act.findViewById(android.R.id.content);
        // Cualquier toque aplaza la Estación, sin que la actividad tenga que avisar.
        Window.Callback base = act.getWindow().getCallback();
        act.getWindow().setCallback((Window.Callback) Proxy.newProxyInstance(getClass().getClassLoader(),
            new Class<?>[]{Window.Callback.class}, (proxy, method, args) -> {
                if (method.getName().equals("dispatchTouchEvent")) touched = SystemClock.uptimeMillis();
                try { return method.invoke(base, args); }
                catch (InvocationTargetException wrapped) { throw wrapped.getCause(); }
            }));
    }

    void resume() {
        active = true;
        touched = SystemClock.uptimeMillis();
        station(stationOn);
    }

    void pause() {
        active = false;
        for (Runnable r : new Runnable[]{settle, tick, idle, minute}) act.main.removeCallbacks(r);
        act.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (sheet != null) { sheet.animate().cancel(); host.removeView(sheet); sheet = null; }
        wakeStation();
        job = null;
        notice = false;
    }

    /** Llamado desde el hilo de espera cuando cambia la orden o la Estación. */
    void pending(JSONObject next, boolean on) {
        act.main.post(() -> {
            if (!active) return;
            if (on != stationOn) { stationOn = on; station(on); }
            boolean changed = next == null ? job != null
                : job == null || !next.optString("id").equals(job.optString("id"));
            job = next;
            if (!changed) return;
            if (next != null) { wakeStation(); notice = false; armed(); }
            else if (!notice) leave();
        });
    }

    void show(String symbol, String title, String detail, JSONObject card) {
        act.main.post(() -> {
            if (!active || act.isDestroyed()) return;
            boolean ok = symbol.equals(OK);
            if (card != null && ok) lastCard = String.format(Locale.ROOT, "%02d · %s", card.optInt("number"), card.optString("label"));
            wakeStation();
            notice = true;
            LinearLayout row = frame(card == null ? 0 : card.optInt("number"), new SimpleDateFormat("HH:mm", Locale.ROOT).format(new Date()),
                title, detail, symbol);
            row.performHapticFeedback(ok ? HapticFeedbackConstants.VIRTUAL_KEY : HapticFeedbackConstants.LONG_PRESS,
                HapticFeedbackConstants.FLAG_IGNORE_GLOBAL_SETTING);
            sheet.announceForAccessibility(title + ". " + detail);
            act.main.removeCallbacks(settle);
            act.main.postDelayed(settle, ok ? SHOWN : NOTICE);
        });
    }

    private void armed() {
        int number = job.optInt("number");
        frame(number, number > 0 ? String.format(Locale.ROOT, "Grabar tarjeta %02d", number) : "Grabar tarjeta",
            "Acércala al dorso", job.optString("summary"), "");
        Paper t = act.t;
        FrameLayout track = new FrameLayout(act);
        track.setBackground(act.bg(t.line, 0, 2));
        bar = new View(act);
        bar.setBackground(act.bg(t.em, 0, 2));
        bar.setPivotX(0);
        track.addView(bar, -1, -1);
        act.space(sheet, 12);
        act.add(sheet, track, -1, 4);
        act.space(sheet, 10);
        LinearLayout foot = act.line(false);
        remaining = act.text("", act.mono, 14, t.em);
        act.add(foot, remaining, 0, 46, 1);
        TextView stop = act.center(act.text("Cancelar", act.bold, 14, t.ink));
        stop.setBackground(act.bg(t.paper, t.line, 12));
        String id = job.optString("id");
        act.tap(stop, "Cancelar escritura", () -> cancel.accept(id));
        act.add(foot, stop, 148, 46);
        act.add(sheet, foot, -1, 46);
        countdown();
    }

    private void countdown() {
        act.main.removeCallbacks(tick);
        if (job == null || notice || remaining == null) return;
        double left = Math.max(0, job.optDouble("expires_at") - System.currentTimeMillis() / 1000.0);
        double total = Math.max(1, job.optDouble("expires_at") - job.optDouble("armed_at"));
        remaining.setText(String.format(Locale.ROOT, "%d:%02d", (int) left / 60, (int) left % 60));
        bar.setScaleX((float) Math.min(1, left / total));
        act.main.postDelayed(tick, 500);
    }

    /** Hoja nueva sobre el borde inferior. Devuelve la fila principal. */
    private LinearLayout frame(int number, String kicker, String title, String detail, String symbol) {
        boolean fresh = sheet == null;
        if (!fresh) { sheet.animate().cancel(); host.removeView(sheet); }
        Paper t = act.t;
        remaining = null;
        sheet = act.line(true);
        sheet.setClickable(true);
        sheet.setBackground(act.new Frame(false));
        sheet.setPadding(act.dp(20), act.dp(26), act.dp(24), act.dp(22));
        LinearLayout row = act.line(false);
        TextView card = act.center(act.text(number > 0 ? String.format(Locale.ROOT, "%02d", number) : "✦", act.display, 24, t.onSoft));
        card.setBackground(act.bg(t.soft, t.accent, 7));
        card.setRotation(-6.5f);
        // Las esquinas inclinadas sobresalen de la fila.
        row.setClipChildren(false);
        sheet.setClipChildren(false);
        sheet.setClipToPadding(false);
        act.add(row, card, 54, 84);
        act.space(row, 18);
        LinearLayout words = act.line(true);
        act.add(words, act.text(kicker, act.ui, 13, t.muted), -1, 19);
        act.add(words, act.text(title, act.display, 23, t.ink), -1, 32);
        TextView body = act.text(detail, act.ui, 14, t.ink);
        body.setSingleLine(false);
        body.setMaxLines(2);
        act.add(words, body, -1, -2);
        act.add(row, words, 0, -2, 1);
        if (!symbol.isEmpty()) {
            // La fuente de símbolos es un subconjunto: la advertencia usa la tipografía de título.
            TextView mark = act.center(act.text(symbol, symbol.equals(WARN) ? act.display : act.symbol, 28, t.em));
            act.add(row, mark, 38, 44);
        }
        act.add(sheet, row, -1, -2);
        FrameLayout.LayoutParams place = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        place.setMargins(act.dp(11), 0, act.dp(11), act.dp(12));
        host.addView(sheet, place);
        if (fresh) Motion.enter(sheet, act.dp(28), Motion.CLOSE);
        return row;
    }

    private void leave() {
        act.main.removeCallbacks(settle);
        act.main.removeCallbacks(tick);
        LinearLayout old = sheet;
        sheet = null;
        remaining = null;
        if (old != null) {
            old.setClickable(false);
            Motion.to(old, Motion.CLOSE).translationY(act.dp(28)).alpha(0).withEndAction(() -> host.removeView(old)).start();
        }
        touched = SystemClock.uptimeMillis();
    }

    private void station(boolean on) {
        act.main.removeCallbacks(idle);
        if (on && active) act.main.postDelayed(idle, IDLE);
        else wakeStation();
        keepAwake();
    }

    private boolean keepAwake() {
        Intent power = act.registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        boolean stay = stationOn && active && power != null && power.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0;
        if (stay) act.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else act.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        return stay;
    }

    /** Sin toques durante un minuto y con cargador: pantalla casi apagada que sigue leyendo. */
    private void rest() {
        act.main.removeCallbacks(idle);
        if (!stationOn || !active || station != null) return;
        long quiet = SystemClock.uptimeMillis() - touched;
        boolean stay = keepAwake();
        if (!stay || quiet < IDLE || sheet != null) {
            act.main.postDelayed(idle, stay ? Math.max(2000, IDLE - quiet) : IDLE);
            return;
        }
        station = new FrameLayout(act);
        station.setBackgroundColor(Color.BLACK);
        station.setContentDescription("Estación NFC. Toca para volver");
        station.setOnClickListener(v -> wakeStation());
        LinearLayout words = act.line(true);
        words.setGravity(Gravity.START);
        int ink = Paper.mix(Color.BLACK, act.t.accent, .72);
        clock = act.text("", act.display, 62, ink);
        act.add(words, clock, 230, 72);
        act.add(words, act.text("Estación NFC", act.ui, 15, ink), 230, 26);
        last = act.text(lastCard, act.mono, 13, ink);
        act.add(words, last, 230, 24);
        station.addView(words, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START));
        host.addView(station, -1, -1);
        dim(.02f);
        drift();
    }

    private void drift() {
        act.main.removeCallbacks(minute);
        if (station == null) return;
        if (!keepAwake()) { wakeStation(); return; }
        long now = System.currentTimeMillis() / 60000;
        clock.setText(new SimpleDateFormat("HH:mm", Locale.ROOT).format(new Date()));
        // Recorre la pantalla para repartir el desgaste del panel OLED.
        View words = station.getChildAt(0);
        words.setTranslationX(act.dp(28 + now * 37 % 90));
        words.setTranslationY(act.dp(90 + now * 53 % 330));
        act.main.postDelayed(minute, 60000 - System.currentTimeMillis() % 60000);
    }

    private void wakeStation() {
        touched = SystemClock.uptimeMillis();
        act.main.removeCallbacks(minute);
        if (station != null) {
            host.removeView(station);
            station = null;
            dim(WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE);
        }
        act.main.removeCallbacks(idle);
        if (stationOn && active) act.main.postDelayed(idle, IDLE);
    }

    private void dim(float level) {
        WindowManager.LayoutParams lp = act.getWindow().getAttributes();
        lp.screenBrightness = level;
        act.getWindow().setAttributes(lp);
    }
}
