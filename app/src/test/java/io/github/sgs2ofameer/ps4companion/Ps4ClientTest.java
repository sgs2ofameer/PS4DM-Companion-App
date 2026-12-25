package io.github.sgs2ofameer.ps4companion;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.Collections;

public class Ps4ClientTest {

    @Test
    public void acceptsHomeAddresses() {
        assertEquals("http://192.168.1.80:8130", Ps4Client.normalizeAddress("192.168.1.80"));
        assertEquals("http://192.168.1.80:8130", Ps4Client.normalizeAddress(" http://192.168.1.80:8130/ "));
        assertEquals("http://10.0.0.5:9000", Ps4Client.normalizeAddress("10.0.0.5:9000"));
        assertEquals("http://192.168.1.80:8130", Ps4Client.normalizeAddress("١٩٢.١٦٨.١.٨٠"));
    }

    @Test
    public void refusesOtherAddresses() {
        assertNull(Ps4Client.normalizeAddress("8.8.8.8"));
        assertNull(Ps4Client.normalizeAddress("172.32.0.1"));
        assertNull(Ps4Client.normalizeAddress("192.168.1.300"));
        assertNull(Ps4Client.normalizeAddress("example.com"));
        assertNull(Ps4Client.normalizeAddress("192.168.1.80:70000"));
        assertNull(Ps4Client.normalizeAddress(""));
    }

    @Test
    public void findsPs4dmOnTheNetwork() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"))) {
            Thread t = new Thread(() -> {
                try {
                    while (true) {
                        try (Socket s = server.accept()) {
                            s.getInputStream().read(new byte[4096]);
                            s.getOutputStream().write("HTTP/1.1 200 OK\r\nContent-Length: 8\r\n\r\nps4dm-ok".getBytes("US-ASCII"));
                        }
                    }
                } catch (IOException closed) {
                    // the test is over
                }
            });
            t.start();
            int port = server.getLocalPort();
            assertEquals(Collections.singletonList("127.0.0.1:" + port),
                    Ps4Client.find(Collections.singletonList("127.0.0."), port));
        }
    }

    @Test
    public void buildsTheRequest() {
        Ps4Client.Job job = new Ps4Client.Job();
        job.url = "https://a.example/f.zip?x=\"1\"";
        job.cookie = "a=b\r\nInjected: 1";
        assertEquals("{\"url\":\"https://a.example/f.zip?x=\\\"1\\\"\",\"dir\":\"/data\"}", Ps4Client.body(job));
        job.cookie = "a=b";
        job.extractAndInstall = true;
        job.archivePassword = "p\\w";
        String body = Ps4Client.body(job);
        assertTrue(body.contains("\"cookie\":\"a=b\""));
        assertTrue(body.endsWith(",\"after\":true,\"after_pw\":\"p\\\\w\"}"));
        job.extractAndInstall = false;
        assertFalse(Ps4Client.body(job).contains("after"));
    }
}
