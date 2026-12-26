package io.github.sgs2ofameer.ps4companion;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Talks to PS4 Download Manager (PS4DM) on the local network. Plain Java on purpose, so it can be
 * tested on a computer against the real PS4DM server. All calls block: never use on the UI thread.
 */
final class Ps4Client {

    static final int DEFAULT_PORT = 8130;
    /** PS4DM refuses longer cookie headers. */
    private static final int MAX_COOKIE = 4000;

    enum Problem { OFFLINE, WRONG_CODE, NOT_PS4DM, REFUSED }

    static final class Ps4Exception extends Exception {
        final Problem problem;

        Ps4Exception(Problem problem, String detail) {
            super(detail);
            this.problem = problem;
        }
    }

    /** One download for the console. */
    static final class Job {
        String url, dir = "/data", referer, agent, cookie, archivePassword;
        /** Extract archives and install the packages when the download ends. */
        boolean extractAndInstall;
        boolean deleteArchive;
        /** 0 leaves the number to PS4DM. */
        int connections;
        /** Lets TorBox fetch the link; cookies and headers are not used then. */
        boolean torbox;
        String sha256;

        Job copy() {
            Job j = new Job();
            j.url = url;
            j.dir = dir;
            j.referer = referer;
            j.agent = agent;
            j.cookie = cookie;
            j.archivePassword = archivePassword;
            j.extractAndInstall = extractAndInstall;
            j.deleteArchive = deleteArchive;
            j.connections = connections;
            j.torbox = torbox;
            j.sha256 = sha256;
            return j;
        }
    }

    private static final Pattern ADDRESS = Pattern.compile(
            "^(?:http://)?((?:\\d{1,3}\\.){3}\\d{1,3})(?::(\\d{1,5}))?/*$", Pattern.CASE_INSENSITIVE);

    private final String base, code;

    Ps4Client(String base, String code) {
        this.base = base;
        this.code = code == null ? "" : code.trim();
    }

    /**
     * "192.168.1.80", with or without "http://" and the port, to "http://192.168.1.80:8130".
     * Only home-network addresses are accepted (cookies and the TV code travel unencrypted).
     * Returns null when the text is not such an address.
     */
    static String normalizeAddress(String text) {
        if (text == null) return null;
        Matcher m = ADDRESS.matcher(latinDigits(text.trim()));
        if (!m.matches()) return null;
        String[] part = m.group(1).split("\\.");
        int[] n = new int[4];
        for (int i = 0; i < 4; i++) {
            n[i] = Integer.parseInt(part[i]);
            if (n[i] > 255) return null;
        }
        boolean local = n[0] == 10 || n[0] == 127 || (n[0] == 192 && n[1] == 168)
                || (n[0] == 172 && n[1] >= 16 && n[1] <= 31) || (n[0] == 169 && n[1] == 254);
        if (!local) return null;
        int port = m.group(2) == null ? DEFAULT_PORT : Integer.parseInt(m.group(2));
        if (port < 1 || port > 65535) return null;
        return "http://" + n[0] + "." + n[1] + "." + n[2] + "." + n[3] + ":" + port;
    }

