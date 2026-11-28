package com.ambientiza.api.integracoes;

import com.ambientiza.api.exceptions.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.List;
import java.util.Map;

// Cliente mínimo da API REST do Gemini (generateContent com saída JSON estruturada).
// A chave fica só no backend: GEMINI_API_KEY (crie em https://aistudio.google.com/apikey).
@Component
public class GeminiClient {
    private static final Logger log = LoggerFactory.getLogger(GeminiClient.class);
    private static final String BASE_URL = "https://generativelanguage.googleapis.com/v1beta/models/";

    private final RestClient http;
    private final JsonMapper json;
    private final String apiKey;
    private final List<String> modelos;

    // Os modelos gratuitos às vezes ficam sobrecarregados (503) ou lentos: tenta o próximo da lista.
    public GeminiClient(JsonMapper json,
                        @Value("${ambientiza.ia.gemini.api-key:}") String apiKey,
                        @Value("${ambientiza.ia.gemini.modelos:gemini-3.8-flash,gemini-3.6-flash,gemini-3.5-flash-lite}")
                        List<String> modelos) {
        JdkClientHttpRequestFactory fabrica = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build());
        fabrica.setReadTimeout(Duration.ofSeconds(70));
        this.http = RestClient.builder().requestFactory(fabrica).build();
        this.json = json;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.modelos = modelos.stream().map(String::trim).filter(m -> !m.isBlank()).toList();
    }

    /** Envia instruções + pedido e devolve o texto JSON gerado, que segue {@code schema} (JSON Schema). */
    public String gerarJson(String instrucoes, String pedido, Map<String, Object> schema) {
        if (apiKey.isBlank() || apiKey.startsWith("COLE_")) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "IA não configurada: coloque a chave do Gemini em "
                    + "ambientiza/config/application.properties ou na variável de ambiente GEMINI_API_KEY.");
        }
        String corpo = json.writeValueAsString(Map.of(
                "systemInstruction", Map.of("parts", List.of(Map.of("text", instrucoes))),
                "contents", List.of(Map.of("role", "user", "parts", List.of(Map.of("text", pedido)))),
                "generationConfig", Map.of(
                        "responseMimeType", "application/json",
                        "responseJsonSchema", schema)));

        ApiException ultimoErro = null;
        for (String modelo : modelos) {
            try {
                String resposta = http.post()
                        .uri(BASE_URL + modelo + ":generateContent")
                        .header("x-goog-api-key", apiKey)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(corpo)
                        .retrieve()
                        .body(String.class);
                return extrairTexto(resposta);
            } catch (HttpClientErrorException.TooManyRequests e) {
                // A cota gratuita é por modelo: outro modelo ainda pode ter cota
                log.warn("Gemini {}: limite gratuito atingido", modelo);
                ultimoErro = new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                        "Limite do plano gratuito do Gemini atingido. Aguarde alguns minutos e tente de novo.");
            } catch (HttpClientErrorException e) {
                // Chave inválida, pedido malformado etc.: trocar de modelo não resolve
                throw new ApiException(HttpStatus.BAD_GATEWAY, "O Gemini recusou a requisição ("
                        + e.getStatusCode().value() + "): " + mensagemDoGoogle(e.getResponseBodyAsString()));
            } catch (HttpServerErrorException e) {
                log.warn("Gemini {} respondeu {}: {}", modelo, e.getStatusCode().value(),
                        mensagemDoGoogle(e.getResponseBodyAsString()));
                ultimoErro = new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                        "O Gemini está sobrecarregado no momento. Tente novamente em instantes.");
            } catch (ResourceAccessException e) {
                log.warn("Gemini {}: falha de conexão ou tempo esgotado ({})", modelo, e.getMessage());
                ultimoErro = new ApiException(HttpStatus.GATEWAY_TIMEOUT,
                        "O Gemini demorou demais para responder. Tente novamente em instantes.");
            }
        }
        throw ultimoErro != null ? ultimoErro
                : new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "Nenhum modelo do Gemini configurado.");
    }

    private String extrairTexto(String resposta) {
        JsonNode raiz;
        try {
            raiz = json.readTree(resposta);
        } catch (JacksonException e) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Resposta do Gemini em formato inesperado.");
        }
        String bloqueio = raiz.path("promptFeedback").path("blockReason").asString("");
        if (!bloqueio.isBlank()) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "O Gemini bloqueou o pedido (" + bloqueio + "). Reformule o texto.");
        }
        JsonNode candidato = raiz.path("candidates").path(0);
        StringBuilder texto = new StringBuilder();
        for (JsonNode parte : candidato.path("content").path("parts")) {
            if (!parte.path("thought").asBoolean(false)) {
                texto.append(parte.path("text").asString(""));
            }
        }
        if (texto.isEmpty()) {
            String motivo = candidato.path("finishReason").asString("desconhecido");
            throw new ApiException(HttpStatus.BAD_GATEWAY, "O Gemini não devolveu conteúdo (motivo: " + motivo + ").");
        }
        return texto.toString();
    }

    private String mensagemDoGoogle(String corpoErro) {
        try {
            String msg = json.readTree(corpoErro).path("error").path("message").asString("");
            return msg.isBlank() ? "sem detalhes" : msg;
        } catch (JacksonException e) {
            return "sem detalhes";
        }
    }
}
