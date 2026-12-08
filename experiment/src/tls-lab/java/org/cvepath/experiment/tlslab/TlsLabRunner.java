package org.cvepath.experiment.tlslab;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Изолированный раннер TLS-лаборатории CVE-2024-34447.
 *
 * <p>Запускается отдельным JVM-процессом с classpath, содержащим ровно один
 * выпуск Bouncy Castle (уязвимый bctls-jdk18on 1.77 или исправленный 1.78),
 * чтобы не конфликтовать с bcprov-jdk15on 1.58 в основном приложении
 * (сценарий CVE-2018-1000613).</p>
 *
 * <p>Аргументы: {@code --scenario <метка>} {@code --cert correct|ip-only}
 * {@code --mode https-url|explicit-socket} {@code --host <имя>}
 * {@code --work-dir <каталог>} {@code --debug-wait <сек>}.</p>
 *
 * <p>В stdout печатает человекочитаемые доказательства, а итог — JSON между
 * маркерами TLS-LAB-JSON-BEGIN/END.</p>
 */
public final class TlsLabRunner {

    static final String JSON_BEGIN = "---TLS-LAB-JSON-BEGIN---";
    static final String JSON_END = "---TLS-LAB-JSON-END---";

    private static String scenario = "unnamed";
    private static String certKind = "correct";
    private static String mode = BcjsseArchiveClient.MODE_HTTPS_URL;
    private static String host = LabCertificates.GATEWAY_HOSTNAME;
    private static String workDir = "data/tls-lab";
    private static int debugWaitSeconds = 0;

    public static void main(String[] args) throws Exception {
        parseArgs(args);

        // Подавляем шум INFO/CONFIG от BCJSSE в консоль (доказательства пишем сами).
        java.util.logging.Logger root = java.util.logging.Logger.getLogger("");
        root.setLevel(java.util.logging.Level.WARNING);
        for (java.util.logging.Handler handler : root.getHandlers()) {
            handler.setLevel(java.util.logging.Level.WARNING);
        }

        System.out.println("[LAB] Сценарий " + scenario + ": сертификат " + certKind
                + ", режим клиента " + mode + ", hostname " + host
                + " (класс BCJSSE из classpath запуска: см. bcjsseProviderInfo)");

        LabCertificates certificates = LabCertificates.ensureGenerated(Path.of(workDir));
        LabGatewayServer gateway = LabGatewayServer.start(
                certificates.keystore("correct".equals(certKind)), LabCertificates.PASSWORD);

        if (debugWaitSeconds > 0) {
            System.out.println("[LAB] Пауза " + debugWaitSeconds
                    + " c перед клиентской фазой (для присоединения отладчика JDWP)");
            TimeUnit.SECONDS.sleep(debugWaitSeconds);
        }

        BcjsseArchiveClient client = new BcjsseArchiveClient();
        BcjsseArchiveClient.Result result = client.request(
                certificates.truststore(), LabCertificates.PASSWORD, host, gateway.port(), mode);

        List<String> gatewayLog = gateway.logSnapshot();
        gateway.stop();

        System.out.println("[EVIDENCE] Имя в сессии TLS (sessionPeerHost): " + result.sessionPeerHost);
        System.out.println("[EVIDENCE] Endpoint identification: " + result.endpointIdentificationAlgorithm);
        System.out.println("[EVIDENCE] SNI клиента: " + result.sniServerNames);
        System.out.println("[EVIDENCE] Handshake: " + (result.handshakeSucceeded ? "успешен" : "ошибка"));
        System.out.println("[GATEWAY-LOG] " + gatewayLog);
        System.out.println("[BCJSSE-LOG] " + result.bcjsseLog);

        String json = new LabJson()
                .put("scenario", scenario)
                .put("certificateKind", certKind)
                .put("clientMode", result.clientMode)
                .put("bcjsseProviderInfo", result.bcjsseProviderInfo)
                .put("bcCryptoProviderInfo", result.bcCryptoProviderInfo)
                .put("requestedUrl", result.requestedUrl)
                .put("requestedHostname", result.requestedHostname)
                .put("resolvedAddress", result.resolvedAddress)
                .put("gatewayListenAddress", "127.0.0.1:" + gateway.port())
                .put("serverCertificateSubject", LabCertificates.GW_SUBJECT)
                .put("serverCertificateIssuer", LabCertificates.CA_SUBJECT)
                .putArray("serverCertificateSan", "correct".equals(certKind)
                        ? List.of("DNS:" + host)
                        : List.of("IP:" + result.resolvedAddress))
                .put("sslSocketClass", result.sslSocketClass)
                .put("endpointIdentificationAlgorithm", result.endpointIdentificationAlgorithm)
                .put("sniServerNames", result.sniServerNames)
                .put("sessionPeerHost", result.sessionPeerHost)
                .put("handshakeSucceeded", result.handshakeSucceeded)
                .put("errorClass", result.errorClass)
                .put("errorMessage", result.errorMessage)
                .put("errorStack", LabJson.trimToSize(result.errorStack, 4000))
                .put("httpStatus", result.httpStatus == null ? null : String.valueOf(result.httpStatus))
                .put("responseBody", result.responseBody)
                .putArray("gatewayLog", gatewayLog)
                .putArray("bcjsseLog", result.bcjsseLog)
                .toJson();

        System.out.println(JSON_BEGIN);
        System.out.println(json);
        System.out.println(JSON_END);
    }

    private static void parseArgs(String[] args) {
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--scenario" -> scenario = args[++i];
                case "--cert" -> certKind = args[++i];
                case "--mode" -> mode = args[++i];
                case "--host" -> host = args[++i];
                case "--work-dir" -> workDir = args[++i];
                case "--debug-wait" -> debugWaitSeconds = Integer.parseInt(args[++i]);
                default -> throw new IllegalArgumentException("Неизвестный аргумент: " + args[i]);
            }
        }
    }

    private TlsLabRunner() {
    }
}