    /** Arabic-Indic digits typed on an Arabic keyboard become 0-9. */
    static String latinDigits(String s) {
        StringBuilder out = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            if (c >= '\u0660' && c <= '\u0669') c = (char) ('0' + c - '\u0660');
            else if (c >= '\u06F0' && c <= '\u06F9') c = (char) ('0' + c - '\u06F0');
            out.append(c);
        }
        return out.toString();
    }

    /** The first three numbers ("192.168.1.") of each home network this device is on. */
    static List<String> localNetworks() {
        List<String> out = new ArrayList<>();
        try {
            for (NetworkInterface net : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                String name = net.getName();
                // mobile data and VPN tunnels never hold the console
                if (!net.isUp() || net.isLoopback() || name.startsWith("rmnet") || name.startsWith("ccmni")
                        || name.startsWith("tun")) continue;
                for (InetAddress a : Collections.list(net.getInetAddresses())) {
                    String ip = a.getHostAddress();
                    if (!(a instanceof Inet4Address) || normalizeAddress(ip) == null) continue;
                    String prefix = ip.substring(0, ip.lastIndexOf('.') + 1);
                    if (!out.contains(prefix)) out.add(prefix);
                }
            }
        } catch (IOException ignored) {
            // no network: nothing to search
        }
        return out;
    }

    /** Asks every address of the networks whether PS4DM answers there. Takes a few seconds. */
    static List<String> find(List<String> networks, int port) {
        ExecutorService pool = Executors.newFixedThreadPool(48);
        List<Future<String>> asked = new ArrayList<>();
        for (String network : networks) {
            for (int host = 1; host < 255; host++) {
                String address = network + host;
                asked.add(pool.submit(() -> isPs4dm(address, port) ? address : null));
            }
        }
        List<String> found = new ArrayList<>();
        try {
            for (Future<String> f : asked) {
                String address = f.get();
                if (address != null) found.add(port == DEFAULT_PORT ? address : address + ":" + port);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException ignored) {
            // isPs4dm does not throw
        } finally {
            pool.shutdownNow();
        }
        return found;
    }

    /** PS4DM answers /ping without the TV code. */
    private static boolean isPs4dm(String address, int port) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL("http://" + address + ":" + port + "/ping").openConnection(Proxy.NO_PROXY);
            c.setConnectTimeout(700);
            c.setReadTimeout(1500);
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            return c.getResponseCode() == 200 && read(c.getInputStream()).startsWith("ps4dm-ok");
        } catch (IOException | RuntimeException e) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** Checks the address and the code. Returns the PS4DM version. */
    String test() throws Ps4Exception {
        Matcher m = Pattern.compile("^\\{\"version\":\"([^\"]*)\"").matcher(call("/api/state", null));
        if (!m.find()) throw new Ps4Exception(Problem.NOT_PS4DM, null);
        return m.group(1);
    }

    /** The drives a download can be saved to, for example /data and /mnt/usb0. */
    List<String> drives() throws Ps4Exception {
        String json = call("/api/fs/roots", null);
        List<String> out = new ArrayList<>();
        Matcher m = Pattern.compile("\"path\":\"(/(?:[^\"\\\\]|\\\\.)*)\"").matcher(json);
        while (m.find()) out.add(unescape(m.group(1)));
        return out;
    }

    void send(Job job) throws Ps4Exception {
        post(job.torbox ? "/api/torbox" : "/api/downloads", body(job));
    }

    static String body(Job job) {
        StringBuilder b = new StringBuilder("{");
        field(b, job.torbox ? "link" : "url", job.url);
        field(b, "dir", job.dir);
        if (job.connections > 0) raw(b, "connections", Integer.toString(job.connections));
        if (!job.torbox) {          // TorBox fetches the link itself: nothing of the page session goes there
            field(b, "sha256", job.sha256);
            field(b, "referer", job.referer);
            field(b, "agent", job.agent);
            String c = job.cookie;
            if (c != null && c.length() < MAX_COOKIE && c.indexOf('\r') < 0 && c.indexOf('\n') < 0) field(b, "cookie", c);
        }
        if (job.extractAndInstall) {
            raw(b, "after", "true");
            field(b, "after_pw", job.archivePassword);
            if (job.deleteArchive) raw(b, "after_del", "true");
        }
        return b.append('}').toString();
    }

    private static void raw(StringBuilder b, String key, String value) {
        if (b.length() > 1) b.append(',');
        b.append('"').append(key).append("\":").append(value);
    }

    private void post(String path, String body) throws Ps4Exception {
        String reply = call(path, body);
        if (!reply.startsWith("{\"ok\":true")) throw new Ps4Exception(Problem.REFUSED, error(reply));
    }

    /** PS4DM's state: its settings (connections, speed limit, TorBox, favorite folders) and downloads. */
    String state() throws Ps4Exception {
        return call("/api/state", null);
    }

    /** The table PS4DM's page translates messages with: rows of [English, Portuguese, Turkish]. */
    String errorTable() throws Ps4Exception {
        return call("/api/errtr", null);
    }

    /** Past extractions, newest first: {"extractions":[...]}. */
    String extractions() throws Ps4Exception {
        return call("/api/extractions", null);
    }

    void removeExtraction(int id) throws Ps4Exception {
        delete("/api/extractions/" + id);
    }

    /** Takes the last install's result off PS4DM's screen. */
    void clearInstall() throws Ps4Exception {
        post("/api/fs/install-clear", "{}");
    }

    /** Extracts an archive into a folder of its own next to it; its packages then install. */
    void extract(String archive, String password) throws Ps4Exception {
        int slash = archive.lastIndexOf('/');
        StringBuilder b = new StringBuilder("{");
        field(b, "path", archive);
        field(b, "to", slash > 0 ? archive.substring(0, slash) : "/");
        raw(b, "subfolder", "true");
        raw(b, "delete", "false");
        field(b, "password", password);
        post("/api/fs/extract", b.append('}').toString());
    }

    /** The free bytes of each drive, by path. */
    java.util.Map<String, Long> freeSpace() throws Ps4Exception {
        return freeSpace(call("/api/fs/roots", null));
    }

    static java.util.Map<String, Long> freeSpace(String json) {
        java.util.Map<String, Long> out = new java.util.LinkedHashMap<>();
        Matcher m = Pattern.compile("\\{\"path\":\"(/(?:[^\"\\\\]|\\\\.)*)\",\"free\":(\\d+)").matcher(json);
        while (m.find()) out.put(unescape(m.group(1)), Long.parseLong(m.group(2)));
        return out;
    }

    /** The folders and files inside a folder of the console. */
    String list(String path) throws Ps4Exception {
        try {
            return call("/api/fs/list?path=" + java.net.URLEncoder.encode(path, "UTF-8"), null);
        } catch (java.io.UnsupportedEncodingException e) {
            throw new AssertionError(e);
        }
    }

    void makeFolder(String path) throws Ps4Exception {
        StringBuilder b = new StringBuilder("{");
        field(b, "path", path);
        post("/api/fs/mkdir", b.append('}').toString());
    }

    /** Settings of PS4DM that hold for every download. Bytes per second; 0 is no limit. */
    void setSpeedLimit(long bytesPerSecond) throws Ps4Exception {
        post("/api/settings", "{\"limit\":" + bytesPerSecond + "}");
    }

    void setTorBoxFallback(boolean on) throws Ps4Exception {
        post("/api/settings", "{\"tb_fallback\":" + on + "}");
    }

    /** PS4DM checks the key with TorBox before keeping it. */
    void setTorBoxKey(String key) throws Ps4Exception {
        StringBuilder b = new StringBuilder("{");
        field(b, "key", key);
        post("/api/torbox/key", b.append('}').toString());
    }

    private static void field(StringBuilder b, String key, String value) {
        if (value == null || value.isEmpty()) return;
        if (b.length() > 1) b.append(',');
        b.append('"').append(key).append("\":\"");
        for (char c : value.toCharArray()) {
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c < 0x20) b.append(String.format(java.util.Locale.ROOT, "\\u%04x", (int) c));
            else b.append(c);
        }
        b.append('"');
    }

    private static String error(String json) {
        Matcher m = Pattern.compile("\"error\":\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(json);
        return m.find() ? unescape(m.group(1)) : null;
    }

    private static String unescape(String s) {
        return s.replaceAll("\\\\([\"\\\\/])", "$1");
    }

    /** "pause", "resume" or "retry" on a download; the password is for a protected link, else null. */
    void control(int id, String action, String password) throws Ps4Exception {
        StringBuilder b = new StringBuilder("{");
        field(b, "password", password);
        post("/api/downloads/" + id + "/" + action, b.append('}').toString());
    }

    /**
     * Takes a download off the list. Unless it has finished, PS4DM also stops it and deletes what
     * was downloaded so far.
     */
    void remove(int id) throws Ps4Exception {
        delete("/api/downloads/" + id);
    }

    void removeTorBox(int id) throws Ps4Exception {
        delete("/api/torbox/" + id);
    }

    private void delete(String path) throws Ps4Exception {
        String reply = call("DELETE", path, null);
        if (!reply.startsWith("{\"ok\":true")) throw new Ps4Exception(Problem.REFUSED, error(reply));
    }

    private String call(String path, String body) throws Ps4Exception {
        return call(body == null ? "GET" : "POST", path, body);
    }

    private String call(String method, String path, String body) throws Ps4Exception {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(base + path).openConnection(Proxy.NO_PROXY);
            c.setConnectTimeout(5000);
            c.setReadTimeout(20000);
            c.setInstanceFollowRedirects(false);
            c.setUseCaches(false);
            c.setRequestMethod(method);
            if (!code.isEmpty()) {
                // PS4DM takes the TV code as the password of a login with an empty user name
                c.setRequestProperty("Authorization", "Basic " + base64(":" + latinDigits(code)));
            }
            if (body != null) {
                byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                c.setFixedLengthStreamingMode(bytes.length);
                try (OutputStream out = c.getOutputStream()) {
                    out.write(bytes);
                }
            }
            int status = c.getResponseCode();
            if (status == 401) throw new Ps4Exception(Problem.WRONG_CODE, null);
            String reply = read(status < 400 ? c.getInputStream() : c.getErrorStream());
            if (status >= 400) {
                String why = error(reply);
                throw new Ps4Exception(why != null ? Problem.REFUSED : Problem.NOT_PS4DM, why != null ? why : "HTTP " + status);
            }
            return reply;
        } catch (IOException e) {
            throw new Ps4Exception(Problem.OFFLINE, e.getMessage());
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String read(InputStream in) throws IOException {
        if (in == null) return "";
        try (InputStream is = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0 && out.size() < 4 * 1024 * 1024) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    /** java.util.Base64 needs Android 8, and this app still runs on Android 7. */
    private static String base64(String s) {
        final String a = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
        byte[] in = s.getBytes(StandardCharsets.UTF_8);
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < in.length; i += 3) {
            int v = (in[i] & 255) << 16 | (i + 1 < in.length ? (in[i + 1] & 255) << 8 : 0)
                    | (i + 2 < in.length ? in[i + 2] & 255 : 0);
            out.append(a.charAt(v >> 18)).append(a.charAt(v >> 12 & 63))
                    .append(i + 1 < in.length ? a.charAt(v >> 6 & 63) : '=')
                    .append(i + 2 < in.length ? a.charAt(v & 63) : '=');
        }
        return out.toString();
    }
}
