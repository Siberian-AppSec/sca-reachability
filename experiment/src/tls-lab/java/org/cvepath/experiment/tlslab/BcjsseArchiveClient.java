package org.cvepath.experiment.tlslab;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.InetAddress;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.SecureRandom;
import java.security.Security;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManagerFactory;

import org.bouncycastle.jsse.provider.BouncyCastleJsseProvider;

/**
 * HTTPS-клиент к устаревшему шлюзу архива на BCJSSE.
 *
 * <p>Регистрирует криптопровайдер Bouncy Castle и JSSE-провайдер BCJSSE
 * (версия определяется classpath запуска: уязвимая 1.77 или исправленная 1.78),
 * строит SSLContext из лабораторного truststore и обращается к шлюзу.</p>
 *
 * <p>Два режима запроса:</p>
 * <ul>
 *   <li>{@code https-url} — штатный {@code HttpsURLConnection} с подстановкой
 *   фабрики BCJSSE (ровно сценарий из advisory: SSL-сокет создаётся JDK без
 *   явного hostname, endpoint identification включается самим HttpsURLConnection
 *   при стандартном HostnameVerifier);</li>
 *   <li>{@code explicit-socket} — сокет создаётся с явным указанием hostname
 *       ({@code createSocket(host, port)}) и endpoint identification "HTTPS".</li>
 * </ul>
 */
final class BcjsseArchiveClient {

    static final String MODE_HTTPS_URL = "https-url";
    static final String MODE_EXPLICIT_SOCKET = "explicit-socket";

    private SSLSocket observedSocket;
    private final List<String> bcjsseLog = new ArrayList<>();

    static final class Result {
        String bcjsseProviderInfo;
        String bcCryptoProviderInfo;
        String requestedUrl;
        String requestedHostname;
        String resolvedAddress;
        String clientMode;
        String sslSocketClass;
        String endpointIdentificationAlgorithm;
        String sniServerNames;
        String sessionPeerHost;
        boolean handshakeSucceeded;
        String errorClass;
        String errorMessage;
        String errorStack;
        Integer httpStatus;
        String responseBody;

        List<String> bcjsseLog = new ArrayList<>();
    }

