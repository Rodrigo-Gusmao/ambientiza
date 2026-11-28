package com.ambientiza.api.integracoes;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// Lê feeds RSS/Atom de sites de meio ambiente (gratuitos, sem chave) para servir de base às missões e quizzes.
@Service
public class NoticiasService {
    private static final Logger log = LoggerFactory.getLogger(NoticiasService.class);
    private static final int DIAS_RECENTES = 30;
    private static final int PALAVRAS_POR_MINUTO = 220;
    private static final int SALTO_FIM_DO_ARTIGO = 8000;   // caracteres de HTML sem parágrafos
    private static final Pattern PARAGRAFO = Pattern.compile("(?is)<p(?:\\s[^>]*)?>(.*?)</p>");

    /** palavras: tamanho do texto completo quando o feed traz o artigo inteiro (0 se não traz). */
    public record Noticia(String titulo, String resumo, String url, String site, OffsetDateTime data, int palavras) {}

    private final RestClient http;
    private final List<String> feeds;
    private final int maximo;

    public NoticiasService(@Value("${ambientiza.ia.feeds:}") List<String> feeds,
                           @Value("${ambientiza.ia.max-noticias:20}") int maximo) {
        JdkClientHttpRequestFactory fabrica = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build());
        fabrica.setReadTimeout(Duration.ofSeconds(15));
        this.http = RestClient.builder().requestFactory(fabrica).build();
        this.feeds = feeds.stream().map(String::trim).filter(f -> !f.isBlank()).toList();
        this.maximo = maximo;
    }

    /** Notícias dos últimos dias, mais novas primeiro. Feeds com erro são ignorados (lista vazia se todos falharem). */
    public List<Noticia> recentes() {
        OffsetDateTime limite = OffsetDateTime.now().minusDays(DIAS_RECENTES);
        return feeds.parallelStream()
                .flatMap(feed -> ler(feed).stream())
                .filter(n -> n.data() == null || n.data().isAfter(limite))
                .sorted(Comparator.comparing(Noticia::data, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(maximo)
                .toList();
    }

    private List<Noticia> ler(String feed) {
        try {
            byte[] xml = http.get().uri(feed)
                    .header(HttpHeaders.USER_AGENT, "Mozilla/5.0 (compatible; Ambientiza/1.0)")
                    .retrieve()
                    .body(byte[].class);
            if (xml == null) return List.of();

            DocumentBuilderFactory fabrica = DocumentBuilderFactory.newInstance();
            fabrica.setNamespaceAware(true);
            // Conteúdo externo: bloqueia DTDs e entidades externas (XXE)
            fabrica.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            fabrica.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            fabrica.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            fabrica.setExpandEntityReferences(false);
            Document doc = fabrica.newDocumentBuilder().parse(new ByteArrayInputStream(xml));

            List<Noticia> noticias = new ArrayList<>();
            NodeList itens = doc.getElementsByTagNameNS("*", "item");   // RSS
            if (itens.getLength() == 0) itens = doc.getElementsByTagNameNS("*", "entry");   // Atom
            for (int i = 0; i < itens.getLength(); i++) {
                Noticia n = paraNoticia((Element) itens.item(i));
                if (n != null) noticias.add(n);
            }
            return noticias;
        } catch (Exception e) {
            log.warn("Não foi possível ler o feed {}: {}", feed, e.getMessage());
            return List.of();
        }
    }

    private static Noticia paraNoticia(Element item) {
        String titulo = limpar(texto(item, "title"), 200);
        String url = texto(item, "link");
        if (url.isBlank()) {
            Element link = filho(item, "link");   // Atom: <link href="..."/>
            url = link == null ? "" : link.getAttribute("href").trim();
        }
        if (titulo.isBlank() || !url.startsWith("http")) return null;

        String resumo = texto(item, "description");
        if (resumo.isBlank()) resumo = texto(item, "summary");
        String data = texto(item, "pubDate");
        if (data.isBlank()) data = texto(item, "published");
        if (data.isBlank()) data = texto(item, "updated");

        // content:encoded (RSS) ou content (Atom) costumam trazer o artigo inteiro
        String completo = texto(item, "encoded");
        if (completo.isBlank()) completo = texto(item, "content");
        int palavras = contarPalavras(limpar(completo, Integer.MAX_VALUE));

        return new Noticia(titulo, limpar(resumo, 400), url, site(url), paraData(data), palavras);
    }

    /**
     * Tempo estimado de leitura em segundos (220 palavras/min), arredondado para 30 s, entre 1 e 10 min.
     * Usa o texto do feed; se o feed só traz um resumo, baixa a página e conta as palavras dos parágrafos.
     */
    public int segundosDeLeitura(Noticia noticia) {
        int palavras = noticia.palavras();
        if (palavras < 150) {
            palavras = Math.max(palavras, palavrasDaPagina(noticia.url()));
        }
        if (palavras < 150) return 180;   // não deu para medir: 3 min
        int segundos = (int) Math.round(palavras * 60.0 / PALAVRAS_POR_MINUTO / 30.0) * 30;
        return Math.clamp(segundos, 60, 600);
    }

    private int palavrasDaPagina(String url) {
        try {
            byte[] html = http.get().uri(url)
                    .header(HttpHeaders.USER_AGENT, "Mozilla/5.0 (compatible; Ambientiza/1.0)")
                    .retrieve()
                    .body(byte[].class);
            if (html == null) return 0;
            String pagina = new String(html, java.nio.charset.StandardCharsets.UTF_8)
                    .replaceAll("(?is)<(script|style|nav|header|footer|aside|form|svg)[^>]*>.*?</\\1>", " ");
            // O texto do artigo começa no título (<h1>) e segue em parágrafos próximos. Um salto grande sem
            // parágrafos indica que acabou (depois vêm relacionados, modais escondidos etc.)
            int inicio = Math.max(0, pagina.toLowerCase().indexOf("<h1"));
            int palavras = 0;
            int ultimoFim = inicio;
            Matcher m = PARAGRAFO.matcher(pagina);
            m.region(inicio, pagina.length());
            while (m.find()) {
                if (m.start() - ultimoFim > SALTO_FIM_DO_ARTIGO && palavras >= 150) break;
                int n = contarPalavras(limpar(m.group(1), Integer.MAX_VALUE));
                if (n > 0) {
                    palavras += n;
                    ultimoFim = m.end();
                }
            }
            return palavras;
        } catch (Exception e) {
            log.warn("Não foi possível medir o artigo {}: {}", url, e.getMessage());
            return 0;
        }
    }

    private static int contarPalavras(String texto) {
        return texto.isBlank() ? 0 : texto.trim().split("\\s+").length;
    }

    private static Element filho(Element pai, String nomeLocal) {
        for (Node n = pai.getFirstChild(); n != null; n = n.getNextSibling()) {
            if (n instanceof Element e && nomeLocal.equals(Objects.requireNonNullElse(e.getLocalName(), e.getTagName()))) {
                return e;
            }
        }
        return null;
    }

    private static String texto(Element pai, String nomeLocal) {
        Element e = filho(pai, nomeLocal);
        return e == null ? "" : e.getTextContent().trim();
    }

    // Remove HTML do resumo e corta no tamanho máximo
    private static String limpar(String html, int max) {
        String texto = html.replaceAll("(?s)<[^>]*>", " ")
                .replace("&nbsp;", " ").replace("&amp;", "&").replace("&quot;", "\"")
                .replaceAll("\\s+", " ").trim();
        return texto.length() <= max ? texto : texto.substring(0, max).trim() + "…";
    }

    private static OffsetDateTime paraData(String valor) {
        if (valor.isBlank()) return null;
        for (DateTimeFormatter formato : List.of(DateTimeFormatter.RFC_1123_DATE_TIME, DateTimeFormatter.ISO_OFFSET_DATE_TIME)) {
            try {
                return OffsetDateTime.parse(valor, formato);
            } catch (Exception ignorado) {
                // tenta o próximo formato
            }
        }
        return null;
    }

    private static String site(String url) {
        try {
            String host = URI.create(url).getHost();
            return host == null ? "" : host.replaceFirst("^www\\.", "");
        } catch (IllegalArgumentException e) {
            return "";
        }
    }
}
