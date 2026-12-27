package fr.xephi.authme.listener;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import fr.xephi.authme.AuthMe;
import fr.xephi.authme.service.CommonService;
import fr.xephi.authme.settings.properties.RegistrationSettings;
import ch.jalu.configme.properties.Property;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.zip.ZipInputStream;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;

class CinematicPackHostTest {
    @TempDir Path directory;

    @Test
    void startupExtractsImagesPreservesEditsAndExternalUrlTakesPrecedence() throws Exception {
        AuthMe plugin = mock(AuthMe.class);
        CommonService common = mock(CommonService.class);
        when(plugin.getDataFolder()).thenReturn(directory.toFile());
        when(plugin.getLogger()).thenReturn(java.util.logging.Logger.getAnonymousLogger());
        when(common.getProperty(any())).thenAnswer(call -> ((Property<?>) call.getArgument(0)).getDefaultValue());
        when(common.getProperty(RegistrationSettings.CINEMATIC_HOST_PORT)).thenReturn(0);
        when(common.getProperty(RegistrationSettings.CINEMATIC_HOST_BIND)).thenReturn("127.0.0.1");
        var host = new CinematicPackHost();
        for (var field : CinematicPackHost.class.getDeclaredFields()) {
            if (field.getType() == AuthMe.class || field.getType() == CommonService.class) {
                field.setAccessible(true);
                field.set(host, field.getType() == AuthMe.class ? plugin : common);
            }
        }
        host.initialize();
        Path image = directory.resolve("cinematic/background-01.png");
        Path zip = directory.resolve("cinematic/authme-login.zip");
        assertArrayEquals(images()[0], Files.readAllBytes(image));
        assertTrue(Files.exists(zip));
        var player = mock(org.bukkit.entity.Player.class);
        when(player.getVirtualHost()).thenReturn(java.net.InetSocketAddress.createUnresolved("play.example.com", 25565));
        assertEquals("play.example.com", URI.create(host.getPack(player).url()).getHost());
        assertEquals(host.getPort(), URI.create(host.getPack(player).url()).getPort());
        assertNull(host.getPack(mock(org.bukkit.entity.Player.class)), "No URL without a hostname");
        host.close();
        Files.write(image, images()[1]);
        host.initialize();
        assertArrayEquals(images()[1], Files.readAllBytes(image), "Administrator image must not be replaced");
        host.close();
        Files.delete(zip);
        when(common.getProperty(RegistrationSettings.CINEMATIC_RESOURCE_PACK_URL)).thenReturn("https://example.com/custom.zip");
        host.initialize();
        assertFalse(Files.exists(zip), "External hosting must bypass generation and local binding");
        host.close();
    }
    private byte[][] images() throws Exception {
        return new byte[][] {
            getClass().getResourceAsStream("/cinematic/background-01.png").readAllBytes(),
            getClass().getResourceAsStream("/cinematic/background-02.png").readAllBytes()
        };
    }

    @Test
    void zipPreservesBothImagesAndDeclaresCompatibleMetadata() throws Exception {
        byte[][] images = images();
        byte[] zip = CinematicPackHost.buildPack(images, 75);
        Map<String, byte[]> entries = new HashMap<>();
        try (var input = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (var entry = input.getNextEntry(); entry != null; entry = input.getNextEntry()) {
                entries.put(entry.getName(), input.readAllBytes());
            }
        }
        assertEquals(4, entries.size());
        assertArrayEquals(images[0], entries.get("assets/authme/textures/ui/background-01.png"));
        assertArrayEquals(images[1], entries.get("assets/authme/textures/ui/background-02.png"));
        String metadata = new String(entries.get("pack.mcmeta"), StandardCharsets.UTF_8);
        assertTrue(metadata.contains("\"pack_format\":64"));
        assertTrue(metadata.contains("\"min_format\":64"));
        assertTrue(metadata.contains("\"max_format\":75"));
        String font = new String(entries.get("assets/authme/font/cinematic.json"), StandardCharsets.UTF_8);
        assertTrue(font.contains("\uE100"));
        assertTrue(font.contains("\uE101"));
        assertTrue(font.contains("\"ascent\":-16"), "Position image below the dialog header");
        assertTrue(font.contains("\\uE102"), "Rewind image advance so controls keep their layout");
        assertArrayEquals(zip, CinematicPackHost.buildPack(images, 75), "Stable content must retain its cache hash");
    }

    @Test
    void defaultPackRangeIncludesMinecraft263ResourceFormat() throws Exception {
        byte[] zip = CinematicPackHost.buildPack(images(), RegistrationSettings.CINEMATIC_HOST_MAX_FORMAT.getDefaultValue());
        try (var input = new ZipInputStream(new ByteArrayInputStream(zip))) {
            for (var entry = input.getNextEntry(); entry != null; entry = input.getNextEntry()) {
                if (entry.getName().equals("pack.mcmeta")) {
                    String metadata = new String(input.readAllBytes(), StandardCharsets.UTF_8);
                    // The client TOP_CODEC treats an integer major as including all its minor versions.
                    assertTrue(metadata.contains("\"max_format\":97"));
                    assertTrue(metadata.contains("\"min_format\":64"));
                    return;
                }
            }
        }
        fail("Missing pack metadata");
    }

