package com.ambientiza.api.dtos;

import com.ambientiza.api.enums.FormatoMissao;
import com.ambientiza.api.enums.NivelDificuldade;
import com.ambientiza.api.enums.Papel;
import com.ambientiza.api.enums.Temas;
import com.ambientiza.api.enums.Tipo;
import com.ambientiza.api.enums.TipoConteudo;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.time.LocalDate;
import java.util.List;

public final class Requisicoes {
    private Requisicoes() {}

    public record RespostaQuizRequest(@NotNull Long idPergunta, @NotNull Long idAlternativa) {}

    public record RecompensaRequest(
            @NotBlank @Size(max = 120) String nome,
            @NotBlank @Size(max = 255) String descricao,
            @NotNull @PositiveOrZero Integer custo,
            @NotNull @PositiveOrZero Integer estoque) {}

    // link/tipoConteudo/tempoMinimoSegundos são opcionais: só para missões de artigo ou vídeo
    public record TarefaRequest(
            @NotBlank @Size(max = 120) String titulo,
            @NotBlank @Size(max = 255) String descricao,
            @NotNull @PositiveOrZero Integer pontosRecompensa,
            @NotNull Tipo tipo,
            @Size(max = 500) String link,
            TipoConteudo tipoConteudo,
            @Min(10) @Max(3600) Integer tempoMinimoSegundos) {

        public TarefaRequest(String titulo, String descricao, Integer pontosRecompensa, Tipo tipo) {
            this(titulo, descricao, pontosRecompensa, tipo, null, null, null);
        }
    }

    public record AlternativaRequest(@NotBlank @Size(max = 255) String texto, boolean correta) {}

    public record PerguntaRequest(
            @NotBlank @Size(max = 255) String enunciado,
            @NotNull NivelDificuldade nivelDificuldade,
            @NotNull @Size(min = 2, max = 6) List<@Valid AlternativaRequest> alternativas) {}

    public record QuizRequest(
            @NotBlank @Size(max = 120) String titulo,
            @NotNull Temas tema,
            @NotNull LocalDate dataDisponivel,
            @NotNull @Size(min = 1, max = 20) List<@Valid PerguntaRequest> perguntas) {}

    public record PapelRequest(@NotNull Papel papel) {}

    // Pedidos ao gerador com IA. Campos opcionais nulos deixam a escolha para a IA.
    public record GerarQuizIaRequest(
            @NotBlank @Size(max = 500) String pedido,
            Temas tema,
            NivelDificuldade nivelDificuldade,
            @NotNull @Min(1) @Max(10) Integer quantidadePerguntas,
            boolean usarNoticias) {}

    // formato nulo = ACOES. LEITURA/MISTO sempre usam as notícias (o link vem delas).
    public record GerarTarefasIaRequest(
            @NotBlank @Size(max = 500) String pedido,
            Tipo tipo,
            @NotNull @Min(1) @Max(10) Integer quantidade,
            boolean usarNoticias,
            FormatoMissao formato) {}
}
