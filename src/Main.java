import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class Main {
    private static final int DEFAULT_PORT = 8080;
    private static final String DEFAULT_MODEL = "gpt-4.1-mini";
    private static final String LOCAL_TEST_API_KEY = "";

    public static void main(String[] args) throws IOException {
        int port = parsePort(System.getenv("PORT"));
        HttpServer server = HttpServer.create(new InetSocketAddress(port), 0);
        server.createContext("/", new StaticHandler());
        server.createContext("/api/chat", new ChatHandler());
        server.setExecutor(Executors.newFixedThreadPool(8));
        server.start();

        System.out.println("Servidor iniciado em http://localhost:" + port);
        if (hasConfiguredApiKey()) {
            System.out.println("Chave de API configurada. Pode enviar mensagens.");
        } else {
            System.out.println("Defina OPENAI_API_KEY antes de enviar mensagens.");
        }
    }

    private static boolean hasConfiguredApiKey() {
        String envApiKey = System.getenv("OPENAI_API_KEY");
        return (envApiKey != null && !envApiKey.isBlank())
                || (LOCAL_TEST_API_KEY != null && !LOCAL_TEST_API_KEY.isBlank());
    }

    private static int parsePort(String value) {
        if (value == null || value.isBlank()) {
            return DEFAULT_PORT;
        }

        try {
            return Integer.parseInt(value);
        } catch (NumberFormatException ignored) {
            return DEFAULT_PORT;
        }
    }

    private static final class StaticHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"GET".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
                return;
            }

            URI uri = exchange.getRequestURI();
            if (!"/".equals(uri.getPath())) {
                sendJson(exchange, 404, "{\"error\":\"Not found\"}");
                return;
            }

            Path file = Path.of("web", "index.html");
            if (!Files.exists(file)) {
                sendJson(exchange, 500, "{\"error\":\"index.html not found\"}");
                return;
            }

            byte[] content = Files.readAllBytes(file);
            Headers headers = exchange.getResponseHeaders();
            headers.set("Content-Type", "text/html; charset=utf-8");
            exchange.sendResponseHeaders(200, content.length);

            try (OutputStream output = exchange.getResponseBody()) {
                output.write(content);
            }
        }
    }

    private static final class ChatHandler implements HttpHandler {
        private static final Pattern MESSAGE_PATTERN = Pattern.compile("\\\"message\\\"\\s*:\\s*\\\"((?:\\\\.|[^\\\\\"])*)\\\"");
        private static final Pattern RESPONSES_TEXT_PATTERN = Pattern.compile("\\\"type\\\"\\s*:\\s*\\\"output_text\\\"\\s*,\\s*\\\"text\\\"\\s*:\\s*\\\"((?:\\\\.|[^\\\\\"])*)\\\"", Pattern.DOTALL);
        private static final Pattern RESPONSES_FALLBACK_PATTERN = Pattern.compile("\\\"output_text\\\"\\s*:\\s*\\\"((?:\\\\.|[^\\\\\"])*)\\\"");
        private final HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(20))
                .build();

        @Override
        public void handle(HttpExchange exchange) throws IOException {
            if (!"POST".equalsIgnoreCase(exchange.getRequestMethod())) {
                sendJson(exchange, 405, "{\"error\":\"Method not allowed\"}");
                return;
            }

            String apiKey = System.getenv("OPENAI_API_KEY");
            if (apiKey == null || apiKey.isBlank()) {
                apiKey = LOCAL_TEST_API_KEY;
            }

            if (apiKey == null || apiKey.isBlank()) {
                sendJson(exchange, 500, "{\"error\":\"Configure OPENAI_API_KEY or LOCAL_TEST_API_KEY in src/Main.java\"}");
                return;
            }

            String body = readBody(exchange.getRequestBody());
            String message = extractMessage(body);
            if (message == null || message.isBlank()) {
                sendJson(exchange, 400, "{\"error\":\"Missing message\"}");
                return;
            }

            String model = System.getenv("OPENAI_MODEL");
            if (model == null || model.isBlank()) {
                model = DEFAULT_MODEL;
            }

            String requestJson = "{" +
                    "\"model\":\"" + escapeJson(model) + "\"," +
                    "\"input\":[" +
                    "{\"role\":\"system\",\"content\":[{\"type\":\"input_text\",\"text\":\"You are a concise helpful assistant.\"}]}," +
                    "{\"role\":\"user\",\"content\":[{\"type\":\"input_text\",\"text\":\"" + escapeJson(message) + "\"}]}" +
                    "]" +
                    "}";

            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.openai.com/v1/responses"))
                    .timeout(Duration.ofSeconds(60))
                    .header("Authorization", "Bearer " + apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(requestJson, StandardCharsets.UTF_8))
                    .build();

            try {
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
                if (response.statusCode() < 200 || response.statusCode() >= 300) {
                    sendJson(exchange, 502, "{\"error\":\"OpenAI API error\",\"details\":" + quoteJson(response.body()) + "}");
                    return;
                }

                String assistantReply = extractAssistantReply(response.body());
                if (assistantReply == null || assistantReply.isBlank()) {
                    sendJson(exchange, 502, "{\"error\":\"Could not parse assistant response\",\"details\":" + quoteJson(response.body()) + "}");
                    return;
                }

                sendJson(exchange, 200, "{\"reply\":" + quoteJson(assistantReply) + "}");
            } catch (InterruptedException interruptedException) {
                Thread.currentThread().interrupt();
                sendJson(exchange, 500, "{\"error\":\"Request interrupted\"}");
            } catch (Exception exception) {
                sendJson(exchange, 500, "{\"error\":\"Unexpected server error\",\"details\":" + quoteJson(exception.getMessage()) + "}");
            }
        }

        private static String extractMessage(String json) {
            Matcher matcher = MESSAGE_PATTERN.matcher(json);
            if (!matcher.find()) {
                return null;
            }
            return unescapeJson(matcher.group(1));
        }

        private static String extractAssistantReply(String json) {
            Matcher matcher = RESPONSES_TEXT_PATTERN.matcher(json);
            if (!matcher.find()) {
                matcher = RESPONSES_FALLBACK_PATTERN.matcher(json);
                if (!matcher.find()) {
                    return null;
                }
            }
            return unescapeJson(matcher.group(1));
        }
    }

    private static void sendJson(HttpExchange exchange, int statusCode, String json) throws IOException {
        byte[] content = json.getBytes(StandardCharsets.UTF_8);
        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", "application/json; charset=utf-8");
        headers.set("Access-Control-Allow-Origin", "*");
        exchange.sendResponseHeaders(statusCode, content.length);

        try (OutputStream output = exchange.getResponseBody()) {
            output.write(content);
        }
    }

    private static String readBody(InputStream input) throws IOException {
        return new String(input.readAllBytes(), StandardCharsets.UTF_8);
    }

    private static String escapeJson(String value) {
        return value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\r", "\\r")
                .replace("\n", "\\n");
    }

    private static String unescapeJson(String value) {
        return value
                .replace("\\n", "\n")
                .replace("\\r", "\r")
                .replace("\\\"", "\"")
                .replace("\\\\", "\\");
    }

    private static String quoteJson(String value) {
        if (value == null) {
            return "null";
        }
        return "\"" + escapeJson(value) + "\"";
    }
}
