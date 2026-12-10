package top.redsystems.garage;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.job.JobInfo;
import android.app.job.JobScheduler;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;
import top.redsystems.speedometer.MainActivity;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import org.json.JSONObject;

/** Self-update checker for signed RED Garage APKs hosted on the RED VM. */
public final class OtaUpdater {
    private static final String TAG = "RedGarageOTA";
    private static final String PACKAGE = "top.redsystems.garage";
    private static final String MANIFEST = "https://redsystems.top/athlon/RED-Garage-next-update.json";
    private static final String APK_URL = "https://redsystems.top/athlon/RED-Garage-next.apk";
    private static final String CHANNEL = "garage_updates_v2";
    private static final int NOTICE_AVAILABLE = 7301, NOTICE_RESULT = 7302, JOB_ID = 7303;
    private static final long CHECK_INTERVAL = 6L * 60 * 60 * 1000;
    private static final long JOB_INTERVAL = 12L * 60 * 60 * 1000;
    private static final long PROMPT_INTERVAL = 24L * 60 * 60 * 1000;
    private static final long NOTICE_INTERVAL = 3L * 24 * 60 * 60 * 1000;
    private static final AtomicBoolean running = new AtomicBoolean(false);
    private static final ExecutorService worker = Executors.newSingleThreadExecutor();
    private static volatile WeakReference<Activity> foregroundActivity = new WeakReference<>(null);
    private static volatile String visibleStatus = "ATUALIZAÇÕES AUTOMÁTICAS";

    public interface StatusListener { void onStatus(String status); }

    public static String status() { return visibleStatus; }

    public static void setForegroundActivity(Activity activity) { foregroundActivity = new WeakReference<>(activity); }
    public static void clearForegroundActivity(Activity activity) { if (foregroundActivity.get() == activity) foregroundActivity.clear(); }

    static boolean launchInstallConfirmation(Intent confirmation) {
        Activity activity = foregroundActivity.get();
        if (activity == null || activity.isFinishing() || (Build.VERSION.SDK_INT >= 17 && activity.isDestroyed())) return false;
        try { activity.startActivity(confirmation); return true; }
        catch (RuntimeException e) { Log.w(TAG, "Could not open install confirmation from foreground", e); return false; }
    }

    /** Explicit foreground check; it bypasses the automatic-check cache and always reports a result. */
    public static void checkNow(Activity activity, StatusListener listener) {
        visibleStatus = "CONSULTANDO SERVIDOR…";
        report(listener, visibleStatus);
        checkInternal(activity.getApplicationContext(), activity, true, null, listener, true);
    }

    private OtaUpdater() {}

    public static void schedule(Context context) {
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler == null) return;
        JobInfo job = new JobInfo.Builder(JOB_ID, new ComponentName(context, OtaJobService.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPeriodic(JOB_INTERVAL)
                .setPersisted(true)
                .build();
        scheduler.schedule(job);
    }

    public static void check(Context context, Activity activity, boolean force, Runnable finished) {
        checkInternal(context, activity, force, finished, null, false);
    }

    private static void checkInternal(Context context, Activity activity, boolean force, Runnable finished,
                                      StatusListener listener, boolean explicit) {
        Context app = context.getApplicationContext();
        long now = System.currentTimeMillis();
        if (!force && now - prefs(app).getLong("last_check", 0) < CHECK_INTERVAL) {
            visibleStatus = "CHECAGEM RECENTE · TOQUE PARA VERIFICAR";
            report(listener, visibleStatus);
            complete(finished);
            return;
        }
        if (!running.compareAndSet(false, true)) {
            visibleStatus = "VERIFICAÇÃO JÁ EM ANDAMENTO…";
            report(listener, visibleStatus);
            complete(finished);
            return;
        }
        WeakReference<Activity> owner = new WeakReference<>(activity);
        worker.execute(() -> {
            try {
                Release release = latest();
                prefs(app).edit().putLong("last_check", System.currentTimeMillis()).apply();
                if (release == null) throw new java.io.IOException("Manifesto OTA vazio");
                long installed = installedVersion(app);
                if (release.versionCode <= installed) {
                    visibleStatus = "APP ATUALIZADO · " + installedVersionName(app);
                    report(listener, visibleStatus);
                    return;
                }
                if (!explicit && prefs(app).getInt("dismissed_code", -1) == release.versionCode) {
                    visibleStatus = "ATUALIZAÇÃO " + release.versionName + " ADIADA";
                    report(listener, visibleStatus);
                    return;
                }

                if (!app.getPackageManager().canRequestPackageInstalls()) {
                    visibleStatus = "VERSÃO " + release.versionName + " DISPONÍVEL · PERMISSÃO DO ANDROID";
                    report(listener, visibleStatus);
                    Activity screen = owner.get();
                    if (screen != null)
                        main.post(() -> showPermissionPrompt(screen, release, explicit));
                    else notifyAvailable(app, release);
                    return;
                }
                visibleStatus = "BAIXANDO " + release.versionName + "…";
                report(listener, visibleStatus);
                install(app, release);
                visibleStatus = "INSTALAÇÃO ENVIADA AO ANDROID · " + release.versionName;
                report(listener, visibleStatus);
            } catch (Exception e) {
                visibleStatus = "FALHA NA ATUALIZAÇÃO · " + shortError(e);
                report(listener, visibleStatus);
                Log.w(TAG, "Update check failed", e);
            } finally {
                running.set(false);
                complete(finished);
            }
        });
    }

    private static final android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());

