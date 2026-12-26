package io.github.sgs2ofameer.ps4companion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;

import java.util.List;

public class Ps4WatcherTest {

    private static JSONObject state(String body) throws Exception {
        return new JSONObject("{" + body + "}");
    }

    private static final String FAILED = "\"downloads\":[{\"id\":1,\"state\":\"failed\",\"name\":\"a.rar\",\"error\":\"HTTP 404\"}]";
    private static final String RUNNING = "\"downloads\":[{\"id\":1,\"state\":\"running\",\"name\":\"a.rar\"}]";

    @Test
    public void onlyNewTroubleIsTold() throws Exception {
        Ps4Watcher w = new Ps4Watcher();
        assertTrue(w.read(state(FAILED), null).isEmpty());          // was there before
        assertTrue(w.read(state(FAILED), null).isEmpty());
        assertTrue(w.read(state(RUNNING), null).isEmpty());
        assertEquals(1, w.read(state(FAILED), null).size());        // failed again after a retry
        assertTrue(w.read(state(FAILED), null).isEmpty());
        w.forget("d1");
        assertEquals(1, w.read(state(FAILED), null).size());
    }

    @Test
    public void everyKindOfTrouble() throws Exception {
        Ps4Watcher w = new Ps4Watcher();
        w.read(state("\"downloads\":[]"), new JSONArray());
        List<Ps4Watcher.Event> news = w.read(state("\"downloads\":[],"
                        + "\"torbox\":[{\"id\":2,\"state\":\"failed\",\"error\":\"e\"},{\"id\":3,\"state\":\"choose\"}],"
                        + "\"needpw\":[\"/data/x [1].rar\"],"
                        + "\"install\":{\"name\":\"g\",\"state\":\"error\",\"error\":2157510677}"),
                new JSONArray("[{\"id\":7,\"state\":\"failed\",\"name\":\"x.zip\",\"error\":\"bad\"},{\"id\":8,\"state\":\"done\"}]"));
        assertEquals(5, news.size());
        assertEquals(Ps4Watcher.Kind.TORBOX_FAILED, news.get(0).kind);
        assertEquals(Ps4Watcher.Kind.TORBOX_CHOOSE, news.get(1).kind);
        assertEquals(Ps4Watcher.Kind.EXTRACT_FAILED, news.get(2).kind);
        assertEquals("x [1].rar", news.get(3).name);
        assertEquals(0x80990015L, news.get(4).code);
    }

    @Test
    public void unreadExtractionsAreNotToldTwice() throws Exception {
        Ps4Watcher w = new Ps4Watcher();
        JSONArray x = new JSONArray("[{\"id\":7,\"state\":\"failed\"}]");
        w.read(state("\"downloads\":[]"), x);
        assertTrue(w.read(state("\"downloads\":[]"), null).isEmpty());
        assertTrue(w.read(state("\"downloads\":[]"), x).isEmpty());
    }

    @Test
    public void nameFromTheLink() {
        assertEquals("My Game.rar", Ps4Watcher.fileName("http://a.b/x/My%20Game.rar?t=1"));
        assertEquals("", Ps4Watcher.fileName("http://a.b"));
    }

    @Test
    public void busy() throws Exception {
        assertTrue(Ps4Watcher.isBusy(state(RUNNING)));
        assertFalse(Ps4Watcher.isBusy(state(FAILED)));
        assertTrue(Ps4Watcher.isBusy(state("\"torbox\":[{\"state\":\"waiting\"}]")));
        assertTrue(Ps4Watcher.isBusy(state("\"job\":{\"state\":\"running\"}")));
        assertFalse(Ps4Watcher.isBusy(state("\"job\":null,\"install\":null")));
    }

    @Test
    public void freeSpaceOfDrives() {
        assertEquals(Long.valueOf(5), Ps4Client.freeSpace(
                "{\"roots\":[{\"path\":\"/data\",\"free\":5,\"total\":9}]}").get("/data"));
    }
}
