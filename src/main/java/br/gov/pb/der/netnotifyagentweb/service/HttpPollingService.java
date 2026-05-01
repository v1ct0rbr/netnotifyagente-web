package br.gov.pb.der.netnotifyagentweb.service;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Properties;
import java.util.Set;
import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import br.gov.pb.der.netnotifyagentweb.dto.AgentMessage;
import br.gov.pb.der.netnotifyagentweb.utils.Constants;
import br.gov.pb.der.netnotifyagentweb.utils.FilterSettings;

/**
 * Serviço de polling HTTP que substitui o RabbitmqService.
 * Consulta periodicamente a API REST do servidor por novas mensagens.
 */
public class HttpPollingService {

    private static final Logger logger = LoggerFactory.getLogger(HttpPollingService.class);
    private static final DateTimeFormatter ISO_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ss");
    private static final ObjectMapper MAPPER = new ObjectMapper().registerModule(new JavaTimeModule());
    private static final int MAX_SEEN_IDS = 500;

    private final Consumer<AgentMessage> messageHandler;

    private volatile boolean running = false;
    private volatile boolean connected = false;
    private volatile String status = "Parado";
    private volatile String lastError = null;

    private Thread pollingThread;
    private LocalDateTime lastPollTime;
    // Chave de dedup composta: "id|lastSentAt" — garante que reenvios agendados
    // (com novo lastSentAt) sejam exibidos novamente pelo agente web.
    private final Set<String> seenMessageIds = new HashSet<>();

    // Config fields
    private String serverUrl;
    private String apiToken;
    private String networkType;
    private String departmentName;
    private int pollingIntervalSeconds;

    public HttpPollingService(Consumer<AgentMessage> messageHandler) {
        this.messageHandler = messageHandler;
    }

    public synchronized void start() {
        if (running) return;
        loadConfig();
        running = true;
        lastPollTime = LocalDateTime.now().minusMinutes(1);
        status = "Iniciando...";
        pollingThread = new Thread(this::pollLoop, "http-polling");
        pollingThread.setDaemon(true);
        pollingThread.start();
        logger.info("[HttpPollingService] Serviço iniciado. Servidor: {}, Intervalo: {}s", serverUrl, pollingIntervalSeconds);
    }

    public synchronized void stop() {
        running = false;
        connected = false;
        status = "Parado";
        if (pollingThread != null) {
            pollingThread.interrupt();
            pollingThread = null;
        }
        logger.info("[HttpPollingService] Serviço parado.");
    }

