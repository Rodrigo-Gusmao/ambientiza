package com.ambientiza.api.integracoes;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Locale;

// Descobre se um site deixa ser exibido dentro de outra página (iframe).
// Sites bloqueiam com o cabeçalho X-Frame-Options ou com "frame-ancestors" na Content-Security-Policy.
@Component
public class VerificadorIncorporacao {
    private static final Logger log = LoggerFactory.getLogger(VerificadorIncorporacao.class);

    private final RestClient http;

    public VerificadorIncorporacao() {
        JdkClientHttpRequestFactory fabrica = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(8))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build());
        fabrica.setReadTimeout(Duration.ofSeconds(12));
        this.http = RestClient.builder().requestFactory(fabrica).build();
    }

    /** true se o link pode abrir dentro do app; na dúvida (erro de rede etc.), false = abre em outra aba. */
    public boolean permite(String link) {
        try {
            ResponseEntity<Void> resposta = http.get().uri(link)
                    .header(HttpHeaders.USER_AGENT, "Mozilla/5.0 (compatible; Ambientiza/1.0)")
                    .retrieve()
                    .toBodilessEntity();
            return permite(resposta.getHeaders());
        } catch (Exception e) {
            log.warn("Não foi possível verificar se {} pode ser incorporado: {}", link, e.getMessage());
            return false;
        }
    }

    static boolean permite(HttpHeaders cabecalhos) {
        String xfo = cabecalhos.getFirst("X-Frame-Options");
        if (xfo != null && !xfo.isBlank()) {
            return false;   // DENY ou SAMEORIGIN (ALLOW-FROM é obsoleto e ignorado pelos navegadores)
        }
        for (String csp : cabecalhos.getOrEmpty("Content-Security-Policy")) {
            for (String diretiva : csp.split(";")) {
                String d = diretiva.trim().toLowerCase(Locale.ROOT);
                if (d.startsWith("frame-ancestors")) {
                    // Só libera geral com "*"; qualquer lista específica não inclui o Ambientiza
                    String valores = d.substring("frame-ancestors".length()).trim();
                    if (!valores.equals("*")) return false;
                }
            }
        }
        return true;
    }
}
