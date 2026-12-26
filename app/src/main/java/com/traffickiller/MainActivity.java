package com.traffickiller;

import android.app.Activity;
import android.content.Intent;
import static com.traffickiller.DownloadService.formatSpeed;
import static com.traffickiller.DownloadService.formatSize;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.View;
import android.widget.*;

public class MainActivity extends Activity {

    private Spinner serverSpinner;
    private EditText customUrlInput;
    private EditText maxTrafficInput;
    private TextView tvThreadCount;
    private Button btnToggle;
    private TextView tvSpeed, tvTotal, tvTime, tvError;
    private Switch swFloatWindow;
    private SpeedChartView speedChart;

    private int threadCount = 8;
    private boolean syncing;
    private final Runnable render = this::updateUI;

    private static final String[] SERVER_NAMES = {
        "百度 CDN", "腾讯云镜像", "华为云镜像", "网易镜像", "火山引擎镜像", "自定义地址..."
    };

    private static final String[] SERVER_URLS = {
        "https://issuecdn.baidupcs.com/issue/netdisk/apk/BaiduNetdiskSetup_wap_share.apk",
        "https://mirrors.cloud.tencent.com/ubuntu/dists/jammy/universe/binary-amd64/Packages.xz",
        "https://mirrors.huaweicloud.com/ubuntu/dists/jammy/universe/binary-amd64/Packages.xz",
        "https://mirrors.163.com/ubuntu/dists/jammy/universe/binary-amd64/Packages.xz",
        "https://mirrors.volces.com/ubuntu/dists/jammy/universe/binary-amd64/Packages.xz",
        null
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        initViews();
        if (savedInstanceState != null) threadCount = savedInstanceState.getInt("threads", 8);
        changeThread(0);
        swFloatWindow.setSaveEnabled(false);
        Switch transparent = findViewById(R.id.swTransparentDot);
        transparent.setChecked(DownloadService.transparentDot(this));
        transparent.setOnCheckedChangeListener((v, enabled) ->
                DownloadService.setTransparentDot(this, enabled));
        setupListeners();
    }

    private void initViews() {
        serverSpinner = findViewById(R.id.serverSpinner);
        customUrlInput = findViewById(R.id.customUrlInput);
        maxTrafficInput = findViewById(R.id.maxTrafficInput);
        tvThreadCount = findViewById(R.id.tvThreadCount);
        btnToggle = findViewById(R.id.btnToggle);
        tvSpeed = findViewById(R.id.tvSpeed);
        tvTotal = findViewById(R.id.tvTotal);
        tvError = findViewById(R.id.tvError);
        tvTime = findViewById(R.id.tvTime);
        swFloatWindow = findViewById(R.id.swFloatWindow);
        speedChart = findViewById(R.id.speedChart);

        // 设置 Spinner
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
            android.R.layout.simple_spinner_item, SERVER_NAMES);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        serverSpinner.setAdapter(adapter);

        // Spinner 选择事件：自定义时显示输入框
        serverSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position == SERVER_NAMES.length - 1) {
                    customUrlInput.setVisibility(View.VISIBLE);
                } else {
                    customUrlInput.setVisibility(View.GONE);
                }
            }
            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
        // 默认隐藏自定义输入框
        customUrlInput.setVisibility(View.GONE);

    }

    private void setupListeners() {
        findViewById(R.id.btnThreadMinus).setOnClickListener(v -> changeThread(-1));
        findViewById(R.id.btnThreadPlus).setOnClickListener(v -> changeThread(1));
        btnToggle.setOnClickListener(v -> toggleRun());
        swFloatWindow.setOnCheckedChangeListener((buttonView, isChecked) -> {
            if (syncing) return;
            if (isChecked) {
                requestFloatPermission();
            } else {
                DownloadService.hideFloatWindow();
            }
        });
    }

    private void changeThread(int delta) {
        threadCount = Math.max(1, Math.min(64, threadCount + delta));
        tvThreadCount.setText(String.valueOf(threadCount));
    }

    private String getSelectedUrl() {
        int pos = serverSpinner.getSelectedItemPosition();
        if (pos < 0 || pos >= SERVER_URLS.length) return null;

        if (SERVER_URLS[pos] == null) {
            // 自定义地址
            String url = customUrlInput.getText().toString().trim();
            if (TrafficBudget.validUrl(url)) return url;
            Toast.makeText(this, "请输入有效的下载地址", Toast.LENGTH_SHORT).show();
            return null;
        }
        return SERVER_URLS[pos];
    }

    private void toggleRun() {
        if (DownloadService.isRunning()) {
            btnToggle.setEnabled(false);
            if (!stopService(new Intent(this, DownloadService.class))) updateUI();
            return;
        }
        String url = getSelectedUrl();
        if (url == null) return;
        long limit;
        try {
            limit = TrafficBudget.parseLimit(maxTrafficInput.getText().toString());
        } catch (IllegalArgumentException | ArithmeticException e) {
            maxTrafficInput.setError("请输入有效的 GB 数值，留空或填 0 表示不限制");
            return;
        }
        Intent intent = new Intent(this, DownloadService.class);
        intent.putExtra("url", url);
        intent.putExtra("threads", threadCount);
        intent.putExtra("maxTraffic", limit);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }

        btnToggle.setEnabled(false);
        speedChart.clear();
    }

    private void updateUI() {
        boolean running = DownloadService.isRunning();
        serverSpinner.setEnabled(!running);
        customUrlInput.setEnabled(!running);
        String error = DownloadService.getError();
        boolean retrying = DownloadService.isReconnecting();
        tvError.setVisibility(error == null && !retrying ? View.GONE : View.VISIBLE);
        if (retrying) tvError.setText(R.string.reconnecting);
        else if (error != null) tvError.setText(getString(R.string.download_error, error));
        btnToggle.setEnabled(true);
        btnToggle.setText(running ? R.string.stop_test : R.string.start_test);
        btnToggle.setBackgroundTintList(android.content.res.ColorStateList.valueOf(
                running ? 0xFFDC2626 : 0xFF7C3AED));
        syncing = true;
        swFloatWindow.setChecked(DownloadService.isFloatShowing());
        syncing = false;
        long speed = DownloadService.getCurrentSpeed();
        tvSpeed.setText(formatSpeed(speed));
        tvTotal.setText(formatSize(DownloadService.getTotalBytes()));
        tvTime.setText(formatTime(DownloadService.getElapsedTime()));
        if (running) speedChart.add(speed, DownloadService.getElapsedTime());
    }

    private String formatTime(long ms) {
        long s = ms / 1000;
        long m = s / 60;
        long h = m / 60;
        if (h > 0) return String.format(java.util.Locale.getDefault(), "%02d:%02d:%02d", h, m % 60, s % 60);
        return String.format(java.util.Locale.getDefault(), "%02d:%02d", m, s);
    }

    private void requestFloatPermission() {
        if (!Settings.canDrawOverlays(this)) {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivityForResult(intent, 1001);
        } else {
            DownloadService.showFloatWindow(this);
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == 1001) {
            if (Settings.canDrawOverlays(this)) {
                DownloadService.showFloatWindow(this);
            } else {
                swFloatWindow.setChecked(false);
                Toast.makeText(this, "需要悬浮窗权限才能显示", Toast.LENGTH_SHORT).show();
            }
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        state.putInt("threads", threadCount);
        super.onSaveInstanceState(state);
    }

    @Override
    protected void onStart() {
        super.onStart();
        DownloadService.addListener(render);
        updateUI();
    }

    @Override
    protected void onStop() {
        DownloadService.removeListener(render);
        super.onStop();
    }
}