    @Test
    void realHttpDownloadMatchesHashAndDoesNotExposeOtherFiles() throws Exception {
        byte[] zip = CinematicPackHost.buildPack(images(), 75);
        var host = new CinematicPackHost();
        int port;
        try (host) {
            host.start(zip, "http://localhost:8088/packs", "127.0.0.1", 0);
            port = host.getPort();
            String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(zip));
            assertEquals(digest, host.getPack().sha1());
            URI url = URI.create("http://127.0.0.1:" + port + URI.create(host.getPack().url()).getRawPath());
            try (HttpClient client = HttpClient.newHttpClient()) {
                var download = client.send(HttpRequest.newBuilder(url).GET().build(), HttpResponse.BodyHandlers.ofByteArray());
                assertEquals(200, download.statusCode());
                assertArrayEquals(zip, download.body());
                var head = client.send(HttpRequest.newBuilder(url).method("HEAD", HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.ofByteArray());
                assertEquals(200, head.statusCode());
                assertEquals(0, head.body().length);
                assertEquals(Integer.toString(zip.length), head.headers().firstValue("Content-Length").orElseThrow());
                var missing = client.send(HttpRequest.newBuilder(url.resolve("/config.yml")).GET().build(),
                    HttpResponse.BodyHandlers.discarding());
                assertEquals(404, missing.statusCode());
                var post = client.send(HttpRequest.newBuilder(url).POST(HttpRequest.BodyPublishers.noBody()).build(),
                    HttpResponse.BodyHandlers.discarding());
                assertEquals(405, post.statusCode());
            }
        }
        assertNull(host.getPack());
        // Shutdown releases the port rather than leaking a listener across plugin restarts.
        try (var socket = new java.net.ServerSocket(port, 1, java.net.InetAddress.getByName("127.0.0.1"))) {
            assertEquals(port, socket.getLocalPort());
        }
    }

    @Test
    void invalidImagesFormatsAndUrlsAreRejected() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> CinematicPackHost.buildPack(images(), 63));
        assertThrows(IllegalArgumentException.class,
            () -> CinematicPackHost.buildPack(new byte[][] {new byte[24], new byte[24]}, 75));
        try (var host = new CinematicPackHost()) {
            assertThrows(IllegalArgumentException.class, () -> host.start(new byte[1], "file:///config.yml", "127.0.0.1", 0));
            assertThrows(IllegalArgumentException.class, () -> host.start(new byte[1], "http://localhost/?x=1", "127.0.0.1", 0));
            assertNull(host.getPack());
        }
    }

    @Test
    void invalidExternalUrlFallsBackToTheBuiltInHost() throws Exception {
        assertFallsBackForConfiguredUrl("cinematic/authme-login.zip");
    }

    @Test
    void loopbackExternalUrlFallsBackToTheBuiltInHost() throws Exception {
        assertFallsBackForConfiguredUrl("http://localhost:8088/authme-login.zip");
    }

    private void assertFallsBackForConfiguredUrl(String configuredUrl) throws Exception {
        AuthMe plugin = mock(AuthMe.class);
        CommonService common = mock(CommonService.class);
        Path dataFolder = directory.resolve("fallback-" + Math.abs(configuredUrl.hashCode()));
        Files.createDirectories(dataFolder);
        when(plugin.getDataFolder()).thenReturn(dataFolder.toFile());
        when(plugin.getLogger()).thenReturn(java.util.logging.Logger.getAnonymousLogger());
        when(common.getProperty(any())).thenAnswer(call -> ((Property<?>) call.getArgument(0)).getDefaultValue());
        when(common.getProperty(RegistrationSettings.CINEMATIC_RESOURCE_PACK_URL))
            .thenReturn(configuredUrl);
        when(common.getProperty(RegistrationSettings.CINEMATIC_HOST_PORT)).thenReturn(0);
        when(common.getProperty(RegistrationSettings.CINEMATIC_HOST_BIND)).thenReturn("127.0.0.1");
        try (var host = new CinematicPackHost()) {
            for (var field : CinematicPackHost.class.getDeclaredFields()) {
                if (field.getType() == AuthMe.class || field.getType() == CommonService.class) {
                    field.setAccessible(true);
                    field.set(host, field.getType() == AuthMe.class ? plugin : common);
                }
            }
            host.initialize();
            assertNotNull(host.getPack(), "An unusable URL must not disable the built-in host");
            assertTrue(host.getPack().url().startsWith("http://localhost:"));
        }
    }
}
