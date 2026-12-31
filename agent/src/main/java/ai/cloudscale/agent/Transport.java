package ai.cloudscale.agent;

import java.io.InputStream;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyStore;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Duration;
import java.util.Base64;
import javax.net.ssl.KeyManager;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.TrustManagerFactory;

final class Transport {
    private static Certificate[] certificates(Path file) throws Exception {
        try (InputStream in = Files.newInputStream(file)) {
            return CertificateFactory.getInstance("X.509").generateCertificates(in).toArray(Certificate[]::new);
        }
    }

    static HttpClient client(Path dir) throws Exception {
        TrustManager[] trust = null;
        KeyManager[] identity = null;
        var ca = dir.resolve("ca.crt");
        if (Files.exists(ca)) {
            var roots = KeyStore.getInstance("PKCS12");
            roots.load(null, null);
            for (Certificate cert : certificates(ca)) roots.setCertificateEntry("ca" + roots.size(), cert);
            var factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
            factory.init(roots);
            trust = factory.getTrustManagers();
        }
        Path certificate = dir.resolve("tls.crt"), key = dir.resolve("tls.key");
        if (Files.exists(certificate) || Files.exists(key)) {
            var chain = certificates(certificate);
            var pem = Files.readString(key).replace("-----BEGIN PRIVATE KEY-----", "")
                    .replace("-----END PRIVATE KEY-----", "");
            var pkcs8 = new PKCS8EncodedKeySpec(Base64.getMimeDecoder().decode(pem));
            var privateKey = KeyFactory.getInstance(chain[0].getPublicKey().getAlgorithm()).generatePrivate(pkcs8);
            var store = KeyStore.getInstance("PKCS12");
            store.load(null, null);
            store.setKeyEntry("agent", privateKey, new char[0], chain);
            var factory = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
            factory.init(store, new char[0]);
            identity = factory.getKeyManagers();
        }
        var ssl = SSLContext.getInstance("TLS");
        ssl.init(identity, trust, null);
        return HttpClient.newBuilder().sslContext(ssl).connectTimeout(Duration.ofSeconds(5)).build();
    }
}
