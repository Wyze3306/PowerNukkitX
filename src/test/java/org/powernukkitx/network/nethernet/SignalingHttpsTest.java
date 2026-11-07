package org.powernukkitx.network.nethernet;

import io.netty.bootstrap.ServerBootstrap;
import io.netty.channel.Channel;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.nio.NioEventLoopGroup;
import org.cloudburstmc.netty.channel.nethernet.NetherNetChannelFactory;
import org.cloudburstmc.netty.channel.nethernet.signaling.NetherNetHTTPServerSignaling;
import org.cloudburstmc.netty.util.nethernet.OperatorIdentity;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import tel.schich.libdatachannel.LibDataChannelArchDetect;

import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManagerFactory;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.security.KeyStore;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The signalling endpoint answers HTTPS and plain HTTP on one port once it has a certificate, and
 * stays on plain HTTP, without failing, whenever the certificate cannot be served.
 */
class SignalingHttpsTest {

    private static final Path CERTIFICATES = Path.of(resource("nethernet/https"));
    private static final String CERTIFICATE = "localhost-cert.pem";
    private static final String KEY = "localhost-key.pem";

    @BeforeAll
    static void loadNative() {
        LibDataChannelArchDetect.initialize();
    }

    @Test
    void answersHttpsAndPlainHttpOnTheSamePort() throws Exception {
        withSignaling(builder -> assertEquals(List.of("localhost", "127.0.0.1"),
            SignalingHttps.apply(builder, CERTIFICATES, CERTIFICATE, KEY, Instant.now())), port -> {
            HttpResponse<String> secure = get(trustingTestCertificate(), "https", port);
            assertEquals(200, secure.statusCode());
            assertTrue(secure.body().startsWith("{"), secure.body());

            // Players who join by IP cannot finish TLS and fall back to plain HTTP: it must stay served
            HttpResponse<String> plain = get(HttpClient.newBuilder(), "http", port);
            assertEquals(200, plain.statusCode());
            assertTrue(plain.body().startsWith("{"), plain.body());
        });
    }

    @Test
    void withoutCertificateOnlyPlainHttpIsServed() throws Exception {
        withSignaling(builder -> assertEquals(List.of(),
            SignalingHttps.apply(builder, CERTIFICATES, "", "", Instant.now())), port -> {
            assertThrows(IOException.class, () -> get(trustingTestCertificate(), "https", port));
            assertEquals(200, get(HttpClient.newBuilder(), "http", port).statusCode());
        });
    }

    @Test
    void aMissingKeyLeavesPlainHttp() throws Exception {
        withSignaling(builder -> assertEquals(List.of(),
            SignalingHttps.apply(builder, CERTIFICATES, CERTIFICATE, "missing-key.pem", Instant.now())), port -> {
            assertThrows(IOException.class, () -> get(trustingTestCertificate(), "https", port));
            assertEquals(200, get(HttpClient.newBuilder(), "http", port).statusCode());
        });
    }

    @Test
    void anUnreadableCertificateLeavesPlainHttp() {
        NetherNetHTTPServerSignaling.Builder builder = new NetherNetHTTPServerSignaling.Builder();
        assertEquals(List.of(), SignalingHttps.apply(builder, CERTIFICATES, KEY, KEY, Instant.now()));
        assertEquals(List.of(), SignalingHttps.apply(builder, CERTIFICATES, "missing-cert.pem", KEY, Instant.now()));
    }

    @Test
    void halfTheSettingsLeavePlainHttp() {
        NetherNetHTTPServerSignaling.Builder builder = new NetherNetHTTPServerSignaling.Builder();
        assertEquals(List.of(), SignalingHttps.apply(builder, CERTIFICATES, CERTIFICATE, " ", Instant.now()));
        assertEquals(List.of(), SignalingHttps.apply(builder, CERTIFICATES, null, KEY, Instant.now()));
    }

    @Test
    void anExpiredCertificateIsNotServed() {
        NetherNetHTTPServerSignaling.Builder builder = new NetherNetHTTPServerSignaling.Builder();
        Instant afterExpiry = Instant.parse("2200-01-01T00:00:00Z");
        assertEquals(List.of(), SignalingHttps.apply(builder, CERTIFICATES, CERTIFICATE, KEY, afterExpiry));

        Instant beforeIssue = Instant.parse("2000-01-01T00:00:00Z");
        assertEquals(List.of(), SignalingHttps.apply(builder, CERTIFICATES, CERTIFICATE, KEY, beforeIssue));
    }

    @Test
    void absolutePathsAreKeptAsTheyAre() {
        NetherNetHTTPServerSignaling.Builder builder = new NetherNetHTTPServerSignaling.Builder();
        String certificate = CERTIFICATES.resolve(CERTIFICATE).toAbsolutePath().toString();
        String key = CERTIFICATES.resolve(KEY).toAbsolutePath().toString();
        assertEquals(List.of("localhost", "127.0.0.1"),
            SignalingHttps.apply(builder, Path.of("/nonexistent"), certificate, key, Instant.now()));
    }

    private interface PortCheck {
        void run(int port) throws Exception;
    }

    private static void withSignaling(Consumer<NetherNetHTTPServerSignaling.Builder> https, PortCheck check)
        throws Exception {
        NetherNetHTTPServerSignaling.Builder builder = new NetherNetHTTPServerSignaling.Builder()
            .setIdentity(OperatorIdentity.generate("PowerNukkitX Test"))
            .setServeHttp(true);
        https.accept(builder);
        NetherNetHTTPServerSignaling signaling = builder.build();

        int port;
        try (ServerSocket probe = new ServerSocket(0)) {
            port = probe.getLocalPort();
        }

        EventLoopGroup group = new NioEventLoopGroup(1);
        try {
            Channel channel = new ServerBootstrap()
                .group(group)
                .channelFactory(NetherNetChannelFactory.server(signaling))
                .childHandler(new ChannelInitializer<>() {
                    @Override
                    protected void initChannel(Channel ch) {
                    }
                })
                .bind(new InetSocketAddress("127.0.0.1", port))
                .syncUninterruptibly()
                .channel();
            try {
                check.run(port);
            } finally {
                channel.close().syncUninterruptibly();
            }
        } finally {
            group.shutdownGracefully();
        }
    }

    private static HttpResponse<String> get(HttpClient.Builder client, String scheme, int port) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(scheme + "://127.0.0.1:" + port + "/v1/join"))
            .timeout(Duration.ofSeconds(5))
            .GET()
            .build();
        return client.version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(5))
            .build()
            .send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static HttpClient.Builder trustingTestCertificate() throws Exception {
        KeyStore trusted = KeyStore.getInstance(KeyStore.getDefaultType());
        trusted.load(null, null);
        trusted.setCertificateEntry("test", SignalingHttps.leaf(CERTIFICATES.resolve(CERTIFICATE)));
        TrustManagerFactory factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        factory.init(trusted);
        SSLContext context = SSLContext.getInstance("TLS");
        context.init(null, factory.getTrustManagers(), null);
        return HttpClient.newBuilder().sslContext(context);
    }

    private static URI resource(String name) {
        try {
            return SignalingHttpsTest.class.getClassLoader().getResource(name).toURI();
        } catch (URISyntaxException e) {
            throw new IllegalStateException(e);
        }
    }
}
