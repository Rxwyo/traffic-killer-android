package com.traffickiller;

import android.app.*;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.os.*;
import android.net.ConnectivityManager;
import android.net.Network;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicInteger;
import android.view.*;
import android.widget.*;

import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.io.InputStream;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import android.util.Log;
import java.lang.ref.WeakReference;
import java.util.HashSet;

public class DownloadService extends Service {

    private static boolean sRunning;
    private static TrafficBudget budget = new TrafficBudget(0);
    private static long speed, started, elapsed;
    private static String error;
    private int workers;
    private final AtomicInteger retryingWorkers = new AtomicInteger();
    private static boolean reconnecting;
    static boolean isReconnecting() { return reconnecting; }

    private final Object networkSignal = new Object();
    private ConnectivityManager connectivity;
    private final ConnectivityManager.NetworkCallback callback = new ConnectivityManager.NetworkCallback() {
        @Override public void onAvailable(Network network) {
            synchronized (networkSignal) { networkSignal.notifyAll(); }
        }
    };
    private String lastFailure;

    static String getError() { return error; }
    private static final Set<Runnable> listeners = new HashSet<>();
    private final Set<HttpURLConnection> connections = ConcurrentHashMap.newKeySet();

    static void addListener(Runnable callback) { listeners.add(callback); }
    static void removeListener(Runnable callback) { listeners.remove(callback); }

    private static void refresh() {
        View sFloatView = overlay.get();
        if (sFloatView != null && sFloatView.findViewById(R.id.floatDetails).getVisibility() == View.VISIBLE) {
            ((TextView) sFloatView.findViewById(R.id.tvFloatSpeed)).setText(reconnecting ? sFloatView.getResources().getString(R.string.reconnecting) : sFloatView.getResources().getString(R.string.overlay_speed, formatSpeed(speed)));
            ((TextView) sFloatView.findViewById(R.id.tvFloatTotal)).setText(sFloatView.getResources().getString(R.string.overlay_total, formatSize(budget.total())));
        }
        for (Runnable listener : listeners) listener.run();
    }

    // 悬浮窗
    private static WindowManager sWindowManager;
    private static WeakReference<View> overlay = new WeakReference<>(null);

    // 下载线程
    private List<Thread> downloadThreads = new ArrayList<>();
    private Handler uiHandler;

    // 通知
    private static final int NOTIFICATION_ID = 1001;
    private NotificationManager notificationManager;

    // ===== 公共静态方法 =====

    public static boolean isRunning() { return sRunning; }
    public static long getTotalBytes() { return budget.total(); }
    public static long getCurrentSpeed() { return speed; }
    public static long getElapsedTime() { return sRunning ? SystemClock.elapsedRealtime() - started : elapsed; }
    public static boolean isFloatShowing() { return overlay.get() != null; }

    private static final float DOT_OPACITY = 0.15f;
    private static final String DOT_SETTING = "transparent_dot_85";

    static boolean transparentDot(Context context) {
        return context.getSharedPreferences("overlay", MODE_PRIVATE).getBoolean(DOT_SETTING, true);
    }

    static void setTransparentDot(Context context, boolean enabled) {
        context.getSharedPreferences("overlay", MODE_PRIVATE).edit().putBoolean(DOT_SETTING, enabled).apply();
        View root = overlay.get();
        if (root != null) root.findViewById(R.id.floatDot).setAlpha(enabled ? DOT_OPACITY : 1f);
    }

