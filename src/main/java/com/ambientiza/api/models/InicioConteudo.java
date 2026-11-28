package com.ambientiza.api.models;

import jakarta.persistence.*;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;

// Quando o usuário abriu o artigo/vídeo de uma missão de conteúdo. O backend usa isso para
// conferir o tempo mínimo na conclusão (o front sozinho poderia ser burlado chamando a API direto).
@Entity
@Table(uniqueConstraints = @UniqueConstraint(columnNames = {"id_usuario", "id_tarefa"}))
public class InicioConteudo {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long idInicio;
    @ManyToOne(optional = false) @JoinColumn(name = "id_usuario", nullable = false)
    private Usuarios usuario;
    @ManyToOne(optional = false) @JoinColumn(name = "id_tarefa", nullable = false)
    private Tarefas tarefa;
    @NotNull
    private LocalDateTime iniciadoEm;

    public InicioConteudo() {}

    public InicioConteudo(Usuarios usuario, Tarefas tarefa, LocalDateTime iniciadoEm) {
        this.usuario = usuario;
        this.tarefa = tarefa;
        this.iniciadoEm = iniciadoEm;
    }

    public Long getIdInicio() {
        return idInicio;
    }

    public Usuarios getUsuario() {
        return usuario;
    }

    public Tarefas getTarefa() {
        return tarefa;
    }

    public LocalDateTime getIniciadoEm() {
        return iniciadoEm;
    }

    public void setIniciadoEm(LocalDateTime iniciadoEm) {
        this.iniciadoEm = iniciadoEm;
    }
}
