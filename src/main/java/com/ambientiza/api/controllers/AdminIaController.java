package com.ambientiza.api.controllers;

import com.ambientiza.api.dtos.Requisicoes.GerarQuizIaRequest;
import com.ambientiza.api.dtos.Requisicoes.GerarTarefasIaRequest;
import com.ambientiza.api.dtos.Respostas.QuizGeradoResponse;
import com.ambientiza.api.dtos.Respostas.TarefasGeradasResponse;
import com.ambientiza.api.services.GeradorConteudoService;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.*;

// Gerador com IA (Gemini). Devolve só rascunhos; acesso restrito a ROLE_ADMIN em SecurityConfig ("/admin/**").
@RestController
@RequestMapping("/admin/ia")
public class AdminIaController {
    private final GeradorConteudoService gerador;

    public AdminIaController(GeradorConteudoService gerador) {
        this.gerador = gerador;
    }

    @PostMapping("/quiz")
    public QuizGeradoResponse gerarQuiz(@RequestBody @Valid GerarQuizIaRequest req) {
        return gerador.gerarQuiz(req);
    }

    @PostMapping("/tarefas")
    public TarefasGeradasResponse gerarTarefas(@RequestBody @Valid GerarTarefasIaRequest req) {
        return gerador.gerarTarefas(req);
    }
}