    public static void showFloatWindow(Context caller) {
        Context context = caller.getApplicationContext();
        if (isFloatShowing()) return;
        try {
            sWindowManager = (WindowManager) context.getSystemService(Context.WINDOW_SERVICE);
            LayoutInflater inflater = LayoutInflater.from(context);
            View sFloatView = inflater.inflate(R.layout.layout_float, new FrameLayout(context), false);

            if (Build.VERSION.SDK_INT >= 29) sFloatView.setForceDarkAllowed(false);
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                Build.VERSION.SDK_INT >= Build.VERSION_CODES.O ?
                    WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY :
                    WindowManager.LayoutParams.TYPE_PHONE,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT
            );
            params.gravity = Gravity.TOP | Gravity.START;
            params.x = 0;
            params.y = 200;

            View dot = sFloatView.findViewById(R.id.floatDot);
            dot.setAlpha(transparentDot(context) ? DOT_OPACITY : 1f);
            View details = sFloatView.findViewById(R.id.floatDetails);
            sFloatView.setOnClickListener(v -> {
                boolean expand = dot.getVisibility() == View.VISIBLE;
                dot.setVisibility(expand ? View.GONE : View.VISIBLE);
                details.setVisibility(expand ? View.VISIBLE : View.GONE);
                v.setContentDescription(context.getString(expand
                        ? R.string.collapse_overlay : R.string.expand_overlay));
                if (expand) refresh();
            });
            setupDrag(sFloatView, params);

            // 关闭按钮
            sFloatView.findViewById(R.id.btnFloatClose).setOnClickListener(v -> hideFloatWindow());

            sWindowManager.addView(sFloatView, params);
            overlay = new WeakReference<>(sFloatView);

        } catch (RuntimeException e) {
            Log.w("TrafficKiller", "无法显示悬浮窗", e);
            hideFloatWindow();
            return;
        }
        refresh();
    }

    static void hideFloatWindow() {
        View sFloatView = overlay.get();
        if (sFloatView != null && sWindowManager != null) {
            try { sWindowManager.removeView(sFloatView); } catch (IllegalArgumentException ignored) {}
        }
        sWindowManager = null;
        overlay.clear();
        refresh();
    }

    static String formatSpeed(long bps) {
        if (bps < 1024) return bps + " B/s";
        if (bps < 1048576) return String.format(java.util.Locale.getDefault(), "%.1f KB/s", bps / 1024.0);
        return String.format(java.util.Locale.getDefault(), "%.1f MB/s", bps / 1048576.0);
    }

    static String formatSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1048576) return String.format(java.util.Locale.getDefault(), "%.1f KB", bytes / 1024.0);
        if (bytes < 1073741824) return String.format(java.util.Locale.getDefault(), "%.1f MB", bytes / 1048576.0);
        return String.format(java.util.Locale.getDefault(), "%.2f GB", bytes / 1073741824.0);
    }

    private static void setupDrag(View view, WindowManager.LayoutParams params) {
        view.setOnTouchListener(new View.OnTouchListener() {
            final int slop = ViewConfiguration.get(view.getContext()).getScaledTouchSlop();
            float downX, downY;
            int startX, startY;
            boolean dragging;

            public boolean onTouch(View v, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downX = event.getRawX();
                        downY = event.getRawY();
                        startX = params.x;
                        startY = params.y;
                        dragging = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        float dx = event.getRawX() - downX;
                        float dy = event.getRawY() - downY;
                        if (!dragging && dx * dx + dy * dy <= slop * slop) return true;
                        dragging = true;
                        params.x = Math.max(0, startX + Math.round(dx));
                        params.y = Math.max(0, startY + Math.round(dy));
                        sWindowManager.updateViewLayout(v, params);
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!dragging) v.performClick();
                        return true;
                    default:
                        return false;
                }
            }
        });
    }

    // ===== Service 生命周期 =====

    @Override
    public void onCreate() {
        super.onCreate();
        notificationManager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        createNotificationChannel();
        uiHandler = new Handler(Looper.getMainLooper());
        connectivity = getSystemService(ConnectivityManager.class);
        try {
            connectivity.registerDefaultNetworkCallback(callback);
        } catch (RuntimeException e) {
            connectivity = null; // 回调不可用时仍然按退避间隔重试
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (sRunning) return START_NOT_STICKY;
        String url = intent == null ? null : intent.getStringExtra("url");
        if (!TrafficBudget.validUrl(url) || intent.getLongExtra("maxTraffic", 0) < 0) {
            stopSelf(startId);
            return START_NOT_STICKY;
        }
        startForeground(NOTIFICATION_ID, buildNotification("准备中...", "正在连接服务器"));
        budget = new TrafficBudget(intent.getLongExtra("maxTraffic", 0));
        error = lastFailure = null;
        sRunning = true;
        speed = elapsed = lastSpeedBytes = 0;
        started = lastSpeedTime = SystemClock.elapsedRealtime();
        int threads = Math.max(1, Math.min(64, intent.getIntExtra("threads", 8)));
        workers = threads;
        TrafficBudget session = budget;
        for (int i = 0; i < threads; i++) {
            Thread t = new Thread(() -> {
                String failure = downloadLoop(url, session);
                uiHandler.post(() -> {
                    if (!sRunning || budget != session) return;
                    if (failure != null) lastFailure = failure;
                    if (--workers == 0 || session.stopped()) {
                        if (!session.stopped()) error = lastFailure;
                        stopSelf();
                    }
                });
            }, "DL-" + i);
            downloadThreads.add(t);
            t.start();
        }
        refresh();
        uiHandler.postDelayed(tick, 500);
        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }

    @Override
    public void onDestroy() {
        if (connectivity != null) connectivity.unregisterNetworkCallback(callback);
        reconnecting = false;
        uiHandler.removeCallbacksAndMessages(null);
        if (sRunning) elapsed = getElapsedTime();
        sRunning = false;
        speed = 0;
        budget.stop();
        for (Thread thread : downloadThreads) thread.interrupt();
        downloadThreads.clear();
        if (!connections.isEmpty()) {
            new Thread(() -> {
                for (HttpURLConnection connection : connections) connection.disconnect();
            }, "DL-close").start();
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        refresh();
        super.onDestroy();
    }

    // ===== 通知 =====

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                "download_channel",
                "下载服务",
                NotificationManager.IMPORTANCE_LOW
            );
            channel.setDescription("后台下载服务");
            channel.setShowBadge(false);
            notificationManager.createNotificationChannel(channel);
        }
    }

    private Notification buildNotification(String title, String content) {
        Intent launchIntent = new Intent(this, MainActivity.class);
        PendingIntent pi = PendingIntent.getActivity(this, 0, launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);

        Notification.Builder builder = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, "download_channel") : new Notification.Builder(this);
        return builder.setOnlyAlertOnce(true)
            .setContentTitle(title)
            .setContentText(content)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentIntent(pi)
            .setOngoing(true)
            .build();
    }

    private void updateNotification(String content) {
        notificationManager.notify(NOTIFICATION_ID,
            buildNotification("流量杀手 - 运行中", content));
    }

    // ===== 下载核心 =====

    private long lastSpeedBytes = 0;
    private long lastSpeedTime = 0;

    private String downloadLoop(String url, TrafficBudget session) {
        byte[] buffer = new byte[65536];
        RetryPolicy retry = new RetryPolicy();
        while (!session.stopped()) {
            HttpURLConnection conn = null;
            boolean failed = false;
            try {
                conn = (HttpURLConnection) new URL(url).openConnection();
                connections.add(conn);
                if (session.stopped()) return null;
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(15000);
                conn.setUseCaches(false);
                conn.setRequestProperty("Accept-Encoding", "identity");
                int code = conn.getResponseCode();
                if (RetryPolicy.transientStatus(code) && conn.getHeaderField("Retry-After") == null) {
                    throw new IOException("HTTP " + code);
                }
                if (code != 200 && code != 206) return "HTTP " + code;
                String type = conn.getContentType();
                if (type != null && type.regionMatches(true, 0, "text/html", 0, 9)) {
                    return "节点返回了网页";
                }
                boolean received = false;
                try (InputStream in = conn.getInputStream()) {
                    while (!session.stopped()) {
                        int n = session.read(in, buffer);
                        if (n == 0) return null;
                        if (n < 0) break;
                        received = true;
                        retry.reset();
                    }
                }
                if (!received) return "节点返回空文件";
            } catch (IOException e) {
                if (!RetryPolicy.transientFailure(e)) return "证书验证失败";
                failed = true;
            } catch (RuntimeException e) {
                return "网络连接失败";
            } finally {
                if (conn != null) {
                    connections.remove(conn);
                    conn.disconnect();
                }
            }
            if (session.stopped()) return null;
            try {
                if (failed) {
                    retryingWorkers.incrementAndGet();
                    try {
                        synchronized (networkSignal) {
                            if (!session.stopped()) networkSignal.wait(retry.nextDelayMillis());
                        }
                    } finally {
                        retryingWorkers.decrementAndGet();
                    }
                } else {
                    Thread.sleep(200);
                }
            } catch (InterruptedException e) {
                return null;
            }
        }
        return null;
    }

    private final Runnable tick = new Runnable() {
        private long lastNotification;

        @Override public void run() {
            if (!sRunning) return;
            long now = SystemClock.elapsedRealtime();
            long bytes = budget.total();
            speed = (bytes - lastSpeedBytes) * 1000 / Math.max(1, now - lastSpeedTime);
            reconnecting = speed == 0 && (retryingWorkers.get() > 0 || reconnecting);
            lastSpeedBytes = bytes;
            lastSpeedTime = now;
            refresh();
            if (now - lastNotification >= 2000 && notificationManager.areNotificationsEnabled()) {
                updateNotification(reconnecting ? getString(R.string.reconnecting) : formatSize(bytes) + " | " + formatSpeed(speed));
                lastNotification = now;
            }
            uiHandler.postDelayed(this, 500);
        }
    };
}
