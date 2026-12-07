package org.cvepath.experiment.tlslab;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLServerSocket;
import javax.net.ssl.SSLServerSocketFactory;
import javax.net.ssl.SSLSocket;

/**
 * Локальный эмулятор устаревшего HTTPS-шлюза внешнего архива документов.
 *
 * <p>Слушает только 127.0.0.1 на выделенном (эфемерном) порту, обслуживает
 * запросы метаданных архива. Серверная сторона использует штатный SunJSSE
 * (провайдер сервера не влияет на исследуемую клиентскую проверку hostname в
 * BCJSSE); сертификат шлюза выбирается сценарием.</p>
 */
final class LabGatewayServer {

    static final String METADATA_BODY =
            "{\"archiveId\":\"LAB-ARCHIVE\",\"documents\":42,\"gateway\":\"legacy-https-gateway\"}";

    private final SSLServerSocket serverSocket;
    private final List<String> log = new CopyOnWriteArrayList<>();
    private final List<String> serverCertificateSan;

    private Thread acceptThread;

    private LabGatewayServer(SSLServerSocket serverSocket, List<String> serverCertificateSan) {
        this.serverSocket = serverSocket;
        this.serverCertificateSan = serverCertificateSan;
    }

    static LabGatewayServer start(Path keystore, char[] password) throws Exception {
        KeyStore ks = KeyStore.getInstance("PKCS12");
        try (InputStream in = Files.newInputStream(keystore)) {
            ks.load(in, password);
        }
        KeyManagerFactory kmf = KeyManagerFactory.getInstance("SunX509");
        kmf.init(ks, password);
        SSLContext ctx = SSLContext.getInstance("TLS", "SunJSSE");
        ctx.init(kmf.getKeyManagers(), null, null);
        SSLServerSocketFactory factory = ctx.getServerSocketFactory();
        SSLServerSocket server = (SSLServerSocket) factory.createServerSocket();
        server.bind(new InetSocketAddress("127.0.0.1", 0));
        server.setSoTimeout((int) TimeUnit.SECONDS.toMillis(30));

        X509Certificate cert = (X509Certificate) ks.getCertificateChain("gw")[0];
        List<String> sans = sansOf(cert);
        LabGatewayServer labServer = new LabGatewayServer(server, sans);
        labServer.acceptThread = new Thread(labServer::acceptLoop, "lab-gateway-" + server.getLocalPort());
        labServer.acceptThread.setDaemon(true);
        labServer.acceptThread.start();

        System.out.println("[GATEWAY] Слушает 127.0.0.1:" + server.getLocalPort()
                + "; сертификат: " + cert.getSubjectX500Principal()
                + "; SAN=" + sans + "; эмитент=" + cert.getIssuerX500Principal());
        return labServer;
    }

    private void acceptLoop() {
        int served = 0;
        while (served < 3) {
            try (SSLSocket socket = (SSLSocket) serverSocket.accept()) {
                log.add("Принято соединение от " + socket.getRemoteSocketAddress()
                        + ", SNI(вид сервера)=" + socket.getSSLParameters().getServerNames());
                handleRequest(socket);
                served++;
            } catch (SocketTimeoutException e) {
                return;
            } catch (Exception e) {
                log.add("Ошибка соединения: " + e);
                return;
            }
        }
    }

    private void handleRequest(Socket socket) throws Exception {
        BufferedReader reader = new BufferedReader(
                new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8));
        String line;
        while ((line = reader.readLine()) != null && !line.isEmpty()) {
            if (line.startsWith("GET")) {
                log.add("HTTP-запрос: " + line);
            }
        }
        byte[] body = METADATA_BODY.getBytes(StandardCharsets.UTF_8);
        String head = "HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nContent-Length: "
                + body.length + "\r\nConnection: close\r\n\r\n";
        OutputStream out = socket.getOutputStream();
        out.write(head.getBytes(StandardCharsets.UTF_8));
        out.write(body);
        out.flush();
    }

    void stop() {
        try {
            serverSocket.close();
        } catch (Exception e) {
            // ignore
        }
    }

    int port() {
        return serverSocket.getLocalPort();
    }

    List<String> logSnapshot() {
        return new ArrayList<>(log);
    }

    List<String> serverCertificateSan() {
        return serverCertificateSan;
    }

    private static List<String> sansOf(X509Certificate cert) throws java.security.cert.CertificateParsingException {
        List<String> result = new ArrayList<>();
        Collection<List<?>> sans = cert.getSubjectAlternativeNames();
        if (sans != null) {
            for (List<?> san : sans) {
                int type = (Integer) san.get(0);
                String label = switch (type) {
                    case 2 -> "DNS";
                    case 7 -> "IP";
                    default -> "type-" + type;
                };
                result.add(label + ":" + san.get(1));
            }
        }
        return result;
    }
}
