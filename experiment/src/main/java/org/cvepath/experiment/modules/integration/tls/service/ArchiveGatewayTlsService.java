package org.cvepath.experiment.modules.integration.tls.service;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.cvepath.experiment.modules.integration.tls.api.dto.ArchiveGatewayMetadataResponse;
import org.cvepath.experiment.modules.integration.tls.api.dto.ArchiveGatewayStatusResponse;
import org.cvepath.experiment.modules.integration.tls.domain.TlsLabUnavailableException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

/**
 * Запрос метаданных внешнего архива через устаревший HTTPS-шлюз на BCJSSE.
 *
 * <p>BCJSSE (bctls-jdk18on 1.77, уязвимая версия CVE-2024-34447) не может
 * находиться в classpath приложения: там зафиксирован bcprov-jdk15on 1.58
 * (сценарий CVE-2018-1000613), а классы org.bouncycastle.* из двух выпусков
 * BC в одном JVM конфликтуют. Поэтому клиент BCJSSE выполняется отдельным
 * JVM-процессом (раннер org.cvepath.experiment.tlslab.TlsLabRunner) с
 * изолированным classpath из build/tls-lab (классы раннера + lib-vulnerable
 * для BCJSSE 1.77 либо lib-fixed для исправленной 1.78).</p>
 */
@Service
public class ArchiveGatewayTlsService {

    private static final Logger LOG = LoggerFactory.getLogger(ArchiveGatewayTlsService.class);

    private static final String RUNNER_MAIN_CLASS = "org.cvepath.experiment.tlslab.TlsLabRunner";
    private static final String JSON_BEGIN = "---TLS-LAB-JSON-BEGIN---";

    private final ObjectMapper objectMapper;

    @Value("${tls-lab.home:build/tls-lab}")
    private String labHome;

    @Value("${tls-lab.work-dir:data/tls-lab}")
    private String workDir;

    @Value("${tls-lab.process-timeout-seconds:90}")
    private int processTimeoutSeconds;

