package com.christian.papodireto;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.os.SystemClock;

/**
 * Recebimento com o app fechado, sem FCM e sem conta.
 *
 * Sem um servidor de push, a única forma de o Android não matar o
 * processo que mantém os relays/direto abertos é um serviço em primeiro
 * plano. Ele exige um aviso permanente, então aqui ele é o mínimo que o
 * sistema permite: escondido com o app aberto na tela e, com o app
 * fechado, canal silencioso de importância mínima, sem som, sem
 * vibração, sem selo, sem botão e fora da tela de bloqueio. A
 * notificação que chama atenção continua sendo só a de mensagem nova.
 *
 * Se o sistema recriar este serviço sem a tela (boot, atualização do
 * app ou START_STICKY depois de matar o processo), ele levanta o motor
 * sem interface em vez de encerrar: era isso que fazia a mensagem só
 * cair ao abrir o KONEX.
 */
public class KonexService extends Service {
    public static final String ACTION_STOP = "com.christian.papodireto.STOP_BACKGROUND";
    static final int NOTIF_ID = 4711;
    static final String CHANNEL_ID = "background_min3";
    private static volatile KonexService instance;
    private volatile boolean foregroundShown;

    static boolean enabled(Context context) {
        SharedPreferences prefs = context.getSharedPreferences("papo", Context.MODE_PRIVATE);
        return prefs.getBoolean("backgroundService", true);
    }

    static void start(Context context) {
        if (!enabled(context)) return;
        Intent intent = new Intent(context, KonexService.class);
        if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(intent);
        else context.startService(intent);
    }

    /**
     * Com o KONEX aberto na tela, o aviso permanente some: o processo
     * já está vivo pela própria interface. Ele só volta, mínimo e
     * silencioso, quando o app sai da tela e o Android passa a exigir
     * o serviço em primeiro plano pra não matar o recebimento.
     */
    static void setUiForeground(Context context, boolean uiForeground) {
        if (!enabled(context)) return;
        KonexService service = instance;
        if (uiForeground) {
            if (service != null) service.hideForeground();
        } else if (service != null) {
            service.goForeground();
        } else {
            start(context);
        }
    }

    private void hideForeground() {
        if (!foregroundShown) return;
        foregroundShown = false;
        try { stopForeground(true); } catch (Exception ignored) {}
    }

    @Override public void onCreate() {
        super.onCreate();
        instance = this;
        createChannel();
    }

    private void createChannel() { ensureChannel(this); }

    /**
     * Cria a categoria antes de abrir o ajuste dela no Android. Sem
     * isso, numa instalação nova o botão do onboarding poderia abrir
     * uma categoria que ainda não existe no sistema.
     */
    static void ensureChannel(Context context) {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        try { nm.deleteNotificationChannel("background"); } catch (Exception ignored) {}
        try { nm.deleteNotificationChannel("background_min"); } catch (Exception ignored) {}
        try { nm.deleteNotificationChannel("background_min2"); } catch (Exception ignored) {}
        NotificationChannel channel = new NotificationChannel(
                CHANNEL_ID, "Recebimento em segundo plano", NotificationManager.IMPORTANCE_MIN);
        channel.setDescription("Aviso mínimo exigido pelo Android para manter o recebimento de mensagens com o aplicativo fechado");
        channel.setSound(null, null);
        channel.enableVibration(false);
        channel.setVibrationPattern(new long[]{0});
        channel.enableLights(false);
        channel.setBypassDnd(false);
        channel.setShowBadge(false);
        channel.setLockscreenVisibility(Notification.VISIBILITY_SECRET);
        nm.createNotificationChannel(channel);
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openIntent = PendingIntent.getActivity(this, NOTIF_ID, open,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL_ID) : new Notification.Builder(this);
        builder.setSmallIcon(R.drawable.logo_app)
                .setContentTitle("Recebendo mensagens")
                .setContentIntent(openIntent)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setPriority(Notification.PRIORITY_LOW)
                .setLocalOnly(true)
                .setColorized(false)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE)
                .setVisibility(Notification.VISIBILITY_SECRET);
        if (Build.VERSION.SDK_INT >= 31) {
            builder.setForegroundServiceBehavior(Notification.FOREGROUND_SERVICE_DEFERRED);
        }
        return builder.build();
    }

    private void goForeground() {
        foregroundShown = true;
        createChannel();
        Notification notification = buildNotification();
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING);
        } else if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIF_ID, notification, 512);
        } else {
            startForeground(NOTIF_ID, notification);
        }
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            getSharedPreferences("papo", MODE_PRIVATE).edit()
                    .putBoolean("backgroundService", false).apply();
            MainActivity engine = MainActivity.engine();
            if (engine != null) engine.disableBackground();
            foregroundShown = false;
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (!enabled(this)) {
            foregroundShown = false;
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        goForeground();
        MainActivity.ensureEngine(getApplicationContext());
        return START_STICKY;
    }

    @Override public void onTaskRemoved(Intent rootIntent) {
        if (enabled(this)) scheduleRestart(1500);
        super.onTaskRemoved(rootIntent);
    }

    @Override public void onDestroy() {
        if (instance == this) instance = null;
        foregroundShown = false;
        if (enabled(this)) scheduleRestart(5000);
        super.onDestroy();
    }

    private void scheduleRestart(long delayMs) {
        try {
            Intent intent = new Intent(this, KonexService.class);
            PendingIntent pending = Build.VERSION.SDK_INT >= 26
                    ? PendingIntent.getForegroundService(this, NOTIF_ID + 2, intent,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE)
                    : PendingIntent.getService(this, NOTIF_ID + 2, intent,
                            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            AlarmManager alarm = (AlarmManager) getSystemService(ALARM_SERVICE);
            if (alarm == null) return;
            long at = SystemClock.elapsedRealtime() + delayMs;
            if (Build.VERSION.SDK_INT >= 23) {
                alarm.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pending);
            } else {
                alarm.set(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pending);
            }
        } catch (Exception ignored) {}
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
