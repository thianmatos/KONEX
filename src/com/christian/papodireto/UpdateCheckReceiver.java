package com.christian.papodireto;

import android.app.*;
import android.content.*;
import android.net.*;
import android.os.Build;
import java.io.*;
import java.net.*;
import java.util.Locale;
import java.util.regex.*;

// Verificação automática de atualização 2x/dia no GitHub, mesmo desenho
// provado nos outros apps da casa: alarme inexato (econômico), só com
// internet, falha silenciosa, notificação discreta uma vez por versão,
// sem forçar instalação. KONEX segue protótipo em testes.
public class UpdateCheckReceiver extends BroadcastReceiver {
    static final String REPO_API =
            "https://api.github.com/repos/thianmatos/KONEX/releases/latest";
    static final long CHECK_MS = 12L * 3600 * 1000;

    static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences("papo", Context.MODE_PRIVATE);
    }

    public static void agendar(Context ctx) {
        try {
            AlarmManager am = (AlarmManager) ctx.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(ctx, UpdateCheckReceiver.class);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getBroadcast(ctx, 47771, i, flags);
            long last = prefs(ctx).getLong("update_last_check", 0);
            long quando = last + CHECK_MS;
            long minimo = System.currentTimeMillis() + 15L * 60 * 1000;
            if (quando < minimo) quando = minimo;
            am.setInexactRepeating(AlarmManager.RTC, quando, CHECK_MS, pi);
        } catch (Exception ignored) {}
    }

    @Override public void onReceive(final Context ctx, Intent intent) {
        if (intent != null && Intent.ACTION_MY_PACKAGE_REPLACED.equals(intent.getAction()))
            UpdateNotifier.onUpdateCompleted(ctx);
        agendar(ctx);
        final PendingResult pendente = goAsync();
        new Thread(new Runnable() { public void run() {
            try { verificar(ctx); } catch (Exception ignored) {}
            finally { if (pendente != null) pendente.finish(); }
        }}, "konex-update-auto").start();
    }

    private void verificar(Context ctx) {
        SharedPreferences p = prefs(ctx);
        long last = p.getLong("update_last_check", 0);
        // 2x/dia com folga pro alarme inexato não pular uma rodada.
        if (System.currentTimeMillis() - last < 10L * 3600 * 1000) return;
        if (!temInternet(ctx)) return;
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(REPO_API).openConnection();
            c.setConnectTimeout(8000); c.setReadTimeout(8000);
            c.setRequestProperty("Accept", "application/vnd.github+json");
            c.setRequestProperty("User-Agent", "KONEX/" + versao(ctx) + " (Android)");
            if (c.getResponseCode() != 200) return;
            BufferedReader r = new BufferedReader(new InputStreamReader(c.getInputStream(), "UTF-8"));
            StringBuilder sb = new StringBuilder(); String linha;
            while ((linha = r.readLine()) != null) sb.append(linha);
            r.close();
            org.json.JSONObject j = new org.json.JSONObject(sb.toString());
            String[] best = bestAsset(j);
            p.edit().putLong("update_last_check", System.currentTimeMillis()).apply();
            if (best != null && compareVersions(best[0], versao(ctx)) > 0) {
                p.edit().putString("update_avail_version", best[0])
                        .putString("update_avail_url", best[1])
                        .putString("update_avail_name", best[2])
                        .putLong("update_avail_size", Long.parseLong(best[3]))
                        .putString("update_avail_body", j.optString("body", ""))
                        .apply();
                notificar(ctx, p, best[0]);
            } else if (best != null) {
                p.edit().remove("update_avail_version").remove("update_avail_url")
                        .remove("update_avail_name").remove("update_avail_size")
                        .remove("update_avail_body").apply();
            }
        } catch (Exception ignored) {}
    }

    // Asset oficial: KONEX.v0.30.apk (a release é marcada -teste no
    // título; o nome do arquivo fica limpo pro comparador de versão).
    static String[] bestAsset(org.json.JSONObject j) {
        org.json.JSONArray assets = j.optJSONArray("assets");
        String[] best = null;
        if (assets == null) return null;
        for (int i = 0; i < assets.length(); i++) {
            org.json.JSONObject a = assets.optJSONObject(i);
            if (a == null) continue;
            String name = a.optString("name", "");
            if (!name.toLowerCase(Locale.US).endsWith(".apk")) continue;
            Matcher m = Pattern.compile("(?i)^KONEX\\.v(\\d+\\.\\d+(?:\\.\\d+)?)\\.apk$")
                    .matcher(name);
            if (!m.find()) continue;
            String ver = m.group(1);
            String url = a.optString("browser_download_url", "");
            if (url.isEmpty()) continue;
            if (best == null || compareVersions(ver, best[0]) > 0)
                best = new String[]{ver, url, name, String.valueOf(a.optLong("size", 0))};
        }
        return best;
    }

    private boolean temInternet(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager)
                    ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            Network n = cm.getActiveNetwork();
            if (n == null) return false;
            NetworkCapabilities cap = cm.getNetworkCapabilities(n);
            return cap != null && cap.hasCapability(
                    NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Exception e) { return false; }
    }

    private void notificar(Context ctx, SharedPreferences p, String ver) {
        try {
            if (ver.equals(p.getString("update_notified_version", ""))) return;
            if (Build.VERSION.SDK_INT >= 33 && ctx.checkSelfPermission(
                    "android.permission.POST_NOTIFICATIONS")
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) return;
            NotificationManager nm = (NotificationManager)
                    ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null || !nm.areNotificationsEnabled()) return;
            String canalId = "konex_atualizacao";
            if (Build.VERSION.SDK_INT >= 26 && nm.getNotificationChannel(canalId) == null)
                nm.createNotificationChannel(new NotificationChannel(
                        canalId, "Atualização do KONEX",
                        NotificationManager.IMPORTANCE_DEFAULT));
            Intent abrir = new Intent(ctx, MainActivity.class);
            abrir.putExtra("openUpdate", true);
            abrir.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = PendingIntent.getActivity(ctx, 47772, abrir, flags);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(ctx, canalId) : new Notification.Builder(ctx);
            b.setSmallIcon(R.drawable.logo_app)
                    .setContentTitle("KONEX v" + ver + "-teste disponível")
                    .setContentText("Protótipo em testes. Toque para abrir e atualizar quando quiser.")
                    .setContentIntent(pi).setAutoCancel(true);
            nm.notify(47773, b.build());
            p.edit().putString("update_notified_version", ver).apply();
        } catch (Exception ignored) {}
    }

    static String versao(Context ctx) {
        try { return ctx.getPackageManager()
                .getPackageInfo(ctx.getPackageName(), 0).versionName; }
        catch (Exception e) { return "0"; }
    }
    static int[] parseVersion(String v) {
        if (v == null) return new int[]{0};
        String t = v.trim();
        if (t.startsWith("v") || t.startsWith("V")) t = t.substring(1);
        int dash = t.indexOf('-'); if (dash >= 0) t = t.substring(0, dash);
        String[] parts = t.split("\\.");
        int[] out = new int[Math.max(1, parts.length)];
        for (int i = 0; i < parts.length; i++) {
            try { out[i] = Integer.parseInt(parts[i].replaceAll("[^0-9]", "")); }
            catch (Exception e) { out[i] = 0; }
        }
        return out;
    }
    static int compareVersions(String a, String b) {
        int[] x = parseVersion(a), y = parseVersion(b);
        int n = Math.max(x.length, y.length);
        for (int i = 0; i < n; i++) {
            int xi = i < x.length ? x[i] : 0, yi = i < y.length ? y[i] : 0;
            if (xi != yi) return xi < yi ? -1 : 1;
        }
        return 0;
    }
}
