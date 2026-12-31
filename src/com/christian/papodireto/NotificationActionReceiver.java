package com.christian.papodireto;

import android.app.NotificationManager;
import android.app.RemoteInput;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Bundle;

public class NotificationActionReceiver extends BroadcastReceiver {
    public static final String ACTION_REPLY = "com.christian.papodireto.NOTIF_REPLY";
    public static final String ACTION_READ = "com.christian.papodireto.NOTIF_READ";
    public static final String EXTRA_CONTACT = "contactId";
    public static final String EXTRA_NOTIF = "notifId";
    public static final String KEY_REPLY = "replyText";

    @Override public void onReceive(Context context, Intent intent) {
        String contactId = intent.getStringExtra(EXTRA_CONTACT);
        int notifId = intent.getIntExtra(EXTRA_NOTIF, 0);
        if (contactId == null) return;
        try { KonexService.start(context); } catch (Exception ignored) {}
        MainActivity engine = MainActivity.ensureEngine(context);
        if (ACTION_REPLY.equals(intent.getAction())) {
            Bundle results = RemoteInput.getResultsFromIntent(intent);
            CharSequence text = results == null ? null : results.getCharSequence(KEY_REPLY);
            if (text != null && text.toString().trim().length() > 0) {
                engine.handleNotificationReply(contactId, text.toString().trim());
            }
        } else if (ACTION_READ.equals(intent.getAction())) {
            engine.handleNotificationRead(contactId);
        }
        NotificationManager nm = (NotificationManager) context.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm != null && notifId != 0) nm.cancel(notifId);
    }
}
