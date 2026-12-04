package com.cazka.core.integration.device;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;
import java.util.Collection;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;

/**
 * Builds an mTLS {@link SSLSocketFactory} for AWS IoT Core from PEM-encoded strings injected via
 * Spring Cloud Config (without mounting {@code .pem} files on disk). Supports both PKCS#8 ({@code
 * BEGIN PRIVATE KEY}) and PKCS#1 ({@code BEGIN RSA PRIVATE KEY}) private keys.
 */
final class PemSslSocketFactoryBuilder {

    private static final byte[] RSA_ALGORITHM_IDENTIFIER =
            new byte[] {
                0x30,
                0x0d,
                0x06,
                0x09,
                0x2a,
                (byte) 0x86,
                0x48,
                (byte) 0x86,
                (byte) 0xf7,
                0x0d,
                0x01,
                0x01,
                0x01,
                0x05,
                0x00
            };

    private PemSslSocketFactoryBuilder() {}

    static SSLSocketFactory build(String rootCaPem, String certificatePem, String privateKeyPem)
            throws Exception {
        Collection<? extends Certificate> caCerts = parseCertificates(rootCaPem, "rootCaPem");
        Collection<? extends Certificate> clientCerts =
                parseCertificates(certificatePem, "certificatePem");
        PrivateKey privateKey = parsePrivateKey(privateKeyPem);

        KeyStore trustStore = KeyStore.getInstance(KeyStore.getDefaultType());
        trustStore.load(null, null);
        int caIndex = 0;
        for (Certificate caCert : caCerts) {
            trustStore.setCertificateEntry("aws-iot-ca-" + caIndex++, caCert);
        }

        TrustManagerFactory tmf =
                TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());
        tmf.init(trustStore);

        char[] emptyPassword = new char[0];
        KeyStore keyStore = KeyStore.getInstance(KeyStore.getDefaultType());
        keyStore.load(null, null);
        keyStore.setKeyEntry(
                "aws-iot-client",
                privateKey,
                emptyPassword,
                clientCerts.toArray(Certificate[]::new));

        KeyManagerFactory kmf =
                KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(keyStore, emptyPassword);

        SSLContext sslContext = SSLContext.getInstance("TLSv1.2");
        sslContext.init(kmf.getKeyManagers(), tmf.getTrustManagers(), new SecureRandom());
        return sslContext.getSocketFactory();
    }

    private static Collection<? extends Certificate> parseCertificates(String pem, String fieldName)
            throws Exception {
        if (pem == null || pem.isBlank()) {
            throw new IllegalArgumentException(fieldName + " must not be blank");
        }
        String normalized = normalizePem(pem);
        CertificateFactory cf = CertificateFactory.getInstance("X.509");
        try (ByteArrayInputStream in =
                new ByteArrayInputStream(normalized.getBytes(StandardCharsets.UTF_8))) {
            Collection<? extends Certificate> certs = cf.generateCertificates(in);
            if (certs.isEmpty()) {
                throw new IllegalArgumentException("No X.509 certificate found in " + fieldName);
            }
            return certs;
        }
    }

    static PrivateKey parsePrivateKey(String pem) throws Exception {
        if (pem == null || pem.isBlank()) {
            throw new IllegalArgumentException("privateKeyPem must not be blank");
        }
        String normalized = normalizePem(pem);
        boolean isPkcs1Rsa = normalized.contains("BEGIN RSA PRIVATE KEY");
        String base64Body =
                normalized
                        .replace("-----BEGIN PRIVATE KEY-----", "")
                        .replace("-----END PRIVATE KEY-----", "")
                        .replace("-----BEGIN RSA PRIVATE KEY-----", "")
                        .replace("-----END RSA PRIVATE KEY-----", "")
                        .replaceAll("\\s+", "");
        byte[] derBytes = Base64.getDecoder().decode(base64Body);
        byte[] pkcs8Bytes = isPkcs1Rsa ? wrapPkcs1InPkcs8(derBytes) : derBytes;
        PKCS8EncodedKeySpec keySpec = new PKCS8EncodedKeySpec(pkcs8Bytes);
        try {
            return KeyFactory.getInstance("RSA").generatePrivate(keySpec);
        } catch (Exception rsaEx) {
            if (!isPkcs1Rsa) {
                return KeyFactory.getInstance("EC").generatePrivate(keySpec);
            }
            throw rsaEx;
        }
    }

    private static byte[] wrapPkcs1InPkcs8(byte[] pkcs1Bytes) {
        ByteArrayOutputStream inner = new ByteArrayOutputStream();
        // Version INTEGER 0
        inner.write(0x02);
        inner.write(0x01);
        inner.write(0x00);
        // AlgorithmIdentifier (rsaEncryption)
        inner.writeBytes(RSA_ALGORITHM_IDENTIFIER);
        // OCTET STRING wrapping PKCS#1 key
        inner.write(0x04);
        writeDerLength(inner, pkcs1Bytes.length);
        inner.writeBytes(pkcs1Bytes);

        byte[] innerBytes = inner.toByteArray();
        ByteArrayOutputStream outer = new ByteArrayOutputStream();
        outer.write(0x30);
        writeDerLength(outer, innerBytes.length);
        outer.writeBytes(innerBytes);
        return outer.toByteArray();
    }

    private static void writeDerLength(ByteArrayOutputStream out, int length) {
        if (length < 0x80) {
            out.write(length);
        } else if (length <= 0xFF) {
            out.write(0x81);
            out.write(length);
        } else if (length <= 0xFFFF) {
            out.write(0x82);
            out.write((length >> 8) & 0xFF);
            out.write(length & 0xFF);
        } else {
            out.write(0x83);
            out.write((length >> 16) & 0xFF);
            out.write((length >> 8) & 0xFF);
            out.write(length & 0xFF);
        }
    }

    private static String normalizePem(String pem) {
        return pem.replace("\\r\\n", "\n").replace("\\n", "\n").replace("\r\n", "\n").trim();
    }
}
