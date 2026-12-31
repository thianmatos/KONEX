package com.christian.papodireto;

import android.content.*;
import android.content.pm.PackageInstaller;

// Precisa ser public e ficar em arquivo próprio: o Android instancia
// receiver do manifesto por reflexão.
public class UpdateInstallReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context ctx, Intent intent) {
        int status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS,
                PackageInstaller.STATUS_FAILURE);
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent confirm = (Intent) intent.getParcelableExtra(Intent.EXTRA_INTENT);
            if (confirm != null) {
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                try { ctx.startActivity(confirm); return; }
                catch (Exception ignored) {}
            }
            UpdateInstaller.clearInstalling();
            UpdateInstaller.abandonOwnSessions(ctx);
            UpdateInstaller.fail(ctx, "O Android não abriu a confirmação de instalação. "
                    + "A atualização continua baixada. Toque em Instalar atualização para tentar novamente.");
            return;
        }
        UpdateInstaller.clearInstalling();
        if (status == PackageInstaller.STATUS_SUCCESS) {
            UpdateNotifier.onUpdateCompleted(ctx);
            ctx.getSharedPreferences("papo", Context.MODE_PRIVATE).edit()
                    .remove("update_pending_version").remove("update_pending_name")
                    .remove("update_pending_url").remove("update_install_error").apply();
            return;
        }
        UpdateInstaller.abandonOwnSessions(ctx);
        String detail = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE);
        String msg = status == PackageInstaller.STATUS_FAILURE_ABORTED
                ? "Instalação cancelada. A atualização continua baixada. Toque em Instalar atualização para tentar novamente."
                : "Não foi possível instalar a atualização"
                        + (detail == null || detail.isEmpty() ? "" : " (" + detail + ")")
                        + ". A atualização continua baixada. Toque em Instalar atualização para tentar novamente.";
        UpdateInstaller.fail(ctx, msg, status == PackageInstaller.STATUS_FAILURE_ABORTED);
    }
}
