package io.github.sgs2ofameer.ps4companion;

import android.content.Context;

import androidx.core.content.ContextCompat;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** PS4DM's and TorBox's messages in the app's language. */
final class ErrorText {

    private static final String TABLE_FILE = "errtr.json";

    private static boolean fetched;
    private static Map<String, String> arabic;
    private static Ps4Errors errors;
    private static String errorsLanguage;

    private ErrorText() {
    }

    /** Reads the console's message table once per start and keeps it for later. Blocks. */
    static void refresh(Context c, Ps4Client client) {
        synchronized (ErrorText.class) {
            if (fetched) return;
        }
        try {
            String table = client.errorTable();
            if (!table.startsWith("[[")) return;
            synchronized (ErrorText.class) {
                try (FileOutputStream out = new FileOutputStream(new File(c.getFilesDir(), TABLE_FILE))) {
                    out.write(table.getBytes(StandardCharsets.UTF_8));
                }
                errors = null;
                fetched = true;
            }
        } catch (Ps4Client.Ps4Exception | IOException ignored) {
            // the table read before, if any, stays in use
        }
    }

    /** A message as PS4DM wrote it, ready to show. */
    static String of(Context c, String raw) {
        if (raw == null || raw.isEmpty()) return "";
        Context local = ContextCompat.getContextForLanguage(c);
        int explained = torBoxReason(Ps4Errors.torBoxCode(raw));
        // TorBox's own words are not in PS4DM's table: say what its code means, then keep the original
        if (explained != 0) return local.getString(explained) + "\n\u2066" + raw + "\u2069";
        return errors(local).translate(raw);
    }

    private static synchronized Ps4Errors errors(Context local) {
        String language = local.getResources().getConfiguration().getLocales().get(0).getLanguage();
        if (errors != null && language.equals(errorsLanguage) && !errors.isEmpty()) return errors;
        try {
            if (arabic == null) arabic = Ps4Errors.parseArabic(read(local.getAssets().open("errors_ar.tsv")));
            File file = new File(local.getFilesDir(), TABLE_FILE);
            if (!file.isFile()) return Ps4Errors.none();
            errors = Ps4Errors.of(read(new FileInputStream(file)), arabic,
                    read(local.getAssets().open("errors_extra.tsv")), language);
            errorsLanguage = language;
            return errors;
        } catch (IOException e) {
            return Ps4Errors.none();
        }
    }

    private static String read(InputStream in) throws IOException {
        try (InputStream is = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) out.write(buf, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        }
    }

    private static int torBoxReason(String code) {
        if (code == null) return 0;
        switch (code) {
            case "UNSUPPORTED_SITE": return R.string.tb_unsupported_site;
            case "LINK_OFFLINE": return R.string.tb_link_offline;
            case "INVALID_LINK": return R.string.tb_invalid_link;
            case "TEMPORARILY_DISABLED": return R.string.tb_disabled;
            case "DOWNLOAD_TOO_LARGE": return R.string.tb_too_large;
            case "ACTIVE_LIMIT": return R.string.tb_active_limit;
            case "MONTHLY_LIMIT": return R.string.tb_monthly_limit;
            case "COOLDOWN_LIMIT": return R.string.tb_cooldown;
            case "PLAN_RESTRICTED_FEATURE": return R.string.tb_plan;
            case "BAD_TOKEN":
            case "NO_AUTH":
            case "AUTH_ERROR": return R.string.tb_bad_key;
            case "BOZO_TORRENT":
            case "BOZO_NZB":
            case "BOZO_FILE": return R.string.tb_bad_file;
            case "DUPLICATE_ITEM": return R.string.tb_duplicate;
            case "DOWNLOAD_SERVER_ERROR":
            case "NO_SERVERS_AVAILABLE_ERROR":
            case "DATABASE_ERROR":
            case "UNKNOWN_ERROR": return R.string.tb_server;
            default: return 0;
        }
    }
}