    public synchronized void restart() {
        stop();
        try {
            Thread.sleep(500);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        seenMessageIds.clear();
        start();
        logger.info("[HttpPollingService] Serviço reiniciado.");
    }

    public boolean isConnected() {
        return connected;
    }

    public String getStatus() {
        return status;
    }

    public String getLastError() {
        return lastError;
    }

    public String getSummary() {
        return "Servidor: " + serverUrl + "\n" +
               "Tipo de rede: " + networkType + "\n" +
               "Departamento: " + departmentName + "\n" +
               "Intervalo de polling: " + pollingIntervalSeconds + "s\n" +
               "Status: " + status + "\n" +
               (lastError != null ? "Último erro: " + lastError + "\n" : "") +
               FilterSettings.getSummary();
    }

    private void loadConfig() {
        Properties props = new Properties();
        try (FileInputStream fis = new FileInputStream(Constants.resolveFile(Constants.SETTINGS_FILE_PATH))) {
            props.load(fis);
        } catch (IOException e) {
            logger.warn("[HttpPollingService] Erro ao carregar settings.properties: {}", e.getMessage());
        }

        serverUrl = props.getProperty("server.url", "").trim();
        apiToken = props.getProperty("agent.api.token", "").trim();
        networkType = props.getProperty("agent.network.type", "internal").trim();
        departmentName = props.getProperty("agent.department.name", "").trim();
        try {
            pollingIntervalSeconds = Integer.parseInt(props.getProperty("agent.polling.interval.seconds", "30").trim());
        } catch (NumberFormatException e) {
            pollingIntervalSeconds = 30;
        }
    }

    private void pollLoop() {
        while (running) {
            try {
                // Registra o início do poll ANTES de buscar para evitar janela cega:
                // mensagens criadas entre o snapshot do servidor e o processamento local
                // serão cobertas pelo próximo poll (since = pollStartTime).
                LocalDateTime pollStartTime = LocalDateTime.now();

                List<AgentMessage> messages = fetchMessages();
                connected = true;
                status = "Conectado";
                lastError = null;

                for (AgentMessage msg : messages) {
                    // Chave composta id + lastSentAt: permite que a mesma mensagem apareça
                    // novamente quando o servidor a re-despacha com novo lastSentAt (recorrentes).
                    String seenKey = buildSeenKey(msg);
                    if (!seenKey.isEmpty() && seenMessageIds.contains(seenKey)) {
                        continue;
                    }
                    if (!seenKey.isEmpty()) {
                        if (seenMessageIds.size() >= MAX_SEEN_IDS) {
                            seenMessageIds.clear();
                        }
                        seenMessageIds.add(seenKey);
                    }

                    if (!FilterSettings.shouldShowMessage(msg.level())) {
                        logger.debug("[HttpPollingService] Mensagem filtrada por nível: {}", msg.level());
                        continue;
                    }

                    logger.info("[HttpPollingService] Mensagem recebida: [{}] {}", msg.level(), msg.title());
                    try {
                        messageHandler.accept(msg);
                    } catch (Exception e) {
                        logger.error("[HttpPollingService] Erro ao processar mensagem: {}", e.getMessage());
                    }
                }

                // Avança cursor para o início DESTE poll, não após o processamento,
                // garantindo que nenhuma mensagem caia na janela cega.
                lastPollTime = pollStartTime;

            } catch (UnauthorizedException e) {
                connected = false;
                lastError = "Token inválido ou não autorizado (401)";
                status = "Erro de autenticação";
                logger.error("[HttpPollingService] {}", lastError);
            } catch (Exception e) {
                connected = false;
                lastError = e.getMessage();
                status = "Erro de conexão";
                logger.warn("[HttpPollingService] Erro no polling: {}", e.getMessage());
            }

            if (!running) break;
            try {
                Thread.sleep(pollingIntervalSeconds * 1000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    private List<AgentMessage> fetchMessages() throws IOException {
        if (serverUrl.isEmpty()) {
            throw new IOException("server.url não configurado");
        }

        String since = URLEncoder.encode(lastPollTime.format(ISO_FMT), StandardCharsets.UTF_8);
        String dept = URLEncoder.encode(departmentName, StandardCharsets.UTF_8);
        String urlStr = serverUrl + "/agent-api/messages?since=" + since + "&departmentName=" + dept;

        URL url = URI.create(urlStr).toURL();
        HttpURLConnection conn = (HttpURLConnection) url.openConnection();
        conn.setConnectTimeout(10_000);
        conn.setReadTimeout(15_000);
        conn.setRequestMethod("GET");
        conn.setRequestProperty("Authorization", "Bearer " + apiToken);
        conn.setRequestProperty("X-Agent-Type", networkType);
        conn.setRequestProperty("Accept", "application/json");

        int statusCode = conn.getResponseCode();
        if (statusCode == 401) {
            throw new UnauthorizedException("Não autorizado (401)");
        }
        if (statusCode != 200) {
            throw new IOException("HTTP " + statusCode + " ao consultar mensagens");
        }

        byte[] body = conn.getInputStream().readAllBytes();
        if (body.length == 0) return Collections.emptyList();

        return MAPPER.readValue(body, new TypeReference<List<AgentMessage>>() {});
    }

    private static class UnauthorizedException extends IOException {
        UnauthorizedException(String message) { super(message); }
    }

    /**
     * Gera chave de dedup composta por id + lastSentAt.
     * Com isso mensagens recorrentes — que têm o mesmo id mas diferente lastSentAt
     * a cada ciclo do scheduler — são exibidas novamente no agente web.
     */
    private static String buildSeenKey(AgentMessage msg) {
        if (msg.id() == null) return "";
        String sentPart = msg.lastSentAt() != null ? msg.lastSentAt().format(ISO_FMT) : "null";
        return msg.id() + "|" + sentPart;
    }
}
