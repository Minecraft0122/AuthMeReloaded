package fr.xephi.authme.listener;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import fr.xephi.authme.AuthMe;
import fr.xephi.authme.service.CommonService;
import fr.xephi.authme.settings.properties.RegistrationSettings;
import org.bukkit.entity.Player;

import javax.annotation.PostConstruct;
import javax.inject.Inject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** Serves one immutable generated ZIP; never exposes the plugin data directory. */
public final class CinematicPackHost implements AutoCloseable {
    @Inject private AuthMe plugin;
    @Inject private CommonService commonService;

    private HttpServer server;
    private ThreadPoolExecutor executor;
    private volatile Pack pack;
    private volatile boolean automaticAddress;

    public record Pack(String url, String sha1) { }

    public Pack getPack() {
        return pack;
    }

    /** The handshake host is used only in the URL returned to that same player's client. */
    public Pack getPack(Player player) {
        Pack current = pack;
        if (current == null || !automaticAddress) {
            return current;
        }
        InetSocketAddress virtualHost = player.getVirtualHost();
        if (virtualHost == null) {
            return null;
        }
        String host = virtualHost.getHostString();
        if (host.isBlank() || "0.0.0.0".equals(host) || "::".equals(host)) {
            return null;
        }
        try {
            URI local = URI.create(current.url());
            String url = new URI("http", null, host, getPort(), local.getPath(), null, null).toASCIIString();
            return new Pack(url, current.sha1());
        } catch (java.net.URISyntaxException exception) {
            return null;
        }
    }

    @PostConstruct
    public void initialize() {
        if (!commonService.getProperty(RegistrationSettings.CINEMATIC_ENABLED)) {
            plugin.getLogger().info("Cinematic login UI is disabled; no resource pack is sent.");
            return;
        }
        String externalUrl = commonService.getProperty(RegistrationSettings.CINEMATIC_RESOURCE_PACK_URL).trim();
        if (!externalUrl.isEmpty()) {
            // A typo here used to disable the cinematic silently while clients still failed to download.
            if (isUsableHttpUrl(externalUrl) && !isLoopbackUrl(externalUrl)) {
                plugin.getLogger().info("Cinematic resource pack uses the external URL " + externalUrl);
                return;
            }
            plugin.getLogger().warning("Cinematic resource pack URL '" + externalUrl + "' "
                + (isUsableHttpUrl(externalUrl)
                    ? "points at this machine's loopback interface, which remote clients cannot download; "
                    : "is not an absolute http(s) URL; ")
                + "using the built-in host instead.");
        }
        if (!commonService.getProperty(RegistrationSettings.CINEMATIC_HOST_ENABLED)) {
            plugin.getLogger().warning("Cinematic resource pack host is disabled and no external URL is set; "
                + "players receive no cinematic pack.");
            return;
        }
        try {
            Path directory = plugin.getDataFolder().toPath().resolve("cinematic");
            Files.createDirectories(directory);
            byte[][] images = new byte[2][];
            for (int i = 0; i < images.length; i++) {
                String name = "background-%02d.png".formatted(i + 1);
                Path image = directory.resolve(name);
                if (!Files.exists(image)) {
                    try (var input = CinematicPackHost.class.getResourceAsStream("/cinematic/" + name)) {
                        if (input == null) {
                            throw new IOException("Missing bundled background " + name);
                        }
                        Files.copy(input, image);
                    }
                }
                if (Files.size(image) > 16 * 1024 * 1024) {
                    throw new IOException("Background exceeds 16 MiB: " + name);
                }
                images[i] = Files.readAllBytes(image);
            }
            byte[] zip = buildPack(images, commonService.getProperty(RegistrationSettings.CINEMATIC_HOST_MAX_FORMAT));
            Path temporary = Files.createTempFile(directory, "pack-", ".tmp");
            try {
                Files.write(temporary, zip);
                Files.move(temporary, directory.resolve("authme-login.zip"), StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporary);
            }
            String digest = sha1(zip);
            Files.writeString(directory.resolve("authme-login.zip.sha1"), digest + "\n", StandardCharsets.US_ASCII);
            String publicUrl = commonService.getProperty(RegistrationSettings.CINEMATIC_HOST_PUBLIC_URL).trim();
            if (publicUrl.isEmpty()) {
                publicUrl = "http://localhost:" + commonService.getProperty(RegistrationSettings.CINEMATIC_HOST_PORT);
                automaticAddress = true;
            }
            start(zip, publicUrl, commonService.getProperty(RegistrationSettings.CINEMATIC_HOST_BIND),
                commonService.getProperty(RegistrationSettings.CINEMATIC_HOST_PORT));
            plugin.getLogger().info(automaticAddress
                ? "Cinematic resource pack host ready on port " + getPort()
                    + "; download URLs use each player's server hostname. Open TCP " + getPort()
                    + ", or set publicUrl for proxy/NAT setups."
                : "Cinematic resource pack ready: " + pack.url() + " (SHA-1 " + digest + ")");
            verifyServing();
        } catch (IOException | IllegalArgumentException exception) {
            close();
            plugin.getLogger().warning("Cinematic resource pack host unavailable; login remains available: "
                + exception.getMessage());
        }
    }

