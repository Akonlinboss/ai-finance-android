package com.fyrfid.financebot;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.media.AudioDeviceCallback;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.WebChromeClient;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import com.getcapacitor.BridgeActivity;
import com.getcapacitor.BridgeWebChromeClient;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends BridgeActivity {
    private static final int REQ_MEDIA_PERMS = 1001;
    private AudioManager audioManager;
    private boolean callAudioActive = false;
    private AudioDeviceCallback audioDeviceCallback;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        audioManager = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        ensureMediaPermissions();
    }

    @Override
    public void onStart() {
        super.onStart();
        if (this.bridge != null && this.bridge.getWebView() != null) {
            this.bridge.getWebView().addJavascriptInterface(new AndroidUpdater(), "AndroidUpdater");
            this.bridge.getWebView().addJavascriptInterface(new AndroidAudio(), "AndroidAudio");
            this.bridge.getWebView().setWebChromeClient(new BridgeWebChromeClient(this.bridge) {
                @Override
                public void onPermissionRequest(final PermissionRequest request) {
                    runOnUiThread(() -> request.grant(request.getResources()));
                }
            });
        }
    }

    public class AndroidUpdater {
        @JavascriptInterface
        public String getAppVersion() {
            try {
                PackageInfo pInfo = getPackageManager().getPackageInfo(getPackageName(), 0);
                long code = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                        ? pInfo.getLongVersionCode()
                        : pInfo.versionCode;
                return pInfo.versionName + "|" + code;
            } catch (Exception e) {
                return "1.0|1";
            }
        }

        @JavascriptInterface
        public void downloadAndInstallApk(final String apkUrl) {
            new Thread(() -> {
                try {
                    long ts = System.currentTimeMillis();
                    String freshUrl = apkUrl + (apkUrl.contains("?") ? "&" : "?") + "t=" + ts;
                    URL url = new URL(freshUrl);
                    HttpURLConnection conn = (HttpURLConnection) url.openConnection();
                    conn.setUseCaches(false);
                    conn.setRequestProperty("Cache-Control", "no-cache");
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(60000);
                    conn.connect();
                    if (conn.getResponseCode() != 200) {
                        notifyJs("下载失败：HTTP " + conn.getResponseCode());
                        return;
                    }
                    File[] oldFiles = getCacheDir().listFiles();
                    if (oldFiles != null) {
                        for (File f : oldFiles) {
                            if (f.getName().startsWith("update") && f.getName().endsWith(".apk")) {
                                //noinspection ResultOfMethodCallIgnored
                                f.delete();
                            }
                        }
                    }
                    File outFile = new File(getCacheDir(), "update_" + ts + ".apk");
                    try (InputStream is = conn.getInputStream();
                         FileOutputStream fos = new FileOutputStream(outFile)) {
                        byte[] buf = new byte[8192];
                        int len;
                        while ((len = is.read(buf)) != -1) {
                            fos.write(buf, 0, len);
                        }
                    }
                    Uri apkUri = FileProvider.getUriForFile(
                            MainActivity.this,
                            getPackageName() + ".fileprovider",
                            outFile
                    );
                    Intent intent = new Intent(Intent.ACTION_VIEW);
                    intent.setDataAndType(apkUri, "application/vnd.android.package-archive");
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                    runOnUiThread(() -> {
                        notifyJs("下载完成，正在打开安装界面...");
                        startActivity(intent);
                    });
                } catch (Exception e) {
                    notifyJs("更新出错：" + e.getMessage());
                }
            }).start();
        }

        private void notifyJs(final String msg) {
            if (bridge != null && bridge.getWebView() != null) {
                final String safe = msg.replace("'", "\\'");
                runOnUiThread(() -> bridge.getWebView().evaluateJavascript(
                        "window.__onApkUpdateMsg && window.__onApkUpdateMsg('" + safe + "')", null
                ));
            }
        }
    }

    public class AndroidAudio {
        @JavascriptInterface
        public void setCallAudioMode(final boolean active) {
            runOnUiThread(() -> {
                callAudioActive = active;
                if (audioManager == null) return;
                if (active) {
                    try {
                        ContextCompat.startForegroundService(
                                MainActivity.this,
                                new Intent(MainActivity.this, CallForegroundService.class)
                        );
                    } catch (Exception ignored) {
                    }
                    routeAudioToHeadsetIfAvailable();
                    registerAudioCallbackIfNeeded();
                } else {
                    try {
                        stopService(new Intent(MainActivity.this, CallForegroundService.class));
                    } catch (Exception ignored) {
                    }
                    unregisterAudioCallbackIfNeeded();
                    try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            audioManager.clearCommunicationDevice();
                        } else {
                            audioManager.stopBluetoothSco();
                            audioManager.setBluetoothScoOn(false);
                        }
                        audioManager.setSpeakerphoneOn(false);
                        audioManager.setMode(AudioManager.MODE_NORMAL);
                    } catch (Exception ignored) {
                    }
                }
            });
        }
    }

    private void routeAudioToHeadsetIfAvailable() {
        if (audioManager == null) return;
        try {
            audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                List<AudioDeviceInfo> devices = audioManager.getAvailableCommunicationDevices();
                AudioDeviceInfo preferred = null;
                int[] priority = new int[] {
                        AudioDeviceInfo.TYPE_BLE_HEADSET,
                        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                        AudioDeviceInfo.TYPE_WIRED_HEADSET,
                        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                        AudioDeviceInfo.TYPE_USB_HEADSET
                };
                for (int targetType : priority) {
                    for (AudioDeviceInfo d : devices) {
                        if (d.getType() == targetType) {
                            preferred = d;
                            break;
                        }
                    }
                    if (preferred != null) break;
                }
                if (preferred != null) {
                    audioManager.setCommunicationDevice(preferred);
                    audioManager.setSpeakerphoneOn(false);
                }
            } else {
                AudioDeviceInfo[] outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS);
                boolean hasBt = false;
                for (AudioDeviceInfo d : outputs) {
                    int t = d.getType();
                    if (t == AudioDeviceInfo.TYPE_BLUETOOTH_SCO || t == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP) {
                        hasBt = true;
                        break;
                    }
                }
                if (hasBt) {
                    audioManager.setSpeakerphoneOn(false);
                    audioManager.startBluetoothSco();
                    audioManager.setBluetoothScoOn(true);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void registerAudioCallbackIfNeeded() {
        if (audioManager == null || audioDeviceCallback != null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            audioDeviceCallback = new AudioDeviceCallback() {
                @Override
                public void onAudioDevicesAdded(AudioDeviceInfo[] addedDevices) {
                    if (callAudioActive) routeAudioToHeadsetIfAvailable();
                }

                @Override
                public void onAudioDevicesRemoved(AudioDeviceInfo[] removedDevices) {
                    if (callAudioActive) routeAudioToHeadsetIfAvailable();
                }
            };
            audioManager.registerAudioDeviceCallback(audioDeviceCallback, null);
        }
    }

    private void unregisterAudioCallbackIfNeeded() {
        if (audioManager == null || audioDeviceCallback == null) return;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            audioManager.unregisterAudioDeviceCallback(audioDeviceCallback);
        }
        audioDeviceCallback = null;
    }

    @Override
    public void onPause() {
        super.onPause();
        if (callAudioActive && this.bridge != null && this.bridge.getWebView() != null) {
            this.bridge.getWebView().onResume();
            this.bridge.getWebView().resumeTimers();
        }
    }

    @Override
    public void onDestroy() {
        try {
            stopService(new Intent(this, CallForegroundService.class));
        } catch (Exception ignored) {
        }
        unregisterAudioCallbackIfNeeded();
        super.onDestroy();
    }

    private void ensureMediaPermissions() {
        List<String> perms = new ArrayList<>();
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO)
                != PackageManager.PERMISSION_GRANTED) {
            perms.add(Manifest.permission.RECORD_AUDIO);
        }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
                != PackageManager.PERMISSION_GRANTED) {
            perms.add(Manifest.permission.CAMERA);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
                && ContextCompat.checkSelfPermission(this, Manifest.permission.BLUETOOTH_CONNECT)
                != PackageManager.PERMISSION_GRANTED) {
            perms.add(Manifest.permission.BLUETOOTH_CONNECT);
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
                && ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (!perms.isEmpty()) {
            ActivityCompat.requestPermissions(this, perms.toArray(new String[0]), REQ_MEDIA_PERMS);
        }
    }
}
