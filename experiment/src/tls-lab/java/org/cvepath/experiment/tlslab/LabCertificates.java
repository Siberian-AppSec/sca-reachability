package org.cvepath.experiment.tlslab;

import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.time.Instant;
import java.util.Date;

import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.ExtendedKeyUsage;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.asn1.x509.KeyPurposeId;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

/**
 * Локальный удостоверяющий центр TLS-лаборатории: тестовый CA и два сертификата
 * шлюза (SAN dNSName:localhost и SAN iPAddress:127.0.0.1).
 *
 * <p>Сертификаты создаются только локально (bcpkix изолированного classpath),
 * сохраняются в PKCS12-хранилищах и переиспользуются между запусками.
 * Хранилище доверия содержит только лабораторный CA — никакие системные
 * хранилища не используются.</p>
 */
final class LabCertificates {

    static final char[] PASSWORD = "changeit".toCharArray();
    static final String CA_SUBJECT = "CN=CVE-Path Lab Root CA,O=CVE-Path Lab";
    static final String GW_SUBJECT = "CN=legacy-gateway.cvepath.lab,O=CVE-Path Lab";
    static final String GATEWAY_HOSTNAME = "localhost";
    static final String GATEWAY_IP = "127.0.0.1";

    private record LeafCertificate(PrivateKey privateKey, X509Certificate certificate) {
    }

    private final Path correctKeystore;
    private final Path ipOnlyKeystore;
    private final Path truststore;
    private final X509Certificate caCertificate;

    private LabCertificates(Path correctKeystore, Path ipOnlyKeystore, Path truststore, X509Certificate caCertificate) {
        this.correctKeystore = correctKeystore;
        this.ipOnlyKeystore = ipOnlyKeystore;
        this.truststore = truststore;
        this.caCertificate = caCertificate;
    }

    static LabCertificates ensureGenerated(Path workDir) throws Exception {
        Path correct = workDir.resolve("gw-correct.p12");
        Path ipOnly = workDir.resolve("gw-ip-only.p12");
        Path trust = workDir.resolve("trust.p12");
        if (Files.exists(correct) && Files.exists(ipOnly) && Files.exists(trust)) {
            KeyStore ks = KeyStore.getInstance("PKCS12");
            try (InputStream in = Files.newInputStream(trust)) {
                ks.load(in, PASSWORD);
            }
            X509Certificate ca = (X509Certificate) ks.getCertificate("labca");
            if (ca != null) {
                System.out.println("[LAB] Сертификаты лаборатории найдены: " + workDir.toAbsolutePath());
                return new LabCertificates(correct, ipOnly, trust, ca);
            }
        }
        System.out.println("[LAB] Генерация сертификатов лаборатории в " + workDir.toAbsolutePath());
        return generate(workDir, correct, ipOnly, trust);
    }

    private static LabCertificates generate(Path workDir, Path correct, Path ipOnly, Path trust) throws Exception {
        Files.createDirectories(workDir);
        SecureRandom random = new SecureRandom();
        KeyPairGenerator keyGen = KeyPairGenerator.getInstance("RSA");
        keyGen.initialize(2048);

        Instant notBefore = Instant.now().minus(Duration.ofDays(1));
        Instant notAfter = Instant.now().plus(Duration.ofDays(3650));

        KeyPair caKey = keyGen.generateKeyPair();
        X509Certificate caCert = buildSelfSigned(caKey, notBefore, notAfter);

        LeafCertificate correctLeaf = buildLeaf(caKey, caCert, keyGen.generateKeyPair(),
                new GeneralName(GeneralName.dNSName, GATEWAY_HOSTNAME), notBefore, notAfter);
        LeafCertificate ipOnlyLeaf = buildLeaf(caKey, caCert, keyGen.generateKeyPair(),
                new GeneralName(GeneralName.iPAddress, GATEWAY_IP), notBefore, notAfter);

        writeServerKeystore(correct, correctLeaf.privateKey(),
                new X509Certificate[]{correctLeaf.certificate(), caCert});
        writeServerKeystore(ipOnly, ipOnlyLeaf.privateKey(),
                new X509Certificate[]{ipOnlyLeaf.certificate(), caCert});

        KeyStore trustKs = KeyStore.getInstance("PKCS12");
        trustKs.load(null, null);
        trustKs.setCertificateEntry("labca", caCert);
        store(trustKs, trust);

        System.out.println("[LAB] CA: " + CA_SUBJECT + "; шлюз: " + GW_SUBJECT
                + "; SAN gw-correct=dNSName:" + GATEWAY_HOSTNAME + "; SAN gw-ip-only=iPAddress:" + GATEWAY_IP
                + "; serial CA=" + caCert.getSerialNumber() + ", random=" + random.nextInt());
        return new LabCertificates(correct, ipOnly, trust, caCert);
    }

    private static X509Certificate buildSelfSigned(KeyPair keyPair, Instant notBefore, Instant notAfter)
            throws Exception {
        return new JcaX509CertificateConverter().getCertificate(new JcaX509v3CertificateBuilder(
                new X500Name(CA_SUBJECT),
                BigInteger.valueOf(1),
                Date.from(notBefore), Date.from(notAfter),
                new X500Name(CA_SUBJECT),
                keyPair.getPublic())
                .addExtension(Extension.basicConstraints, true, new BasicConstraints(true))
                .addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.keyCertSign | KeyUsage.cRLSign))
                .build(new JcaContentSignerBuilder("SHA256withRSA").build(keyPair.getPrivate())));
    }

    private static LeafCertificate buildLeaf(KeyPair caKey, X509Certificate caCert, KeyPair leafKey,
            GeneralName san, Instant notBefore, Instant notAfter) throws Exception {
        X509Certificate cert = new JcaX509CertificateConverter().getCertificate(new JcaX509v3CertificateBuilder(
                caCert,
                BigInteger.valueOf(System.nanoTime()),
                Date.from(notBefore), Date.from(notAfter),
                new X500Name(GW_SUBJECT),
                leafKey.getPublic())
                .addExtension(Extension.basicConstraints, true, new BasicConstraints(false))
                .addExtension(Extension.keyUsage, true, new KeyUsage(KeyUsage.digitalSignature))
                .addExtension(Extension.extendedKeyUsage, true,
                        new ExtendedKeyUsage(new KeyPurposeId[]{KeyPurposeId.id_kp_serverAuth}))
                .addExtension(Extension.subjectAlternativeName, false, new GeneralNames(new GeneralName[]{san}))
                .build(new JcaContentSignerBuilder("SHA256withRSA").build(caKey.getPrivate())));
        return new LeafCertificate(leafKey.getPrivate(), cert);
    }

    private static void writeServerKeystore(Path file, PrivateKey key, X509Certificate[] chain) throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        ks.load(null, null);
        ks.setKeyEntry("gw", key, PASSWORD, chain);
        store(ks, file);
    }

    private static void store(KeyStore ks, Path file) throws Exception {
        try (OutputStream out = Files.newOutputStream(file)) {
            ks.store(out, PASSWORD);
        }
    }

    Path keystore(boolean correctCertificate) {
        return correctCertificate ? correctKeystore : ipOnlyKeystore;
    }

    Path truststore() {
        return truststore;
    }

    X509Certificate caCertificate() {
        return caCertificate;
    }
}
