package com.kalender.falak;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProvider;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.RemoteViews;

import org.json.JSONObject;

import java.util.Calendar;
import java.util.Locale;

public class FalakWidgetProvider extends AppWidgetProvider {

    public static final String PREFS_NAME = "kalender_falak_widget_prefs";
    public static final String KEY_PAYLOAD = "widget_json_payload";
    public static final String ACTION_REFRESH = "com.kalender.falak.ACTION_REFRESH_WIDGET";
    public static final String EXTRA_OPEN_TAB = "open_tab";

    @Override
    public void onUpdate(Context context, AppWidgetManager appWidgetManager, int[] appWidgetIds) {
        for (int appWidgetId : appWidgetIds) {
            updateAppWidget(context, appWidgetManager, appWidgetId);
        }
        ensureBackgroundSchedules(context);
    }

    @Override
    public void onAppWidgetOptionsChanged(Context context, AppWidgetManager appWidgetManager, int appWidgetId, Bundle newOptions) {
        super.onAppWidgetOptionsChanged(context, appWidgetManager, appWidgetId, newOptions);
        updateAppWidget(context, appWidgetManager, appWidgetId);
        ensureBackgroundSchedules(context);
    }

    @Override
    public void onEnabled(Context context) {
        super.onEnabled(context);
        updateAllWidgets(context);
        ensureBackgroundSchedules(context);
    }

    @Override
    public void onDisabled(Context context) {
        super.onDisabled(context);
        cancelRefresh(context);
        FalakWidgetJobService.cancelWatchdog(context);
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        super.onReceive(context, intent);
        String action = intent != null ? intent.getAction() : null;
        if (ACTION_REFRESH.equals(action)
                || Intent.ACTION_BOOT_COMPLETED.equals(action)
                || "android.intent.action.QUICKBOOT_POWERON".equals(action)
                || Intent.ACTION_MY_PACKAGE_REPLACED.equals(action)
                || Intent.ACTION_USER_PRESENT.equals(action)
                || Intent.ACTION_TIME_CHANGED.equals(action)
                || Intent.ACTION_TIMEZONE_CHANGED.equals(action)
                || Intent.ACTION_DATE_CHANGED.equals(action)) {
            updateAllWidgets(context);
            ensureBackgroundSchedules(context);
        }
    }

    public static void ensureBackgroundSchedules(Context context) {
        scheduleNextRefresh(context);
        FalakWidgetJobService.scheduleWatchdog(context);
    }

    public static void updateAllWidgets(Context context) {
        AppWidgetManager mgr = AppWidgetManager.getInstance(context);
        ComponentName cn = new ComponentName(context, FalakWidgetProvider.class);
        int[] ids = mgr.getAppWidgetIds(cn);
        if (ids != null && ids.length > 0) {
            for (int id : ids) {
                updateAppWidget(context, mgr, id);
            }
        }
    }

