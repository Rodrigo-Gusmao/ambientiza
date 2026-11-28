package com.ambientiza.api.models;

import com.ambientiza.api.enums.Tipo;
import com.ambientiza.api.enums.TipoConteudo;
import jakarta.persistence.*;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

@Entity
public class Tarefas {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long idTarefa;
    @NotBlank
    private String titulo;
    @NotBlank
    private String descricao;
    @NotNull @PositiveOrZero
    private Integer pontosRecompensa;
    @NotNull @Enumerated(EnumType.STRING)
    private Tipo tipo;
    // Opcionais: missão de conteúdo (artigo ou vídeo do YouTube) com tempo mínimo de leitura/vídeo
    @Column(length = 500)
    private String link;
    @Enumerated(EnumType.STRING)
    private TipoConteudo tipoConteudo;
    private Integer tempoMinimoSegundos;
    // Artigo: o site deixa abrir dentro do app (iframe)? null = ainda não verificado
    private Boolean permiteIncorporar;

    public Tarefas() {}

    public Long getIdTarefa() {
        return idTarefa;
    }

    public void setIdTarefa(Long idTarefa) {
        this.idTarefa = idTarefa;
    }

    public String getTitulo() {
        return titulo;
    }

    public void setTitulo(String titulo) {
        this.titulo = titulo;
    }

    public String getDescricao() {
        return descricao;
    }

    public void setDescricao(String descricao) {
        this.descricao = descricao;
    }

    public Integer getPontosRecompensa() {
        return pontosRecompensa;
    }

    public void setPontosRecompensa(Integer pontosRecompensa) {
        this.pontosRecompensa = pontosRecompensa;
    }

    public Tipo getTipo() {
        return tipo;
    }

    public void setTipo(Tipo tipo) {
        this.tipo = tipo;
    }

    public String getLink() {
        return link;
    }

    public void setLink(String link) {
        this.link = link;
    }

    public TipoConteudo getTipoConteudo() {
        return tipoConteudo;
    }

    public void setTipoConteudo(TipoConteudo tipoConteudo) {
        this.tipoConteudo = tipoConteudo;
    }

    public Integer getTempoMinimoSegundos() {
        return tempoMinimoSegundos;
    }

    public void setTempoMinimoSegundos(Integer tempoMinimoSegundos) {
        this.tempoMinimoSegundos = tempoMinimoSegundos;
    }

    public Boolean getPermiteIncorporar() {
        return permiteIncorporar;
    }

    public void setPermiteIncorporar(Boolean permiteIncorporar) {
        this.permiteIncorporar = permiteIncorporar;
    }
}
