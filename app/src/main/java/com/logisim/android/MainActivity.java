package com.logisim.android;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.*;
import android.widget.Toast;
import androidx.documentfile.provider.DocumentFile;

import java.io.*;
import java.util.HashMap;
import java.util.Map;

public class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net";
    private static final String PREPARED = "prepared.jar";
    private WebView web;
    private DocumentFile dir;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setBuiltInZoomControls(false);
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (!HOST.equals(u.getHost())) return null;
                try { return handle(u.getPath(), r.getRequestHeaders().get("Range")); }
                catch (Exception e) { return err(500, String.valueOf(e)); }
            }
        });
        start();
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); start(); }

    @Override public void onBackPressed() { startActivity(new Intent(this, SettingsActivity.class)); }

    /** Resolve which file to run, then load the CheerpJ page. */
    private void start() {
        SharedPreferences p = Prefs.get(this);
        String d = p.getString(Prefs.DIR, null);
        if (d == null) { startActivity(new Intent(this, SettingsActivity.class)); return; }
        final String wantJar = p.getString(Prefs.JAR, ""), circ = p.getString(Prefs.CIRC, "");
        dir = DocumentFile.fromTreeUri(this, Uri.parse(d));
        new Thread(() -> {
            try {
                String name = pickJar(wantJar);
                if (!name.toLowerCase().endsWith(".jar")) {
                    DocumentFile src = dir.findFile(name);
                    File out = new File(getFilesDir(), PREPARED);
                    try (InputStream in = getContentResolver().openInputStream(src.getUri())) {
                        JarPrep.repack(in, out);
                    }
                    int bad = JarPrep.countDamaged(out);
                    if (bad > 0) throw new IOException(name + " is damaged (" + bad + " unreadable entries) – re-copy the file");
                    name = PREPARED;
                }
                final String url = "https://" + HOST + "/index.html?jar=" + Uri.encode(name)
                        + (circ.isEmpty() ? "" : "&circ=" + Uri.encode(circ));
                runOnUiThread(() -> web.loadUrl(url));
            } catch (Exception e) {
                runOnUiThread(() -> {
                    Toast.makeText(this, "Cannot start: " + e.getMessage(), Toast.LENGTH_LONG).show();
                    startActivity(new Intent(this, SettingsActivity.class));
                });
            }
        }).start();
    }

    private String pickJar(String want) throws IOException {
        if (dir == null || !dir.isDirectory()) throw new IOException("Folder not accessible");
        if (!want.isEmpty()) {
            if (dir.findFile(want) == null) throw new IOException(want + " not found in folder");
            return want;
        }
        String fallback = null;
        for (DocumentFile f : dir.listFiles()) {
            String n = f.getName() == null ? "" : f.getName().toLowerCase();
            if (n.endsWith(".jar")) return f.getName();
            if (fallback == null && (n.endsWith(".exe") || n.endsWith(".zip"))) fallback = f.getName();
        }
        if (fallback == null) throw new IOException("No .jar/.exe/.zip in folder");
        return fallback;
    }

    private WebResourceResponse handle(String path, String range) throws IOException {
        if (path == null || path.equals("/") || path.equals("/index.html")) {
            return new WebResourceResponse("text/html", "utf-8", getAssets().open("index.html"));
        }
        if (!path.startsWith("/res/")) return err(404, "not found");
        String name = Uri.decode(path.substring(5));
        if (name.equals(PREPARED)) {
            File f = new File(getFilesDir(), PREPARED);
            return ranged(range, f.length(), mime(name), skip -> {
                FileInputStream in = new FileInputStream(f);
                skipFully(in, skip);
                return in;
            });
        }
        final DocumentFile f = dir == null ? null : dir.findFile(name);
        if (f == null || !f.isFile()) return err(404, "not found: " + name);
        return ranged(range, f.length(), mime(name), skip -> {
            InputStream in = getContentResolver().openInputStream(f.getUri());
            skipFully(in, skip);
            return in;
        });
    }

    private interface Opener { InputStream open(long skip) throws IOException; }

    private static WebResourceResponse ranged(String range, long len, String mime, Opener o) throws IOException {
        long start = 0, end = len - 1;
        boolean partial = false;
        if (range != null && range.startsWith("bytes=")) {
            String[] r = range.substring(6).split(",")[0].split("-", -1);
            try {
                if (r[0].isEmpty()) { start = Math.max(0, len - Long.parseLong(r[1])); }
                else { start = Long.parseLong(r[0]); if (!r[1].isEmpty()) end = Math.min(end, Long.parseLong(r[1])); }
                partial = true;
            } catch (NumberFormatException ignored) { start = 0; end = len - 1; }
        }
        if (start > end) return err(416, "bad range");
        Map<String, String> h = new HashMap<>();
        h.put("Accept-Ranges", "bytes");
        h.put("Access-Control-Allow-Origin", "*");
        h.put("Content-Length", String.valueOf(end - start + 1));
        if (partial) h.put("Content-Range", "bytes " + start + "-" + end + "/" + len);
        InputStream in = new Limited(o.open(start), end - start + 1);
        return new WebResourceResponse(mime, null, partial ? 206 : 200, partial ? "Partial Content" : "OK", h, in);
    }

    private static void skipFully(InputStream in, long n) throws IOException {
        while (n > 0) {
            long k = in.skip(n);
            if (k <= 0) { if (in.read() < 0) break; k = 1; }
            n -= k;
        }
    }

    private static String mime(String n) {
        n = n.toLowerCase();
        if (n.endsWith(".jar") || n.endsWith(".zip")) return "application/java-archive";
        if (n.endsWith(".circ")) return "application/xml";
        return "application/octet-stream";
    }

    private static WebResourceResponse err(int code, String msg) {
        Map<String, String> h = new HashMap<>();
        h.put("Access-Control-Allow-Origin", "*");
        return new WebResourceResponse("text/plain", "utf-8", code, code == 404 ? "Not Found" : "Error", h,
                new ByteArrayInputStream(msg.getBytes()));
    }

    private static final class Limited extends FilterInputStream {
        private long left;
        Limited(InputStream in, long n) { super(in); left = n; }
        @Override public int read() throws IOException {
            if (left <= 0) return -1;
            int r = super.read(); if (r >= 0) left--; return r;
        }
        @Override public int read(byte[] b, int off, int len) throws IOException {
            if (left <= 0) return -1;
            int r = super.read(b, off, (int) Math.min(len, left)); if (r > 0) left -= r; return r;
        }
    }
}
