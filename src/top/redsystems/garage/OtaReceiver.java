package top.redsystems.garage;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;

/** Receives the PackageInstaller session result and surfaces only required actions. */
public final class OtaReceiver extends BroadcastReceiver {
    public static final String ACTION_INSTALL_RESULT = "top.redsystems.garage.OTA_INSTALL_RESULT";

    @Override public void onReceive(Context context, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        android.util.Log.i("RedGarageOTA", "PackageInstaller result status=" + status + " message=" + intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
        String version = intent.getStringExtra("versionName");
        if (version == null) version = "nova versão";
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirmation;
            if (Build.VERSION.SDK_INT >= 33)
                confirmation = intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent.class);
            else
                confirmation = intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirmation == null)
                OtaUpdater.notifyInstallStatus(context, PackageInstaller.STATUS_FAILURE, version, "Android não enviou a tela de confirmação");
            else if (!OtaUpdater.launchInstallConfirmation(confirmation))
                OtaUpdater.notifyInstallConfirmation(context, confirmation, version);
        } else {
            String message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
            if (status != PackageInstaller.STATUS_SUCCESS && message != null &&
                    (message.contains("INSTALL_FAILED_ABORTED") || message.toLowerCase(java.util.Locale.ROOT).contains("permission denied")) &&
                    OtaUpdater.launchInstallerFallback(context, intent.getStringExtra("apkPath"), version)) return;
            if (status == PackageInstaller.STATUS_SUCCESS) {
                String path = intent.getStringExtra("apkPath");
                if (path != null) try { new java.io.File(path).delete(); } catch (Exception ignored) {}
            }
            OtaUpdater.notifyInstallStatus(context, status, version, message);
        }
    }
}
