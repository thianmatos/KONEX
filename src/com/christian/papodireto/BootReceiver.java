package com.christian.papodireto;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/**
 * Volta a receber depois de reiniciar o aparelho ou atualizar o app,
 * sem precisar abrir o KONEX. BOOT_COMPLETED e MY_PACKAGE_REPLACED são
 * exceções permitidas pra iniciar o serviço em primeiro plano.
 */
public class BootReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String action = intent == null ? "" : intent.getAction();
        if (!Intent.ACTION_BOOT_COMPLETED.equals(action)
                && !Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                && !"android.intent.action.QUICKBOOT_POWERON".equals(action)) return;
        try { KonexService.start(context); } catch (Exception ignored) {}
    }
}