    Result request(Path truststore, char[] truststorePassword, String host, int port, String mode) throws Exception {
        captureBcjsseLogs();

        Result result = new Result();
        result.requestedHostname = host;
        result.clientMode = mode;
        result.requestedUrl = "https://" + host + ":" + port + "/archive/metadata";

        // Штатная настройка BCJSSE: криптопровайдер BC + JSSE-провайдер BCJSSE.
        Security.insertProviderAt(new org.bouncycastle.jce.provider.BouncyCastleProvider(), 1);
        Security.insertProviderAt(new BouncyCastleJsseProvider(), 2);
        result.bcCryptoProviderInfo = Security.getProvider("BC").getInfo();
        result.bcjsseProviderInfo = Security.getProvider("BCJSSE").getInfo();

        InetAddress resolved = InetAddress.getByName(host);
        result.resolvedAddress = resolved.getHostAddress();
        System.out.println("[CLIENT] Провайдер BCJSSE: " + result.bcjsseProviderInfo);
        System.out.println("[CLIENT] Запрошенный hostname: " + host + " → разрешается в "
                + result.resolvedAddress + " (локальное разрешение, без изменения системных настроек)");

        KeyStore ts = KeyStore.getInstance("PKCS12");
        try (InputStream in = java.nio.file.Files.newInputStream(truststore)) {
            ts.load(in, truststorePassword);
        }
        TrustManagerFactory tmf = TrustManagerFactory.getInstance("PKIX", "BCJSSE");
        tmf.init(ts);
        SSLContext ctx = SSLContext.getInstance("TLS", "BCJSSE");
        ctx.init(null, tmf.getTrustManagers(), new SecureRandom());
        SSLSocketFactory factory = new RecordingSocketFactory(ctx.getSocketFactory());

        try {
            if (MODE_HTTPS_URL.equals(mode)) {
                // Сценарий advisory: HttpsURLConnection создаёт SSL-сокет без явного
                // hostname (createSocket() + connect), затем включает endpoint
                // identification "HTTPS" при стандартном HostnameVerifier.
                HttpsURLConnection connection = (HttpsURLConnection) new URL(result.requestedUrl).openConnection();
                connection.setSSLSocketFactory(factory);
                connection.setConnectTimeout(10_000);
                connection.setReadTimeout(10_000);
                result.httpStatus = connection.getResponseCode();
                StringBuilder body = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        body.append(line);
                    }
                }
                result.responseBody = body.toString();
            } else {
                // Контрольный сценарий: hostname задаётся явно при создании сокета.
                SSLSocket socket = (SSLSocket) factory.createSocket(host, port);
                SSLParameters parameters = socket.getSSLParameters();
                parameters.setEndpointIdentificationAlgorithm("HTTPS");
                socket.setSSLParameters(parameters);
                socket.startHandshake();
                String request = "GET /archive/metadata HTTP/1.1\r\nHost: " + host
                        + "\r\nConnection: close\r\n\r\n";
                socket.getOutputStream().write(request.getBytes(StandardCharsets.UTF_8));
                socket.getOutputStream().flush();
                StringBuilder response = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(socket.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        response.append(line).append('\n');
                    }
                }
                String statusLine = response.indexOf("\n") > 0 ? response.substring(0, response.indexOf("\n")) : "";
                result.httpStatus = statusLine.contains("200") ? 200 : null;
                int bodyStart = response.indexOf(METADATA_MARKER);
                result.responseBody = bodyStart >= 0
                        ? response.substring(bodyStart).trim()
                        : null;
            }
            result.handshakeSucceeded = true;
            System.out.println("[CLIENT] TLS handshake и запрос выполнены: HTTP " + result.httpStatus);
        } catch (Exception e) {
            result.handshakeSucceeded = false;
            result.errorClass = e.getClass().getName();
            result.errorMessage = e.getMessage();
            result.errorStack = stackOf(e);
            System.out.println("[CLIENT] TLS handshake/запрос завершился ошибкой: " + e);
            Throwable cause = e;
            while (cause.getCause() != null) {
                cause = cause.getCause();
                System.out.println("[CLIENT]   причина: " + cause);
            }
        }

        collectSocketEvidence(result);
        return result;
    }

    private static final String METADATA_MARKER = "{\"archiveId\"";

    private void collectSocketEvidence(Result result) {
        if (observedSocket != null) {
            result.sslSocketClass = observedSocket.getClass().getName();
            try {
                SSLParameters parameters = observedSocket.getSSLParameters();
                result.endpointIdentificationAlgorithm = parameters.getEndpointIdentificationAlgorithm();
                result.sniServerNames = String.valueOf(parameters.getServerNames());
            } catch (Exception e) {
                // ignore
            }
            try {
                result.sessionPeerHost = observedSocket.getSession().getPeerHost();
            } catch (Exception e) {
                // ignore
            }
        }
        result.bcjsseLog = new ArrayList<>(bcjsseLog);
    }

    private void captureBcjsseLogs() {
        attachCapturingHandler("org.bouncycastle.jsse.provider.ProvX509TrustManager", Level.FINE);
        attachCapturingHandler("org.bouncycastle.jsse.provider.ProvTlsClient", Level.INFO);
    }

    private void attachCapturingHandler(String loggerName, Level level) {
        Logger logger = Logger.getLogger(loggerName);
        logger.setLevel(level);
        logger.setUseParentHandlers(false);
        logger.addHandler(new Handler() {
            @Override
            public void publish(LogRecord record) {
                String line = record.getLoggerName().substring(record.getLoggerName().lastIndexOf('.') + 1)
                        + ": " + record.getMessage();
                if (record.getThrown() != null) {
                    line += " [брошено: " + record.getThrown() + "]";
                }
                bcjsseLog.add(line);
            }

            @Override
            public void flush() {
            }

            @Override
            public void close() {
            }
        });
    }

    private static String stackOf(Throwable error) {
        StringBuilder sb = new StringBuilder();
        Throwable t = error;
        while (t != null) {
            if (sb.length() > 0) {
                sb.append("\nВызвано: ");
            }
            sb.append(t).append('\n');
            for (StackTraceElement el : t.getStackTrace()) {
                sb.append("    at ").append(el).append('\n');
            }
            t = t.getCause();
        }
        return sb.toString();
    }

    /** Декоратор фабрики сокетов только для наблюдения (поведение не изменяется). */
    private final class RecordingSocketFactory extends SSLSocketFactory {

        private final SSLSocketFactory delegate;

        RecordingSocketFactory(SSLSocketFactory delegate) {
            this.delegate = delegate;
        }

        private Socket record(Socket socket) {
            System.out.println("[CLIENT] SSL-сокет создан: " + socket.getClass().getName());
            if (socket instanceof SSLSocket sslSocket) {
                observedSocket = sslSocket;
            }
            return socket;
        }

        @Override
        public String[] getDefaultCipherSuites() {
            return delegate.getDefaultCipherSuites();
        }

        @Override
        public String[] getSupportedCipherSuites() {
            return delegate.getSupportedCipherSuites();
        }

        @Override
        public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws java.io.IOException {
            return record(delegate.createSocket(s, host, port, autoClose));
        }

        @Override
        public Socket createSocket(String host, int port) throws java.io.IOException {
            return record(delegate.createSocket(host, port));
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort)
                throws java.io.IOException {
            return record(delegate.createSocket(host, port, localHost, localPort));
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws java.io.IOException {
            return record(delegate.createSocket(host, port));
        }

        @Override
        public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort)
                throws java.io.IOException {
            return record(delegate.createSocket(address, port, localAddress, localPort));
        }

        @Override
        public Socket createSocket() throws java.io.IOException {
            return record(delegate.createSocket());
        }
    }
}