    private static void complete(Runnable callback) {
        if (callback != null) main.post(callback);
    }

    private static void report(StatusListener listener, String status) {
        if (listener != null) main.post(() -> listener.onStatus(status));
    }

    private static String shortError(Exception e) {
        String message = e.getMessage();
        if (message == null || message.trim().isEmpty()) message = e.getClass().getSimpleName();
        return message.length() > 32 ? message.substring(0, 32) : message;
    }

    private static android.content.SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("garage_ota", Context.MODE_PRIVATE);
    }

    private static long installedVersion(Context context) throws Exception {
        PackageInfo info = context.getPackageManager().getPackageInfo(PACKAGE, 0);
        return Build.VERSION.SDK_INT >= 28 ? info.getLongVersionCode() : info.versionCode;
    }

    private static String installedVersionName(Context context) {
        try { return context.getPackageManager().getPackageInfo(PACKAGE, 0).versionName; }
        catch (Exception ignored) { return "INSTALADO"; }
    }

    private static Release latest() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(MANIFEST + "?t=" + System.currentTimeMillis()).openConnection();
        try {
            c.setConnectTimeout(5000);
            c.setReadTimeout(8000);
            c.setUseCaches(false);
            c.setRequestProperty("Cache-Control", "no-cache, no-store");
            if (c.getResponseCode() != 200) throw new java.io.IOException("OTA manifest HTTP " + c.getResponseCode());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buffer = new byte[4096];
                int n;
                while ((n = in.read(buffer)) != -1) {
                    if (out.size() + n > 128 * 1024) throw new java.io.IOException("OTA manifest too large");
                    out.write(buffer, 0, n);
                }
            }
            JSONObject json = new JSONObject(out.toString(java.nio.charset.StandardCharsets.UTF_8.name()));
            if (!PACKAGE.equals(json.getString("package")) || !APK_URL.equals(json.getString("apkUrl")))
                throw new java.io.IOException("Unexpected OTA package or URL");
            String hash = json.getString("sha256").toLowerCase(Locale.ROOT);
            if (!hash.matches("[0-9a-f]{64}")) throw new java.io.IOException("Invalid OTA digest");
            return new Release(json.getLong("versionCode"), json.getString("versionName"),
                    json.optString("releaseNotes", "Atualização do RED Garage"), hash);
        } finally {
            c.disconnect();
        }
    }

    private static void install(Context context, Release release) throws Exception {
        File otaDir = new File(context.getCacheDir(), "ota");
        if (!otaDir.exists() && !otaDir.mkdirs()) throw new java.io.IOException("Could not create OTA cache");
        File apk = new File(otaDir, "garage-update-" + release.versionCode + ".apk");
        download(apk, release.sha256);
        verifyApk(context, apk, release);
        visibleStatus = "ABRINDO INSTALADOR ANDROID · " + release.versionName;
        main.post(() -> {
            if (!launchInstallerFallback(context, apk.getAbsolutePath(), release.versionName)) {
                visibleStatus = "NÃO FOI POSSÍVEL ABRIR O INSTALADOR ANDROID";
                notifyResult(context, "Instalador indisponível", "O APK foi baixado e verificado. Abra a atualização novamente.", null);
            }
        });
        Log.i(TAG, "Verified OTA handed to Android installer " + release.versionName + " (" + release.versionCode + ")");
    }

    /** Hand the verified APK to Android's standard package installer confirmation UI. */
    static boolean launchInstallerFallback(Context context, String apkPath, String version) {
        try {
            if (apkPath == null) return false;
            File apk = new File(apkPath).getCanonicalFile();
            File root = new File(context.getCacheDir(), "ota").getCanonicalFile();
            if (!apk.getPath().startsWith(root.getPath() + File.separator) || !apk.isFile()) return false;
            Uri uri = new Uri.Builder().scheme("content").authority(PACKAGE + ".ota")
                    .appendPath("updates").appendPath(apk.getName()).build();
            Intent intent = new Intent(Intent.ACTION_INSTALL_PACKAGE)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK)
                    .putExtra(Intent.EXTRA_RETURN_RESULT, true);
            intent.setClipData(android.content.ClipData.newRawUri("RED Garage update", uri));
            Activity activity = foregroundActivity.get();
            if (activity != null && !activity.isFinishing() && !(Build.VERSION.SDK_INT >= 17 && activity.isDestroyed())) {
                intent.removeFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                activity.startActivityForResult(intent, 7305);
            } else {
                notifyInstallConfirmation(context, intent, version);
            }
            Log.i(TAG, "Using system installer fallback for " + version);
            return true;
        } catch (Exception e) {
            Log.w(TAG, "System installer fallback unavailable", e);
            return false;
        }
    }

    private static void download(File destination, String expectedHash) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(APK_URL).openConnection();
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try {
            c.setConnectTimeout(8000);
            c.setReadTimeout(15000);
            c.setUseCaches(false);
            c.setRequestProperty("Cache-Control", "no-cache, no-store");
            if (c.getResponseCode() != 200) throw new java.io.IOException("APK HTTP " + c.getResponseCode());
            try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(destination)) {
                byte[] buffer = new byte[64 * 1024];
                int n;
                long total = 0;
                while ((n = in.read(buffer)) != -1) {
                    total += n;
                    if (total > 50L * 1024 * 1024) throw new java.io.IOException("APK exceeds 50 MB limit");
                    digest.update(buffer, 0, n);
                    out.write(buffer, 0, n);
                }
                out.getFD().sync();
            }
        } finally {
            c.disconnect();
        }
        StringBuilder actual = new StringBuilder();
        for (byte b : digest.digest()) actual.append(String.format(Locale.ROOT, "%02x", b & 0xff));
        if (!actual.toString().equals(expectedHash)) throw new java.io.IOException("APK SHA-256 mismatch");
    }

    private static void verifyApk(Context context, File apk, Release release) throws Exception {
        PackageManager pm = context.getPackageManager();
        PackageInfo candidate = pm.getPackageArchiveInfo(apk.getAbsolutePath(), PackageManager.GET_SIGNING_CERTIFICATES);
        PackageInfo installed = pm.getPackageInfo(PACKAGE, PackageManager.GET_SIGNING_CERTIFICATES);
        if (candidate == null || !PACKAGE.equals(candidate.packageName)) throw new java.io.IOException("APK package mismatch");
        long code = Build.VERSION.SDK_INT >= 28 ? candidate.getLongVersionCode() : candidate.versionCode;
        if (code != release.versionCode) throw new java.io.IOException("APK version does not match release manifest");
        if (candidate.signingInfo == null || installed.signingInfo == null) throw new java.io.IOException("APK signing certificate unavailable");
        Signature[] candidateSigners = candidate.signingInfo.getApkContentsSigners();
        Signature[] installedSigners = installed.signingInfo.getApkContentsSigners();
        if (!Arrays.equals(candidateSigners, installedSigners)) throw new java.io.IOException("APK signing certificate mismatch");
    }

    private static void showPermissionPrompt(Activity activity, Release release, boolean explicit) {
        if (activity.isFinishing() || (Build.VERSION.SDK_INT >= 17 && activity.isDestroyed())) return;
        long now=System.currentTimeMillis();
        if (!explicit && prefs(activity).getInt("prompted_code", -1) == release.versionCode && now-prefs(activity).getLong("prompted_at",0)<PROMPT_INTERVAL) return;
        prefs(activity).edit().putInt("prompted_code", (int) release.versionCode).putLong("prompted_at",now).apply();
        new AlertDialog.Builder(activity)
                .setTitle("Atualização automática")
                .setMessage("RED Garage " + release.versionName + " está disponível. Permita instalações do Garage para receber as atualizações. O Android ou o Play Protect ainda pode pedir confirmação para concluir cada instalação.\n\n" + release.notes)
                .setPositiveButton("ATIVAR", (dialog, which) -> {
                    try {
                        Intent settings = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + activity.getPackageName()));
                        activity.startActivityForResult(settings, 7304);
                    } catch (Exception e) {
                        notifyAvailable(activity, release);
                    }
                })
                .setNegativeButton("DEPOIS", (dialog, which) -> prefs(activity).edit().putInt("dismissed_code", (int) release.versionCode).apply())
                .show();
    }

    private static void notifyAvailable(Context context, Release release) {
        long now=System.currentTimeMillis();
        if(prefs(context).getInt("notice_code",-1)==release.versionCode&&now-prefs(context).getLong("notice_at",0)<NOTICE_INTERVAL)return;
        prefs(context).edit().putInt("notice_code",(int)release.versionCode).putLong("notice_at",now).apply();
        ensureChannel(context);
        Intent open = new Intent(context, MainActivity.class)
                .putExtra("ota_check_now", true)
                .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent pending = PendingIntent.getActivity(context, NOTICE_AVAILABLE, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification notice = new Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("RED Garage · nova versão")
                .setContentText("Versão " + release.versionName + " disponível · toque para ativar a atualização automática")
                .setStyle(new Notification.BigTextStyle().bigText(release.notes))
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build();
        manager(context).notify(NOTICE_AVAILABLE, notice);
    }

    static void notifyInstallConfirmation(Context context, Intent confirmation, String version) {
        ensureChannel(context);
        confirmation.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pending = PendingIntent.getActivity(context, NOTICE_RESULT, confirmation,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification notice = new Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("RED Garage · toque para concluir")
                .setContentText("O Android exige confirmação para instalar " + version)
                .setPriority(Notification.PRIORITY_HIGH)
                .setContentIntent(pending)
                .setAutoCancel(true)
                .build();
        manager(context).notify(NOTICE_RESULT, notice);
    }

    static void notifyInstallStatus(Context context, int status, String version, String statusMessage) {
        if (status == PackageInstaller.STATUS_SUCCESS) {
            Intent open = new Intent(context, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            notifyResult(context, "RED Garage atualizado", "Versão " + version + " instalada", open);
        } else {
            String detail = statusMessage == null || statusMessage.trim().isEmpty() ? "código " + status : statusMessage.trim();
            if (detail.length() > 90) detail = detail.substring(0, 90);
            notifyResult(context, "Atualização não aplicada", "" + detail + " · Garage continua na versão atual", null);
        }
    }

    private static void notifyResult(Context context, String title, String text, Intent target) {
        ensureChannel(context);
        PendingIntent pending = null;
        if (target != null) pending = PendingIntent.getActivity(context, NOTICE_RESULT, target,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = new Notification.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle(title).setContentText(text).setAutoCancel(true);
        if (pending != null) builder.setContentIntent(pending);
        manager(context).notify(NOTICE_RESULT, builder.build());
    }

    private static NotificationManager manager(Context context) {
        return context.getSystemService(NotificationManager.class);
    }

    private static void ensureChannel(Context context) {
        NotificationManager nm = manager(context);
        if (nm != null && Build.VERSION.SDK_INT >= 26)
            nm.createNotificationChannel(new NotificationChannel(CHANNEL, "Atualizações do RED Garage", NotificationManager.IMPORTANCE_DEFAULT));
    }

    private static final class Release {
        final long versionCode;
        final String versionName, notes, sha256;
        Release(long code, String name, String notes, String sha) {
            versionCode = code; versionName = name; this.notes = notes; sha256 = sha;
        }
    }
}
