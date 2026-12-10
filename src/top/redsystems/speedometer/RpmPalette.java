package top.redsystems.speedometer;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.AtomicFile;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;

/** HTTPS-hosted, data-only module updater. It never loads dex, jars, scripts, or native code. */
final class RpmPalette {
    private static final String INDEX_URL = "https://redsystems.top/athlon/modules/index.json";
    private static final String MODULE_ID = "rpm-palette";
    private static final int MAX_BYTES = 32 * 1024;
    private static final long CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L;
    private static final int WHITE = 0xffffffff;
    private static final int NEON = 0xffff1f3d;
    private static final int PURE_RED = 0xffff0000;
    private static final int REDLINE_FILL = 0xffb0001e;
    private static final int[][] DEFAULT_STOPS = {
            {0, WHITE}, {3500, WHITE}, {6000, WHITE}, {6500, WHITE},
            {7000, 0xffffc857}, {7600, 0xffffc857}, {8200, 0xffff9500}, {8500, 0xffa20f2b},
            {10000, NEON}
    };
    private static final int[] DEFAULT_SHIFT_THRESHOLDS = {7999, 8001, 8499, 8501, 8999, 9001, 9499, 9501, 9997, 9998, 9999, 10000};
    private static volatile ModuleConfig config = new ModuleConfig(0, DEFAULT_STOPS, DEFAULT_SHIFT_THRESHOLDS, 10000, 9800, 100);
    private static volatile int colorMode = 0;
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static final Handler main = new Handler(Looper.getMainLooper());
    private static final AtomicBoolean busy = new AtomicBoolean(false);

    interface Listener { void onStatus(String status); }

    private RpmPalette() {}

    static int colorFor(float rpm) {
        int[][] curve = config.stops;
        if (colorMode == 1) return redlineColor(rpm);
        if (rpm <= curve[0][0]) return curve[0][1];
        for (int i = 1; i < curve.length; i++) {
            if (rpm <= curve[i][0]) {
                int[] a = curve[i - 1], b = curve[i];
                float t = Math.max(0f, Math.min(1f, (rpm - a[0]) / (float)(b[0] - a[0])));
                t = t * t * (3f - 2f * t);
                return blend(a[1], b[1], t);
            }
        }
        return curve[curve.length - 1][1];
    }

    static String status() { return config.revision == 0 ? "PADRÃO" : "PACOTE R" + config.revision; }
    static void setColorMode(int mode) { colorMode = Math.max(0, Math.min(1, mode)); }
    static int colorMode() { return colorMode; }
    static int alertColor() { return PURE_RED; }
    static int shiftFillColor(float rpm) { return colorMode == 1 ? REDLINE_FILL : colorFor(rpm); }
    static int shiftLightCount() { return config.shiftThresholds.length; }
    static int shiftThreshold(int index) { return config.shiftThresholds[Math.max(0, Math.min(config.shiftThresholds.length - 1, index))]; }
    static int shiftCueRpm() { return config.shiftCueRpm; }
    static int shiftClearRpm() { return config.shiftClearRpm; }
    static int flashPeriodMs() { return config.flashPeriodMs; }