    /** Downloads the pack once from this server so a broken bind/URL setup is reported immediately. */
    private void verifyServing() {
        String bind = commonService.getProperty(RegistrationSettings.CINEMATIC_HOST_BIND);
        String address = bind.isBlank() || "0.0.0.0".equals(bind) || "::".equals(bind) ? "127.0.0.1" : bind;
        URI uri = URI.create("http://" + address + ":" + getPort() + URI.create(pack.url()).getRawPath());
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build()) {
            HttpResponse<byte[]> response = client.send(
                HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(3)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
            if (response.statusCode() != 200) {
                plugin.getLogger().warning("Cinematic resource pack self-check returned HTTP "
                    + response.statusCode() + " for " + uri);
            } else if (!pack.sha1().equals(sha1(response.body()))) {
                plugin.getLogger().warning("Cinematic resource pack self-check returned unexpected content for " + uri);
            } else {
                plugin.getLogger().info("Cinematic resource pack self-check passed (HTTP 200, SHA-1 matches).");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        } catch (IOException exception) {
            plugin.getLogger().warning("Cinematic resource pack self-check could not download " + uri
                + ": " + exception.getMessage());
        }
    }

    private static boolean isUsableHttpUrl(String url) {
        try {
            URI uri = URI.create(url);
            return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                && uri.getHost() != null;
        } catch (IllegalArgumentException exception) {
            return false;
        }
    }

    private static boolean isLoopbackUrl(String url) {
        String host = URI.create(url).getHost();
        return host.equalsIgnoreCase("localhost") || host.startsWith("127.")
            || host.equals("::1") || host.equals("[::1]");
    }

    // Package visibility also allows a real HTTP integration test without starting a Bukkit server.
    void start(byte[] zip, String publicUrl, String bind, int port) throws IOException {
        URI base = URI.create(publicUrl);
        if (!("http".equalsIgnoreCase(base.getScheme()) || "https".equalsIgnoreCase(base.getScheme()))
            || base.getHost() == null || base.getUserInfo() != null || base.getQuery() != null
            || base.getFragment() != null || port < 0 || port > 65535) {
            throw new IllegalArgumentException("Invalid public URL or listen port");
        }
        String digest = sha1(zip);
        String url = publicUrl.replaceAll("/+$", "") + "/authme-login-" + digest + ".zip";
        String path = URI.create(url).getRawPath();
        server = HttpServer.create(new InetSocketAddress(bind, port), 16);
        executor = new ThreadPoolExecutor(2, 2, 0, TimeUnit.SECONDS, new ArrayBlockingQueue<>(16), runnable -> {
            Thread thread = new Thread(runnable, "AuthMe-cinematic-download");
            thread.setDaemon(true);
            return thread;
        });
        server.setExecutor(executor);
        server.createContext("/", exchange -> serve(exchange, path, zip));
        server.start();
        pack = new Pack(url, digest);
    }

    int getPort() {
        return server.getAddress().getPort();
    }

    private static void serve(HttpExchange exchange, String path, byte[] zip) throws IOException {
        try (exchange) {
            if (!path.equals(exchange.getRequestURI().getRawPath())) {
                exchange.sendResponseHeaders(404, -1);
            } else if (!("GET".equals(exchange.getRequestMethod()) || "HEAD".equals(exchange.getRequestMethod()))) {
                exchange.getResponseHeaders().set("Allow", "GET, HEAD");
                exchange.sendResponseHeaders(405, -1);
            } else {
                exchange.getResponseHeaders().set("Content-Type", "application/zip");
                exchange.getResponseHeaders().set("Cache-Control", "public, max-age=31536000, immutable");
                exchange.getResponseHeaders().set("Content-Length", Integer.toString(zip.length));
                exchange.sendResponseHeaders(200, "HEAD".equals(exchange.getRequestMethod()) ? -1 : zip.length);
                if ("GET".equals(exchange.getRequestMethod())) {
                    exchange.getResponseBody().write(zip);
                }
            }
        }
    }

    static byte[] buildPack(byte[][] images, int maxFormat) throws IOException {
        if (images.length != 2 || maxFormat < 64) {
            throw new IllegalArgumentException("Two PNGs and maxPackFormat >= 64 are required");
        }
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            String metadata = "{\"pack\":{\"pack_format\":64,\"supported_formats\":{\"min_inclusive\":64,"
                + "\"max_inclusive\":" + maxFormat + "},\"min_format\":64,\"max_format\":" + maxFormat
                + ",\"description\":\"AuthMe cinematic login\"}}";
            put(zip, "pack.mcmeta", metadata.getBytes(StandardCharsets.UTF_8));
            StringBuilder font = new StringBuilder("{\"providers\":[");
            float rewind = 0;
            for (int i = 0; i < images.length; i++) {
                byte[] png = images[i];
                if (png.length < 24 || ByteBuffer.wrap(png).getLong() != 0x89504e470d0a1a0aL
                    || ByteBuffer.wrap(png, 12, 4).getInt() != 0x49484452) {
                    throw new IllegalArgumentException("Background must be a PNG");
                }
                int width = ByteBuffer.wrap(png, 16, 4).getInt();
                int height = ByteBuffer.wrap(png, 20, 4).getInt();
                if (width < 1 || height < 1 || width > 4096 || height > 4096) {
                    throw new IllegalArgumentException("PNG dimensions must be in 1..4096");
                }
                rewind = Math.max(rewind, ((int) (width * 256.0f / height + 0.5f) + 1) / 2.0f);
                String name = "background-%02d.png".formatted(i + 1);
                put(zip, "assets/authme/textures/ui/" + name, png);
                if (i > 0) {
                    font.append(',');
                }
                font.append("{\"type\":\"bitmap\",\"file\":\"authme:ui/").append(name)
                    .append("\",\"height\":256,\"ascent\":-16,\"chars\":[\"").append((char) (0xe100 + i)).append("\"]}");
            }
            font.append(",{\"type\":\"space\",\"advances\":{\"\\uE102\":-").append(rewind).append("}}]}");
            put(zip, "assets/authme/font/cinematic.json", font.toString().getBytes(StandardCharsets.UTF_8));
        }
        return bytes.toByteArray();
    }

    private static void put(ZipOutputStream zip, String name, byte[] data) throws IOException {
        ZipEntry entry = new ZipEntry(name);
        entry.setTime(0);
        zip.putNextEntry(entry);
        zip.write(data);
        zip.closeEntry();
    }

    private static String sha1(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-1").digest(data));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    @Override
    public void close() {
        pack = null;
        automaticAddress = false;
        if (server != null) {
            server.stop(0);
            server = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }
}
