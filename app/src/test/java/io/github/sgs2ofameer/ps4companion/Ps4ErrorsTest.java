package io.github.sgs2ofameer.ps4companion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Map;

public class Ps4ErrorsTest {

    private static final String TABLE = "[[\"not enough space: needs \",\"sem espaço: precisa de \",\"x\"],"
            + "[\" answered HTTP \",\" respondeu HTTP \",\"x\"],[\" free\",\" livres\",\"x\"]]";

    private static Map<String, String> arabic() throws Exception {
        File f = new File("src/main/assets/errors_ar.tsv");
        return Ps4Errors.parseArabic(new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8));
    }

    @Test
    public void arabicFromEnglishAndPortuguese() throws Exception {
        Ps4Errors ar = Ps4Errors.of(TABLE, arabic(), "ar");
        String en = ar.translate("not enough space: needs 41.68GB, 35GB free");
        assertTrue(en, en.contains("41.68GB") && !en.contains("not enough") && !en.contains(" free"));
        assertEquals(en, ar.translate("sem espaço: precisa de 41.68GB, 35GB livres"));
    }

    @Test
    public void englishAndPortuguese() throws Exception {
        assertEquals("host answered HTTP 404",
                Ps4Errors.of(TABLE, arabic(), "en").translate("host respondeu HTTP 404"));
        assertEquals("host respondeu HTTP 404",
                Ps4Errors.of(TABLE, arabic(), "pt").translate("host answered HTTP 404"));
    }

    @Test
    public void messagesTheConsoleTableLacks() throws Exception {
        String extra = new String(Files.readAllBytes(new File("src/main/assets/errors_extra.tsv").toPath()),
                StandardCharsets.UTF_8);
        Ps4Errors ar = Ps4Errors.of(TABLE, arabic(), extra, "ar");
        String said = ar.translate("host answered HTTP 404");
        assertTrue(said, !said.contains("answered"));
        assertTrue(ar.translate("not enough space: needs 41GB, 35GB free").contains("\u206641GB\u2069"));
    }

    @Test
    public void unknownMessagesAndBadTables() throws Exception {
        assertEquals("something new", Ps4Errors.of(TABLE, arabic(), "ar").translate("something new"));
        assertTrue(Ps4Errors.of("nonsense", arabic(), "ar").isEmpty());
        assertEquals("", Ps4Errors.none().translate(null));
    }

    @Test
    public void torBoxCodesAndFolderTrouble() {
        assertEquals("UNSUPPORTED_SITE",
                Ps4Errors.torBoxCode("TorBox: This site is not supported. (UNSUPPORTED_SITE)"));
        assertNull(Ps4Errors.torBoxCode("the file (PART) failed"));
        assertTrue(Ps4Errors.isFolderProblem("not enough space: needs 41GB, 35GB free"));
        assertTrue(!Ps4Errors.isFolderProblem("host answered HTTP 404"));
    }
}