    static void load(Context context) {
        File file = moduleFile(context);
        if (!file.isFile() || file.length() > MAX_BYTES) return;
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] bytes = readLimited(in, MAX_BYTES);
            JSONObject json = new JSONObject(new String(bytes, StandardCharsets.UTF_8));
            ModuleConfig parsed = parseModule(json);
            if (parsed.revision > 0) config = parsed;
        } catch (Exception ignored) { /* Keep the built-in, known-good curve. */ }
    }

    static void checkIfDue(Context context, Listener listener) {
        android.content.SharedPreferences prefs = context.getSharedPreferences("garage_modules", Context.MODE_PRIVATE);
        long installedVersion = -1L;
        try {
            android.content.pm.PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            installedVersion = android.os.Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
        } catch (Exception ignored) {}
        long checkedVersion = prefs.getLong("last_app_version", -1L);
        if (installedVersion > 0 && installedVersion != checkedVersion) {
            check(context, listener, true);
            return;
        }
        long last = prefs.getLong("last_check", 0L);
        if (System.currentTimeMillis() - last >= CHECK_INTERVAL_MS) check(context, listener, false);
    }

    static void checkNow(Context context, Listener listener) { check(context, listener, true); }

    private static void check(Context context, Listener listener, boolean force) {
        Context app = context.getApplicationContext();
        if (!busy.compareAndSet(false, true)) { report(listener, "SINCRONIZAÇÃO EM ANDAMENTO"); return; }
        worker.execute(() -> {
            String result;
            try {
                JSONObject index = getJson(INDEX_URL);
                if (index.getInt("schema") != 1) throw new IllegalArgumentException("Índice incompatível");
                JSONArray modules = index.getJSONArray("modules");
                JSONObject entry = null;
                for (int i = 0; i < modules.length(); i++) {
                    JSONObject candidate = modules.getJSONObject(i);
                    if (MODULE_ID.equals(candidate.optString("id"))) { entry = candidate; break; }
                }
                if (entry == null) throw new IllegalArgumentException("Pacote RPM ausente no índice");
                long remoteRevision = entry.getLong("revision");
                if (remoteRevision < 1) throw new IllegalArgumentException("Revisão inválida");
                if (remoteRevision <= config.revision) {
                    result = "PACOTES ATUALIZADOS · R" + config.revision;
                } else {
                    String url = entry.getString("url");
                    if (!url.startsWith("https://redsystems.top/athlon/modules/"))
                        throw new IllegalArgumentException("Origem de pacote inválida");
                    String expected = entry.getString("sha256").toLowerCase(Locale.ROOT);
                    if (!expected.matches("[0-9a-f]{64}")) throw new IllegalArgumentException("Hash inválido");
                    byte[] payload = getBytes(url);
                    if (!expected.equals(hex(MessageDigest.getInstance("SHA-256").digest(payload))))
                        throw new IllegalArgumentException("Integridade do pacote inválida");
                    JSONObject module = new JSONObject(new String(payload, StandardCharsets.UTF_8));
                    if (!MODULE_ID.equals(module.getString("id")) || module.getLong("revision") != remoteRevision)
                        throw new IllegalArgumentException("Pacote não corresponde ao índice");
                    ModuleConfig validated = parseModule(module);
                    writeAtomically(app, payload);
                    config = validated;
                    result = "PACOTE APLICADO · R" + config.revision;
                }
                long appVersion = -1L;
                try {
                    android.content.pm.PackageInfo info = app.getPackageManager().getPackageInfo(app.getPackageName(), 0);
                    appVersion = android.os.Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
                } catch (Exception ignored) {}
                app.getSharedPreferences("garage_modules", Context.MODE_PRIVATE).edit()
                        .putLong("last_check", System.currentTimeMillis()).putLong("last_app_version", appVersion).apply();
            } catch (Exception e) {
                result = "PACOTES OFFLINE · " + shortMessage(e);
            }
            String finalResult = result;
            busy.set(false);
            report(listener, finalResult);
        });
    }

    private static ModuleConfig parseModule(JSONObject json) throws Exception {
        if (json.getInt("schema") != 1) throw new IllegalArgumentException("Formato de pacote incompatível");
        JSONArray values = json.getJSONArray("stops");
        if (values.length() < 2 || values.length() > 32) throw new IllegalArgumentException("Quantidade de pontos inválida");
        int[][] parsed = new int[values.length()][2];
        int previous = -1;
        for (int i = 0; i < values.length(); i++) {
            JSONObject point = values.getJSONObject(i);
            int rpm = point.getInt("rpm");
            String color = point.getString("color");
            if (rpm < 0 || rpm > 15000 || rpm <= previous || !color.matches("#[0-9a-fA-F]{8}"))
                throw new IllegalArgumentException("Curva de RPM inválida");
            parsed[i][0] = rpm;
            parsed[i][1] = (int)Long.parseLong(color.substring(1), 16);
            previous = rpm;
        }
        JSONArray thresholdValues = json.optJSONArray("shiftLightThresholds");
        int[] thresholds = DEFAULT_SHIFT_THRESHOLDS;
        int cue = 9800, clear = 9600, flashPeriod = 120;
        if (thresholdValues != null) {
            if (thresholdValues.length() != 10 && thresholdValues.length() != 12)
                throw new IllegalArgumentException("A barra usa 10 ou 12 limiares");
            thresholds = new int[thresholdValues.length()];
            int lastThreshold = 0;
            for (int i = 0; i < thresholdValues.length(); i++) {
                int value = thresholdValues.getInt(i);
                if (value < 3000 || value > 11500 || value <= lastThreshold)
                    throw new IllegalArgumentException("Sequência de shift lights inválida");
                thresholds[i] = value;
                lastThreshold = value;
            }
            cue = json.optInt("shiftCueRpm", 9800);
            clear = json.optInt("shiftClearRpm", cue - 200);
            flashPeriod = json.optInt("flashPeriodMs", 120);
            if (cue < thresholds[thresholds.length - 1] || cue > 12000 || clear < 3000 || clear >= cue || cue - clear > 1000 || flashPeriod < 70 || flashPeriod > 500)
                throw new IllegalArgumentException("Configuração do aviso de troca inválida");
        }
        return new ModuleConfig(json.getLong("revision"), parsed, thresholds, cue, clear, flashPeriod);
    }

    private static JSONObject getJson(String url) throws Exception {
        return new JSONObject(new String(getBytes(url), StandardCharsets.UTF_8));
    }

    private static byte[] getBytes(String url) throws Exception {
        HttpURLConnection connection = (HttpURLConnection)new URL(url).openConnection();
        try {
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(8000);
            connection.setUseCaches(false);
            connection.setRequestProperty("Cache-Control", "no-cache, no-store");
            if (connection.getResponseCode() != 200) throw new java.io.IOException("HTTP " + connection.getResponseCode());
            try (InputStream in = connection.getInputStream()) { return readLimited(in, MAX_BYTES); }
        } finally { connection.disconnect(); }
    }

    private static byte[] readLimited(InputStream in, int max) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        int n;
        while ((n = in.read(buffer)) != -1) {
            if (out.size() + n > max) throw new java.io.IOException("Pacote excede o limite");
            out.write(buffer, 0, n);
        }
        return out.toByteArray();
    }

    private static void writeAtomically(Context context, byte[] bytes) throws Exception {
        File dir = new File(context.getFilesDir(), "modules");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new java.io.IOException("Não criou armazenamento do pacote");
        AtomicFile atomic = new AtomicFile(new File(dir, MODULE_ID + ".json"));
        FileOutputStream stream = null;
        try {
            stream = atomic.startWrite();
            stream.write(bytes);
            atomic.finishWrite(stream);
        } catch (Exception e) {
            if (stream != null) atomic.failWrite(stream);
            throw e;
        }
    }

    private static File moduleFile(Context context) { return new File(new File(context.getFilesDir(), "modules"), MODULE_ID + ".json"); }
    private static int blend(int a, int b, float t) {
        int aa = (int)(((a >>> 24) & 255) + (((b >>> 24) & 255) - ((a >>> 24) & 255)) * t);
        int r = (int)(((a >>> 16) & 255) + (((b >>> 16) & 255) - ((a >>> 16) & 255)) * t);
        int g = (int)(((a >>> 8) & 255) + (((b >>> 8) & 255) - ((a >>> 8) & 255)) * t);
        int bl = (int)((a & 255) + ((b & 255) - (a & 255)) * t);
        return (aa << 24) | (r << 16) | (g << 8) | bl;
    }
    private static int redlineColor(float rpm) {
        final int softRed = 0xffff7d8d, darkRed = 0xffa20f2b;
        if (rpm < 3500f) return WHITE;
        if (rpm < 7000f) return blend(WHITE, softRed, ease((rpm - 3500f) / 3500f));
        if (rpm < 8500f) return blend(softRed, darkRed, ease((rpm - 7000f) / 1500f));
        if (rpm < 10000f) return blend(darkRed, NEON, ease((rpm - 8500f) / 1500f));
        return NEON;
    }
    private static float ease(float value) { float t = Math.max(0f, Math.min(1f, value)); return t*t*(3f-2f*t); }
    private static String hex(byte[] bytes) {
        StringBuilder out = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) out.append(String.format(Locale.ROOT, "%02x", b & 255));
        return out.toString();
    }
    private static String shortMessage(Exception e) {
        String m = e.getMessage();
        if (m == null || m.isEmpty()) m = "SEM CONEXÃO";
        return m.length() > 30 ? m.substring(0, 30).toUpperCase(Locale.ROOT) : m.toUpperCase(Locale.ROOT);
    }
    private static void report(Listener listener, String text) { if (listener != null) main.post(() -> listener.onStatus(text)); }

    private static final class ModuleConfig {
        final long revision;
        final int[][] stops;
        final int[] shiftThresholds;
        final int shiftCueRpm, shiftClearRpm, flashPeriodMs;
        ModuleConfig(long revision, int[][] stops, int[] shiftThresholds, int shiftCueRpm, int shiftClearRpm, int flashPeriodMs) {
            this.revision = revision;
            this.stops = stops;
            this.shiftThresholds = shiftThresholds;
            this.shiftCueRpm = shiftCueRpm;
            this.shiftClearRpm = shiftClearRpm;
            this.flashPeriodMs = flashPeriodMs;
        }
    }
}
