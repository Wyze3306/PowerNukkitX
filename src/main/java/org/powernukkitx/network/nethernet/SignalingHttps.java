package org.powernukkitx.network.nethernet;

import lombok.extern.slf4j.Slf4j;
import org.cloudburstmc.netty.channel.nethernet.signaling.NetherNetHTTPServerSignaling;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.cert.CertificateParsingException;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/**
 * Answers the signalling endpoint over HTTPS as well as plain HTTP, on the same TCP port.
 * <p>
 * Over plain HTTP the client cannot tell who answers it, so the first join to a server shows a
 * trust prompt, and a player still reading it when the handshake times out never gets in. A
 * certificate for the name players type lets the client check the server itself and skip the
 * prompt. Players who join by IP, or by a name the certificate does not cover, keep the prompt.
 */
@Slf4j
public final class SignalingHttps {

    /**
     * How long before expiry the startup log starts warning. The certificate is only read at
     * startup, so a renewal reaches players at the next restart.
     */
    static final Duration EXPIRY_WARNING = Duration.ofDays(14);

    private SignalingHttps() {
    }

    /**
     * Hands the certificate to the signalling, or leaves it on plain HTTP and says why. It never
     * throws: a certificate that cannot be served must not keep the server from starting.
     *
     * @param dataPath    the folder relative paths are resolved against
     * @param certificate PEM certificate chain, empty when HTTPS is not wanted
     * @param privateKey  unencrypted PEM private key of that certificate
     * @return the names the certificate covers when HTTPS is on, empty otherwise
     */
    public static List<String> apply(NetherNetHTTPServerSignaling.Builder builder, Path dataPath,
                                     String certificate, String privateKey, Instant now) {
        boolean noCertificate = certificate == null || certificate.isBlank();
        boolean noKey = privateKey == null || privateKey.isBlank();
        if (noCertificate && noKey) {
            return List.of();
        }
        if (noCertificate || noKey) {
            log.error("NetherNet HTTPS needs both https-certificate and https-private-key, "
                + "signalling stays on plain HTTP");
            return List.of();
        }

        File certificateFile = dataPath.resolve(certificate.trim()).toFile();
        File keyFile = dataPath.resolve(privateKey.trim()).toFile();
        X509Certificate leaf;
        try {
            leaf = leaf(certificateFile.toPath());
        } catch (Exception e) {
            log.error("NetherNet HTTPS is off, the certificate {} cannot be read ({}); signalling stays on "
                + "plain HTTP", certificateFile, e.getMessage());
            return List.of();
        }

        Instant notBefore = leaf.getNotBefore().toInstant();
        Instant notAfter = leaf.getNotAfter().toInstant();
        if (!notAfter.isAfter(now)) {
            log.error("NetherNet HTTPS is off, the certificate {} expired on {}; signalling stays on plain HTTP",
                certificateFile, notAfter);
            return List.of();
        }
        if (notBefore.isAfter(now)) {
            log.error("NetherNet HTTPS is off, the certificate {} is only valid from {}; signalling stays on "
                + "plain HTTP", certificateFile, notBefore);
            return List.of();
        }

        try {
            builder.setHttpsPem(certificateFile, keyFile);
        } catch (RuntimeException e) {
            log.error("NetherNet HTTPS is off ({}); signalling stays on plain HTTP", e.getMessage());
            return List.of();
        }
        // The builder refuses plain HTTP with 426 once it has a certificate. A player who joins by IP,
        // or by a name the certificate does not cover, cannot finish TLS and falls back to plain HTTP:
        // refusing it would lock them out instead of showing them the trust prompt.
        builder.setRequiresTls(false);

        List<String> names = names(leaf);
        log.info("NetherNet signalling also answers over HTTPS for {}, certificate valid until {}", names, notAfter);
        if (notAfter.isBefore(now.plus(EXPIRY_WARNING))) {
            log.warn("The NetherNet HTTPS certificate {} expires on {}. Renew it, then restart to serve the new one",
                certificateFile, notAfter);
        }
        return names;
    }

    /**
     * The first certificate of the chain, the one that names the server.
     */
    static X509Certificate leaf(Path pem) throws Exception {
        try (InputStream in = Files.newInputStream(pem)) {
            Collection<? extends Certificate> chain = CertificateFactory.getInstance("X.509").generateCertificates(in);
            for (Certificate certificate : chain) {
                if (certificate instanceof X509Certificate x509) {
                    return x509;
                }
            }
        }
        throw new IllegalArgumentException("no certificate in the file");
    }

    /**
     * The DNS names and addresses a certificate covers, or its subject when it lists none.
     */
    static List<String> names(X509Certificate certificate) {
        List<String> names = new ArrayList<>();
        try {
            Collection<List<?>> alternatives = certificate.getSubjectAlternativeNames();
            if (alternatives != null) {
                for (List<?> entry : alternatives) {
                    // 2 is a DNS name and 7 an IP address, per RFC 5280
                    if (entry.size() >= 2 && (Integer.valueOf(2).equals(entry.get(0))
                        || Integer.valueOf(7).equals(entry.get(0)))) {
                        names.add(String.valueOf(entry.get(1)));
                    }
                }
            }
        } catch (CertificateParsingException ignored) {
            // Falls back to the subject below
        }
        if (names.isEmpty()) {
            names.add(certificate.getSubjectX500Principal().getName());
        }
        return names;
    }
}