    public ArchiveGatewayTlsService(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    private record RunSpec(String label, String certificate, String mode, String libDir, String description) {
    }

    public ArchiveGatewayMetadataResponse fetchArchiveMetadata(String scenario) {
        List<RunSpec> specs = switch (scenario) {
            case "A" -> List.of(new RunSpec("A", "correct", "https-url", "lib-vulnerable",
                    "Корректный сертификат шлюза (SAN DNS:localhost) на уязвимой BCJSSE 1.77:"
                            + " соединение и запрос метаданных архива выполняются успешно"));
            case "B" -> List.of(new RunSpec("B", "ip-only", "https-url", "lib-vulnerable",
                    "Сертификат шлюза доверенный, но SAN содержит только IP 127.0.0.1 без исходного"
                            + " имени localhost: уязвимая BCJSSE 1.77 принимает соединение — проверка"
                            + " hostname выполняется по DNS-разрешённому IP (CVE-2024-34447)"));
            case "C" -> List.of(new RunSpec("C", "ip-only", "explicit-socket", "lib-vulnerable",
                    "Тот же сертификат только с IP, но hostname задаётся явно при создании сокета:"
                            + " проверка BCJSSE 1.77 отклоняет сертификат (исходное имя используется)"));
            case "D" -> List.of(
                    new RunSpec("D", "ip-only", "https-url", "lib-fixed",
                            "Исправленная BCJSSE 1.78, сценарий B: сертификат только с IP отклоняется"
                                    + " (имя для проверки не берётся из DNS-разрешённого адреса)"),
                    new RunSpec("D-CONTROL", "correct", "https-url", "lib-fixed",
                            "Исправленная BCJSSE 1.78, контроль: корректный сертификат работает штатно"));
            default -> null;
        };
        if (specs == null) {
            throw new IllegalArgumentException("scenario: ожидается A, B, C или D");
        }
        ensureLabAvailable();

        List<JsonNode> runs = new ArrayList<>();
        for (RunSpec spec : specs) {
            runs.add(runLab(spec));
        }
        JsonNode primary = runs.get(0);
        RunSpec primarySpec = specs.get(0);

        boolean succeeded = primary.path("handshakeSucceeded").asBoolean(false);
        Integer httpStatus = primary.hasNonNull("httpStatus") ? primary.path("httpStatus").asInt() : null;
        Map<String, Object> metadata = null;
        if (succeeded && primary.hasNonNull("responseBody")) {
            try {
                metadata = objectMapper.readValue(primary.path("responseBody").asText(),
                        objectMapper.getTypeFactory().constructMapType(Map.class, String.class, Object.class));
            } catch (Exception e) {
                LOG.warn("[ARCHIVE-GATEWAY] Не удалось разобрать ответ шлюза: {}", e.getMessage());
            }
        }
        return new ArchiveGatewayMetadataResponse(
                scenario,
                primarySpec.description(),
                primary.path("requestedUrl").asText(null),
                succeeded,
                primary.path("errorMessage").asText(null),
                httpStatus,
                metadata,
                primary,
                runs);
    }

    public ArchiveGatewayStatusResponse status() {
        return new ArchiveGatewayStatusResponse(
                "legacy-archive-gateway-tls",
                labHome,
                Files.isDirectory(Path.of(labHome, "classes")),
                libDirAvailable("lib-vulnerable"),
                libDirAvailable("lib-fixed"),
                workDir,
                javaExecutable(),
                "localhost",
                List.of("A", "B", "C", "D"));
    }

    private void ensureLabAvailable() {
        if (!Files.isDirectory(Path.of(labHome, "classes")) || !libDirAvailable("lib-vulnerable")) {
            throw new TlsLabUnavailableException(
                    "TLS-лаборатория не собрана: выполните ./gradlew prepareTlsLab (каталог " + labHome + ")");
        }
    }

    private boolean libDirAvailable(String libDir) {
        try (var stream = Files.list(Path.of(labHome, libDir))) {
            return stream.anyMatch(p -> p.getFileName().toString().endsWith(".jar"));
        } catch (Exception e) {
            return false;
        }
    }

    private JsonNode runLab(RunSpec spec) {
        String classpath = labHome + "/classes:" + labHome + "/" + spec.libDir() + "/*";
        List<String> command = new ArrayList<>(List.of(
                javaExecutable(),
                "-cp", classpath,
                RUNNER_MAIN_CLASS,
                "--scenario", spec.label(),
                "--cert", spec.certificate(),
                "--mode", spec.mode(),
                "--work-dir", workDir));
        LOG.info("[ARCHIVE-GATEWAY] Запуск TLS-лаборатории: сценарий {} (сертификат {}, режим {}, classpath {})",
                spec.label(), spec.certificate(), spec.mode(), spec.libDir());
        try {
            ProcessBuilder builder = new ProcessBuilder(command);
            builder.redirectErrorStream(true);
            // Рабочий каталог наследуется (корень experiment/): раннер читает
            // build/tls-lab и создаёт data/tls-lab относительно него.
            Process process = builder.start();
            String output;
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                output = reader.lines().collect(Collectors.joining("\n"));
            }
            if (!process.waitFor(processTimeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                throw new TlsLabUnavailableException(
                        "Раннер TLS-лаборатории превысил таймаут " + processTimeoutSeconds + " c");
            }
            int exit = process.exitValue();
            LOG.info("[ARCHIVE-GATEWAY] Раннер завершился (код {}), вывод {} строк", exit, output.split("\n").length);
            JsonNode json = extractJson(output);
            if (json == null) {
                throw new TlsLabUnavailableException("Раннер TLS-лаборатории не вернул результат (код " + exit + ")");
            }
            return json;
        } catch (TlsLabUnavailableException e) {
            throw e;
        } catch (Exception e) {
            throw new TlsLabUnavailableException(
                    "Не удалось запустить раннер TLS-лаборатории: " + e.getClass().getSimpleName());
        }
    }

    private JsonNode extractJson(String output) {
        String[] lines = output.split("\n");
        int begin = -1;
        for (int i = 0; i < lines.length; i++) {
            if (JSON_BEGIN.equals(lines[i].trim())) {
                begin = i + 1;
                break;
            }
        }
        if (begin < 0) {
            return null;
        }
        StringBuilder json = new StringBuilder();
        for (int i = begin; i < lines.length && !"---TLS-LAB-JSON-END---".equals(lines[i].trim()); i++) {
            json.append(lines[i]);
        }
        try {
            return objectMapper.readTree(json.toString());
        } catch (Exception e) {
            LOG.warn("[ARCHIVE-GATEWAY] Некорректный JSON раннера: {}", e.getMessage());
            return null;
        }
    }

    private String javaExecutable() {
        return ProcessHandle.current().info().command().orElse("java");
    }
}
