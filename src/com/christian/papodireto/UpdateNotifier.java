package com.christian.papodireto;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.media.*;
import android.net.Uri;
import android.os.Build;
import java.util.regex.*;

// Aviso de resultado da atualização (concluída/mal sucedida), mesmo
// desenho dos outros apps: canal novo de importância alta pra flutuar,
// mesmo id pros dois resultados, flag síncrona antes de instalar pra
// sobreviver ao processo trocado, dedup por versão.
final class UpdateNotifier {
    private UpdateNotifier() {}
    private static final String CANAL = "konex_atualizacao_resultado_v1";
    private static final int NOTIF_ID = 47775;
    private static final int NOTIF_AVAIL_ID = 47773;
    static final String PREF_TARGET = "update_install_target_version";
    private static final String PREF_DONE_PENDING = "update_done_pending_version";
    private static final String PREF_NOTIFIED = "update_done_notified_version";
    private static final String PREF_LAST_SEEN = "update_last_seen_version";

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("papo", Context.MODE_PRIVATE);
    }
    static String versionFromApkName(String name) {
        if (name == null) return "";
        Matcher m = Pattern.compile("(?i)\\.v(\\d+\\.\\d+(?:\\.\\d+)?)\\.apk$").matcher(name);
        if (m.find()) return m.group(1);
        m = Pattern.compile("(?i)v(\\d+\\.\\d+(?:\\.\\d+)?)").matcher(name);
        return m.find() ? m.group(1) : "";
    }
    static void markInstallStarting(Context ctx, String targetVersion) {
        try {
            SharedPreferences.Editor e = prefs(ctx).edit();
            if (targetVersion != null && !targetVersion.isEmpty())
                e.putString(PREF_TARGET, targetVersion);
            e.remove(PREF_DONE_PENDING); e.commit();
        } catch (Exception ignored) {}
    }
    static void onUpdateFailed(Context ctx, boolean cancelled) {
        try { prefs(ctx).edit().remove(PREF_TARGET).remove(PREF_DONE_PENDING).commit(); }
        catch (Exception ignored) {}
        post(ctx, "Atualização mal sucedida", cancelled
                ? "A instalação foi cancelada. Toque para abrir o KONEX e tentar de novo quando quiser."
                : "Não foi possível concluir a atualização. Toque para abrir o KONEX e tentar de novo.",
                Notification.CATEGORY_ERROR);
    }
    static void onUpdateCompleted(Context ctx) {
        try {
            String cur = UpdateCheckReceiver.versao(ctx);
            SharedPreferences p = prefs(ctx);
            String target = p.getString(PREF_TARGET, "");
            if (!target.isEmpty() && UpdateCheckReceiver.compareVersions(cur, target) < 0) {
                p.edit().putString(PREF_DONE_PENDING, target).commit(); return;
            }
            if (cur.equals(p.getString(PREF_NOTIFIED, ""))) {
                p.edit().remove(PREF_TARGET).remove(PREF_DONE_PENDING)
                        .putString(PREF_LAST_SEEN, cur).commit(); return;
            }
            boolean posted = post(ctx, "Atualização concluída",
                    "KONEX atualizado para a v" + cur + ". Toque para abrir.",
                    Notification.CATEGORY_STATUS);
            SharedPreferences.Editor e = p.edit().remove(PREF_TARGET)
                    .putString(PREF_LAST_SEEN, cur);
            if (posted) e.remove(PREF_DONE_PENDING).putString(PREF_NOTIFIED, cur);
            else e.putString(PREF_DONE_PENDING, cur);
            e.commit();
        } catch (Exception ignored) {}
    }
    static void onLaunch(Context ctx) {
        try {
            String cur = UpdateCheckReceiver.versao(ctx);
            SharedPreferences p = prefs(ctx);
            String notified = p.getString(PREF_NOTIFIED, "");
            String pending = p.getString(PREF_DONE_PENDING, "");
            String target = p.getString(PREF_TARGET, "");
            String lastSeen = p.getString(PREF_LAST_SEEN, "");
            boolean deveAvisar = false;
            if (!cur.equals(notified)) {
                if (!pending.isEmpty() && UpdateCheckReceiver.compareVersions(cur, pending) >= 0)
                    deveAvisar = true;
                else if (!target.isEmpty()
                        && UpdateCheckReceiver.compareVersions(cur, target) >= 0
                        && !cur.equals(lastSeen)) deveAvisar = true;
                else if (!lastSeen.isEmpty()
                        && UpdateCheckReceiver.compareVersions(cur, lastSeen) > 0)
                    deveAvisar = true;
                else if (lastSeen.isEmpty()
                        && p.getBoolean("onboardingPermissionsDone", false))
                    deveAvisar = true;
            }
            SharedPreferences.Editor e = p.edit().putString(PREF_LAST_SEEN, cur)
                    .remove(PREF_DONE_PENDING);
            if (!target.isEmpty() && UpdateCheckReceiver.compareVersions(cur, target) >= 0)
                e.remove(PREF_TARGET);
            if (deveAvisar && post(ctx, "Atualização concluída",
                    "KONEX atualizado para a v" + cur + ". Toque para abrir.",
                    Notification.CATEGORY_STATUS))
                e.putString(PREF_NOTIFIED, cur);
            e.commit();
        } catch (Exception ignored) {}
    }
    private static boolean post(Context ctx, String titulo, String texto, String categoria) {
        try {
            if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(
                    "android.permission.POST_NOTIFICATIONS")
                    != PackageManager.PERMISSION_GRANTED) return false;
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null || !nm.areNotificationsEnabled()) return false;
            if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(CANAL) == null) {
                NotificationChannel canal = new NotificationChannel(
                        CANAL, "Resultado da atualização",
                        NotificationManager.IMPORTANCE_HIGH);
                canal.setDescription("Aviso flutuante de \"Atualização concluída\" "
                        + "ou \"Atualização mal sucedida\".");
                Uri som = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
                if (som != null) canal.setSound(som, new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
                canal.enableVibration(true); canal.setShowBadge(true);
                canal.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
                nm.createNotificationChannel(canal);
            }
            Intent abrir = new Intent(ctx, MainActivity.class);
            abrir.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getActivity(ctx, 47774, abrir, flags);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(ctx, CANAL) : new Notification.Builder(ctx);
            b.setSmallIcon(R.drawable.logo_app).setContentTitle(titulo)
                    .setContentText(texto)
                    .setStyle(new Notification.BigTextStyle().bigText(texto))
                    .setContentIntent(pi).setAutoCancel(true)
                    .setPriority(Notification.PRIORITY_HIGH).setCategory(categoria)
                    .setVisibility(Notification.VISIBILITY_PUBLIC)
                    .setDefaults(Notification.DEFAULT_SOUND
                            | Notification.DEFAULT_VIBRATE | Notification.DEFAULT_LIGHTS)
                    .setOnlyAlertOnce(false).setWhen(System.currentTimeMillis())
                    .setShowWhen(true);
            nm.cancel(NOTIF_AVAIL_ID); nm.cancel(NOTIF_ID);
            nm.notify(NOTIF_ID, b.build());
            return true;
        } catch (Exception ignored) { return false; }
    }
}
