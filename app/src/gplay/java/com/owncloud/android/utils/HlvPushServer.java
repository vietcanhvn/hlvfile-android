/*
 * HaiLua Files - Android Client
 *
 * SPDX-License-Identifier: AGPL-3.0-or-later OR GPL-2.0-only
 */
package com.owncloud.android.utils;

import android.content.Context;
import android.text.TextUtils;

import com.owncloud.android.R;
import com.owncloud.android.datamodel.ArbitraryDataProvider;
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
 * as an HLV push proxy, the shared HaiLua push proxy ({@code hlv_shared_push_proxy_url}) is used.
 * The upstream Nextcloud push proxy is never used: it cannot deliver to the HaiLua Files app.
 * The proxy an account registered with is stored per account, so unregistering goes to the same proxy.
 * A full URL in {@code push_server_url} is used as-is (upstream behaviour).
 */
public final class HlvPushServer {

    private static final String TAG = "HlvPushServer";
    private static final int TIMEOUT_MS = 10_000;
    private static final String PROXY_SIGNATURE = "hlv-push-proxy";
    /** Arbitrary data key (per account) holding the push proxy the account registered with. */
    public static final String KEY_USED_PUSH_PROXY = "hlv_used_push_proxy";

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
     * Push proxy to register an account with: {@link #forServer} if an HLV push proxy answers there,
     * else the shared HaiLua push proxy. Network call: do not call on the main thread.
     */
    public static String forServerIfReachable(Context context, String serverBaseUrl) {
        String url = forServer(context, serverBaseUrl);
        String configured = context.getResources().getString(R.string.push_server_url).trim();
        if (!configured.startsWith("/")) {
            return url; // explicit full URL: upstream behaviour, no probe
        }
        if (!TextUtils.isEmpty(url) && isHlvProxy(url)) {
            return url;
        }
        String shared = sharedProxy(context);
        Log_OC.d(TAG, "No HLV push proxy at " + url + ", using shared push proxy " + shared);
        return shared;
    }

    /** The shared HaiLua push proxy (without trailing slash). */
    public static String sharedProxy(Context context) {
        return context.getResources().getString(R.string.hlv_shared_push_proxy_url).trim();
    }

    /**
     * Push proxy to unregister an account from, without network: the proxy stored when it registered,
     * else {@link #forServer} (accounts registered by older versions), else the shared proxy.
     */
    public static String forUnregistration(Context context,
                                           ArbitraryDataProvider arbitraryDataProvider,
                                           String accountName,
                                           String serverBaseUrl) {
        String stored = arbitraryDataProvider.getValue(accountName, KEY_USED_PUSH_PROXY);
        if (!TextUtils.isEmpty(stored)) {
            return stored;
        }
        String url = forServer(context, serverBaseUrl);
        return TextUtils.isEmpty(url) ? sharedProxy(context) : url;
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
