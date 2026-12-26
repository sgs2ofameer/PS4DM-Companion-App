package io.github.sgs2ofameer.ps4companion;

import org.json.JSONArray;
import org.json.JSONException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Puts PS4DM's messages into the app's language, the way PS4DM's own page does: its table of
 * message pieces ([English, Portuguese, Turkish], from GET /api/errtr) is read from the console,
 * and every piece found in a message is replaced. The app carries only the Arabic texts, keyed by
 * a hash of the English piece. A message with no known piece is shown as PS4DM wrote it.
 */
final class Ps4Errors {

    private static final Pattern TORBOX_CODE = Pattern.compile("\\(([A-Z][A-Z_]{3,})\\)\\s*$");

    /** {from, to}, longest "from" first. */
    private final List<String[]> pieces;

    /** A size or speed, which must stay in one left-to-right piece inside Arabic text. */
    private static final Pattern AMOUNT = Pattern.compile("\\d+(?:[.,]\\d+)?\\s?[KMGT]B(?:/s)?");

    private boolean rightToLeft;

    private Ps4Errors(List<String[]> pieces) {
        this.pieces = pieces;
    }

    static Ps4Errors none() {
        return new Ps4Errors(new ArrayList<>());
    }

    boolean isEmpty() {
        return pieces.isEmpty();
    }

    /** language is "ar", "pt" or anything else for English. */
    static Ps4Errors of(String table, Map<String, String> arabic, String language) {
        return of(table, arabic, "", language);
    }

    /** extra: lines of "English<TAB>Arabic<TAB>Portuguese" for messages PS4DM's table lacks. */
    static Ps4Errors of(String table, Map<String, String> arabic, String extra, String language) {
        List<String[]> out = new ArrayList<>();
        for (String line : extra.split("\n")) {
            String[] row = line.replace("\r", "").split("\t");
            if (row.length == 3 && ("ar".equals(language) || "pt".equals(language))) {
                add(out, row[0], row["ar".equals(language) ? 1 : 2]);
            }
        }
        try {
            JSONArray rows = new JSONArray(table);
            for (int i = 0; i < rows.length(); i++) {
                JSONArray row = rows.getJSONArray(i);
                String en = row.getString(0), pt = row.optString(1);
                if ("ar".equals(language)) {
                    String ar = arabic.get(hash(en));
                    add(out, en, ar != null ? ar : en);
                    add(out, pt, ar != null ? ar : en);
                } else if ("pt".equals(language)) {
                    add(out, en, pt);
                } else {
                    add(out, pt, en);
                }
            }
        } catch (JSONException e) {
            return none();
        }
        Collections.sort(out, (a, b) -> b[0].length() - a[0].length());
        Ps4Errors errors = new Ps4Errors(out);
        errors.rightToLeft = "ar".equals(language);
        return errors;
    }

    private static void add(List<String[]> out, String from, String to) {
        if (!from.isEmpty() && !to.isEmpty() && !from.equals(to)) out.add(new String[]{from, to});
    }

    String translate(String message) {
        if (message == null || message.isEmpty()) return "";
        // replaced pieces wait behind a marker, so a shorter piece cannot change them again
        List<String> done = new ArrayList<>();
        String text = message;
        for (String[] piece : pieces) {
            if (text.contains(piece[0])) {
                text = text.replace(piece[0], "\u0001" + done.size() + "\u0002");
                done.add(piece[1]);
            }
        }
        for (int i = done.size() - 1; i >= 0; i--) text = text.replace("\u0001" + i + "\u0002", done.get(i));
        return rightToLeft ? AMOUNT.matcher(text).replaceAll("\u2066$0\u2069") : text;
    }

    /** "UNSUPPORTED_SITE" from "TorBox: ... (UNSUPPORTED_SITE)", else null. */
    static String torBoxCode(String message) {
        if (message == null || !message.contains("TorBox")) return null;
        Matcher m = TORBOX_CODE.matcher(message);
        return m.find() ? m.group(1) : null;
    }

    /** The console ran out of room, or cannot write to the chosen folder: another folder may help. */
    static boolean isFolderProblem(String message) {
        if (message == null) return false;
        String m = message.toLowerCase(java.util.Locale.ROOT);
        return m.contains("not enough space") || m.contains("drive full") || m.contains("no space left")
                || m.contains("cannot write") || m.contains("writing failed")
                || m.contains("espaço insuficiente") || m.contains("disco cheio");
    }

    /** Lines of "hash<TAB>Arabic". */
    static Map<String, String> parseArabic(String tsv) {
        Map<String, String> out = new HashMap<>();
        for (String line : tsv.split("\n")) {
            int tab = line.indexOf('\t');
            if (tab > 0) out.put(line.substring(0, tab), line.substring(tab + 1).replace("\r", ""));
        }
        return out;
    }

    /** The first 16 hex digits of the SHA-256. */
    static String hash(String text) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder out = new StringBuilder(16);
            for (int i = 0; i < 8; i++) {
                out.append(Character.forDigit(d[i] >> 4 & 15, 16)).append(Character.forDigit(d[i] & 15, 16));
            }
            return out.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new AssertionError(e);
        }
    }
}