    private static void scheduleNextRefresh(Context context) {
        try {
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(context, FalakWidgetProvider.class);
            i.setAction(ACTION_REFRESH);
            PendingIntent pi = PendingIntent.getBroadcast(
                    context, 1001, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

            long now = System.currentTimeMillis();
            long nextMinuteBoundary = ((now / 60_000L) + 1L) * 60_000L + 150L;

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                if (am.canScheduleExactAlarms()) {
                    am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextMinuteBoundary, pi);
                } else {
                    am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextMinuteBoundary, pi);
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextMinuteBoundary, pi);
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, nextMinuteBoundary, pi);
            }
        } catch (Exception ignored) {
        }
    }

    private static void cancelRefresh(Context context) {
        try {
            AlarmManager am = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(context, FalakWidgetProvider.class);
            i.setAction(ACTION_REFRESH);
            PendingIntent pi = PendingIntent.getBroadcast(
                    context, 1001, i,
                    PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
            am.cancel(pi);
        } catch (Exception ignored) {
        }
    }

    static void updateAppWidget(Context context, AppWidgetManager mgr, int appWidgetId) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String raw = prefs.getString(KEY_PAYLOAD, null);

        String todayIso = FalakMiniCalc.getTodayIso();
        // Default lokasi: Sarang, Rembang (6°44' LS, 111°40' BT • WIB)
        String location = "Sarang, Rembang";
        double latDeg = -(6.0 + 44.0 / 60.0);
        double lonDeg = 111.0 + 40.0 / 60.0;
        int tz = 7;
        String zonaStr = "WIB";
        boolean isWis = false;
        String unitLabel = "WIB";
        double korTotalHours = 0.0;
        int hijriCorr = 0;

        double hSubuh = -19.0;
        double hMaghrib = -(1.0 + 13.0 / 60.0);
        double hIsya = -18.0;
        int ihtSub = 120, ihtDzu = 120, ihtAsh = 120, ihtMag = 120, ihtIsy = 120;

        String hijriStr = null;
        String masehiStr = null;
        int[] prayerSecs = new int[5];
        String[] prayerStrs = new String[5];
        boolean usedSyncedToday = false;

        String agendaTitle = "";
        String agendaTime = "";
        String agendaDayLabel = "";
        String agendaDateIso = "";

        if (raw != null && !raw.isEmpty()) {
            try {
                JSONObject j = new JSONObject(raw);
                location = j.optString("location", location);
                latDeg = j.optDouble("latDeg", latDeg);
                lonDeg = j.optDouble("lonDeg", lonDeg);
                tz = j.optInt("tz", tz);
                zonaStr = j.optString("zonaStr", tz == 7 ? "WIB" : (tz == 8 ? "WITA" : "WIT"));
                isWis = "wis".equals(j.optString("mode", "zona"));
                unitLabel = isWis ? "WIS" : zonaStr;
                korTotalHours = j.optDouble("korTotalHours", 0.0);
                hijriCorr = j.optInt("hijriCorr", 0);

                hSubuh = j.optDouble("hSubuh", hSubuh);
                hMaghrib = j.optDouble("hMaghrib", hMaghrib);
                hIsya = j.optDouble("hIsya", hIsya);
                ihtSub = j.optInt("ihtSub", 120);
                ihtDzu = j.optInt("ihtDzu", 120);
                ihtAsh = j.optInt("ihtAsh", 120);
                ihtMag = j.optInt("ihtMag", 120);
                ihtIsy = j.optInt("ihtIsy", 120);

                agendaTitle = j.optString("nearestAgendaTitle", "");
                agendaTime = j.optString("nearestAgendaTime", "");
                agendaDayLabel = j.optString("nearestAgendaDayLabel", "");
                agendaDateIso = j.optString("nearestAgendaDateIso", "");

                if (todayIso.equals(j.optString("dateIso", ""))) {
                    hijriStr = j.optString("hijriStr", null);
                    masehiStr = j.optString("masehiStr", null);
                    prayerSecs[0] = j.optInt("subuhSec", 0);
                    prayerSecs[1] = j.optInt("dzuhurSec", 0);
                    prayerSecs[2] = j.optInt("asharSec", 0);
                    prayerSecs[3] = j.optInt("maghribSec", 0);
                    prayerSecs[4] = j.optInt("isyaSec", 0);

                    prayerStrs[0] = j.optString("subuhStr", FalakMiniCalc.formatHHMM(prayerSecs[0], isWis, korTotalHours));
                    prayerStrs[1] = j.optString("dzuhurStr", FalakMiniCalc.formatHHMM(prayerSecs[1], isWis, korTotalHours));
                    prayerStrs[2] = j.optString("asharStr", FalakMiniCalc.formatHHMM(prayerSecs[2], isWis, korTotalHours));
                    prayerStrs[3] = j.optString("maghribStr", FalakMiniCalc.formatHHMM(prayerSecs[3], isWis, korTotalHours));
                    prayerStrs[4] = j.optString("isyaStr", FalakMiniCalc.formatHHMM(prayerSecs[4], isWis, korTotalHours));
                    usedSyncedToday = (prayerSecs[1] > 0);
                }
            } catch (Exception ignored) {
            }
        }

        if (!usedSyncedToday) {
            FalakMiniCalc.DayData calc = FalakMiniCalc.computeToday(
                    latDeg, lonDeg, tz, hijriCorr,
                    hSubuh, hMaghrib, hIsya,
                    ihtSub, ihtDzu, ihtAsh, ihtMag, ihtIsy);
            hijriStr = calc.hijriStr;
            masehiStr = calc.masehiStr;
            korTotalHours = calc.korTotalHours;
            prayerSecs[0] = calc.subuhSec;
            prayerSecs[1] = calc.dzuhurSec;
            prayerSecs[2] = calc.asharSec;
            prayerSecs[3] = calc.maghribSec;
            prayerSecs[4] = calc.isyaSec;
            for (int i = 0; i < 5; i++) {
                prayerStrs[i] = FalakMiniCalc.formatHHMM(prayerSecs[i], isWis, korTotalHours);
            }
        }

        Calendar now = Calendar.getInstance();
        int nowSec = now.get(Calendar.HOUR_OF_DAY) * 3600
                + now.get(Calendar.MINUTE) * 60
                + now.get(Calendar.SECOND);

        String[] namesUpper = {"SUBUH", "DZUHUR", "ASHAR", "MAGHRIB", "ISYA'"};
        int nextIdx = -1;
        int diffSec = 0;
        for (int i = 0; i < 5; i++) {
            if (prayerSecs[i] > nowSec) {
                nextIdx = i;
                diffSec = prayerSecs[i] - nowSec;
                break;
            }
        }
        String nextHeader;
        if (nextIdx == -1) {
            diffSec = (86400 - nowSec) + prayerSecs[0];
            nextHeader = "MENUJU SUBUH BESOK • " + prayerStrs[0];
        } else {
            nextHeader = "MENUJU " + namesUpper[nextIdx] + " • " + prayerStrs[nextIdx];
        }

        RemoteViews views = new RemoteViews(context.getPackageName(), R.layout.widget_falak);

        // TextClock OS-driven real-time untuk KEDUANYA: Zona Waktu (24j) maupun WIS (12j via custom GMT offset)
        if (isWis) {
            int wisOffsetMin = (int) Math.round((tz - korTotalHours) * 60.0);
            String sign = wisOffsetMin >= 0 ? "+" : "-";
            int absMin = Math.abs(wisOffsetMin);
            int offH = Math.min(23, absMin / 60);
            int offM = absMin % 60;
            String wisTzId = String.format(Locale.US, "GMT%s%02d:%02d", sign, offH, offM);
            views.setString(R.id.tcWidgetClock, "setTimeZone", wisTzId);
            views.setCharSequence(R.id.tcWidgetClock, "setFormat12Hour", "hh:mm");
            views.setCharSequence(R.id.tcWidgetClock, "setFormat24Hour", "hh:mm");
        } else {
            String stdTzId = (tz == 7) ? "Asia/Jakarta"
                    : (tz == 8 ? "Asia/Makassar"
                    : (tz == 9 ? "Asia/Jayapura" : String.format(Locale.US, "GMT%+03d:00", tz)));
            views.setString(R.id.tcWidgetClock, "setTimeZone", stdTzId);
            views.setCharSequence(R.id.tcWidgetClock, "setFormat12Hour", "HH:mm");
            views.setCharSequence(R.id.tcWidgetClock, "setFormat24Hour", "HH:mm");
        }
        views.setTextViewText(R.id.tvWidgetZone, unitLabel);

        // Next prayer & big countdown
        views.setTextViewText(R.id.tvWidgetNextHeader, nextHeader);
        views.setTextViewText(R.id.tvWidgetCountdown, FalakMiniCalc.formatCountdownWidget(diffSec));

        // 5-prayer strip (displayed when widget height is resized taller)
        views.setTextViewText(R.id.tvWSubuh, prayerStrs[0]);
        views.setTextViewText(R.id.tvWDzuhur, prayerStrs[1]);
        views.setTextViewText(R.id.tvWAshar, prayerStrs[2]);
        views.setTextViewText(R.id.tvWMaghrib, prayerStrs[3]);
        views.setTextViewText(R.id.tvWIsya, prayerStrs[4]);

        // Location & Date combined
        views.setTextViewText(R.id.tvWidgetLocation, location);
        String shortM = FalakMiniCalc.shortenMasehi(masehiStr);
        String shortH = FalakMiniCalc.shortenHijri(hijriStr);
        views.setTextViewText(R.id.tvWidgetDateCombined, shortM + " • " + shortH);

        // Nearest Agenda (skip if date already in the past)
        boolean agendaStillValid = agendaTitle != null && !agendaTitle.isEmpty()
                && (agendaDateIso == null || agendaDateIso.isEmpty() || agendaDateIso.compareTo(todayIso) >= 0);

        if (agendaStillValid) {
            String agLine = (agendaTime != null && !agendaTime.isEmpty())
                    ? ("Agenda " + agendaTime + " • " + agendaTitle)
                    : ("Agenda • " + agendaTitle);
            views.setTextViewText(R.id.tvWidgetAgendaText, agLine);
            views.setTextViewText(R.id.tvWidgetAgendaTag, agendaDayLabel != null ? agendaDayLabel : "");
        } else {
            views.setTextViewText(R.id.tvWidgetAgendaText, "Belum ada agenda terdekat");
            views.setTextViewText(R.id.tvWidgetAgendaTag, "");
        }

        // Adaptasi layout berdasarkan ukuran tinggi & lebar widget yang diatur pengguna
        Bundle opts = mgr.getAppWidgetOptions(appWidgetId);
        int maxH = opts != null ? opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 110) : 110;
        int minH = opts != null ? opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110) : 110;
        int minW = opts != null ? opts.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 250) : 250;
        int effH = maxH > 0 ? maxH : minH;

        if (effH > 0 && effH < 88) {
            // Mode ringkas 1 baris tinggi
            views.setViewVisibility(R.id.vWidgetDivider, View.GONE);
            views.setViewVisibility(R.id.boxWidgetPrayerRow5, View.GONE);
            views.setViewVisibility(R.id.boxWidgetAgenda, View.GONE);
        } else if (effH >= 150) {
            // Mode tinggi (3+ baris): tampilkan jadwal 5 sholat + agenda
            views.setViewVisibility(R.id.vWidgetDivider, View.VISIBLE);
            views.setViewVisibility(R.id.boxWidgetPrayerRow5, View.VISIBLE);
            views.setViewVisibility(R.id.boxWidgetAgenda, View.VISIBLE);
        } else {
            // Mode standar 2 baris
            views.setViewVisibility(R.id.vWidgetDivider, View.VISIBLE);
            views.setViewVisibility(R.id.boxWidgetPrayerRow5, View.GONE);
            views.setViewVisibility(R.id.boxWidgetAgenda, View.VISIBLE);
        }

        if (minW > 0 && minW < 210) {
            views.setViewVisibility(R.id.tvWidgetDateCombined, View.GONE);
        } else {
            views.setViewVisibility(R.id.tvWidgetDateCombined, View.VISIBLE);
        }

        // Tap intents: Root/Clock -> Kalender, Prayer -> Waktu Sholat, Agenda -> Agenda
        views.setOnClickPendingIntent(R.id.widgetRoot, makeOpenTabIntent(context, "kalender", 2001));
        views.setOnClickPendingIntent(R.id.boxWidgetClock, makeOpenTabIntent(context, "kalender", 2002));
        views.setOnClickPendingIntent(R.id.boxWidgetPrayer, makeOpenTabIntent(context, "sholat", 2003));
        views.setOnClickPendingIntent(R.id.boxWidgetPrayerRow5, makeOpenTabIntent(context, "sholat", 2006));
        views.setOnClickPendingIntent(R.id.boxWidgetAgenda, makeOpenTabIntent(context, "agenda", 2004));

        // Tap refresh button -> Immediate refresh + re-arm schedules
        Intent refreshIntent = new Intent(context, FalakWidgetProvider.class);
        refreshIntent.setAction(ACTION_REFRESH);
        PendingIntent refreshPi = PendingIntent.getBroadcast(
                context, 2005, refreshIntent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        views.setOnClickPendingIntent(R.id.btnWidgetRefresh, refreshPi);

        mgr.updateAppWidget(appWidgetId, views);
    }

    private static PendingIntent makeOpenTabIntent(Context context, String tabId, int reqCode) {
        Intent i = new Intent(context, MainActivity.class);
        i.putExtra(EXTRA_OPEN_TAB, tabId);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        return PendingIntent.getActivity(
                context, reqCode, i,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }
}
