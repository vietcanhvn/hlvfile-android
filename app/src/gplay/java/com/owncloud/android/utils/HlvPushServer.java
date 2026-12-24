/*
 * HaiLua Files - Android Client
 *
 * SPDX-License-Identifier: AGPL-3.0-or-later OR GPL-2.0-only
 */
package com.owncloud.android.utils;

import android.content.Context;
import android.text.TextUtils;

import com.owncloud.android.R;
import com.owncloud.android.lib.common.utils.Log_OC;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;

/**
 * HaiLua: resolves the push proxy for an account instead of using one hard-coded domain.
 * <p>
 * If {@code push_server_url} starts with "/", it is a path on the account's own server
 * ({@code <server>/hlvfile-push}). Before registering, the proxy is probed; if it does not answer
 * as an HLV push proxy, no proxy is used for that account and the app behaves like an upstream
 * build without a configured push server (no push registration; notifications stay in the app).
 * A full URL in {@code push_server_url} is used as-is (upstream behaviour).
 */
public final class HlvPushServer {

    private static final String TAG = "HlvPushServer";
    private static final int TIMEOUT_MS = 10_000;
    private static final String PROXY_SIGNATURE = "hlv-push-proxy";

    private HlvPushServer() {
    }

    /**
     * @return proxy URL for the account (without trailing slash), or empty if none can be derived.
     */
    public static String forServer(Context context, String serverBaseUrl) {
        String configured = context.getResources().getString(R.string.push_server_url).trim();
        if (TextUtils.isEmpty(configured) || !configured.startsWith("/")) {
            return configured;
        }
        if (TextUtils.isEmpty(serverBaseUrl)) {
            return "";
        }
        String base = serverBaseUrl.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + configured;
    }

    /**
     * Like {@link #forServer} but returns empty if the derived proxy does not answer. Network call:
     * do not call on the main thread.
     */
    public static String forServerIfReachable(Context context, String serverBaseUrl) {
        String url = forServer(context, serverBaseUrl);
        if (TextUtils.isEmpty(url)) {
            return "";
        }
        String configured = context.getResources().getString(R.string.push_server_url).trim();
        if (!configured.startsWith("/")) {
            return url; // explicit full URL: upstream behaviour, no probe
        }
        return isHlvProxy(url) ? url : "";
    }

    private static boolean isHlvProxy(String proxyUrl) {
        HttpURLConnection connection = null;
        try {
            connection = (HttpURLConnection) new URL(proxyUrl + "/").openConnection();
            connection.setConnectTimeout(TIMEOUT_MS);
            connection.setReadTimeout(TIMEOUT_MS);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestMethod("GET");
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) {
                Log_OC.d(TAG, "Push proxy not available at " + proxyUrl + ": HTTP " + connection.getResponseCode());
                return false;
            }
            try (InputStream in = connection.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[1024];
                int read;
                while ((read = in.read(buffer)) != -1 && out.size() < 8192) {
                    out.write(buffer, 0, read);
                }
                boolean ok = out.toString(StandardCharsets.UTF_8.name()).contains(PROXY_SIGNATURE);
                if (!ok) {
                    Log_OC.d(TAG, "Unexpected answer from push proxy at " + proxyUrl);
                }
                return ok;
            }
        } catch (Exception e) {
            Log_OC.d(TAG, "Push proxy not reachable at " + proxyUrl + ": " + e.getMessage());
            return false;
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }
}
