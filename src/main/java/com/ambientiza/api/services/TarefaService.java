package com.ambientiza.api.services;

import com.ambientiza.api.dtos.Requisicoes.TarefaRequest;
import com.ambientiza.api.dtos.Respostas.TarefaResponse;
import com.ambientiza.api.dtos.Respostas.UsuarioResponse;
import com.ambientiza.api.enums.Status;
import com.ambientiza.api.enums.Tipo;
import com.ambientiza.api.enums.TipoConteudo;
import com.ambientiza.api.exceptions.ApiException;
import com.ambientiza.api.integracoes.VerificadorIncorporacao;
import com.ambientiza.api.models.InicioConteudo;
import com.ambientiza.api.models.ProgressoTarefas;
import com.ambientiza.api.models.Tarefas;
import com.ambientiza.api.models.Usuarios;
import com.ambientiza.api.repositories.InicioConteudoRepository;
import com.ambientiza.api.repositories.ProgressoTarefasRepository;
import com.ambientiza.api.repositories.TarefasRepository;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

@Service
public class TarefaService {
    // Folga para atrasos de rede entre o front contar o tempo e o backend conferir
    private static final Duration TOLERANCIA = Duration.ofSeconds(5);
    // Um início mais antigo que isso não vale: o usuário precisa abrir o conteúdo de novo
    private static final Duration VALIDADE_INICIO = Duration.ofHours(12);
    private static final Pattern ID_YOUTUBE = Pattern.compile(
            "^https?://(?:www\\.|m\\.)?(?:youtube\\.com/(?:watch\\?(?:.*&)?v=|shorts/|embed/|live/)|youtu\\.be/)([A-Za-z0-9_-]{11})");

    private final TarefasRepository tarefasRepository;
    private final ProgressoTarefasRepository progressoRepository;
    private final InicioConteudoRepository inicioRepository;
    private final UsuarioService usuarioService;
    private final VerificadorIncorporacao verificador;

    public TarefaService(TarefasRepository tarefasRepository, ProgressoTarefasRepository progressoRepository,
                         InicioConteudoRepository inicioRepository, UsuarioService usuarioService,
                         VerificadorIncorporacao verificador) {
        this.tarefasRepository = tarefasRepository;
        this.progressoRepository = progressoRepository;
        this.inicioRepository = inicioRepository;
        this.usuarioService = usuarioService;
        this.verificador = verificador;
    }

    // Artigos cadastrados antes dessa verificação existir: verifica em segundo plano ao subir o backend
    @EventListener(ApplicationReadyEvent.class)
    public void verificarArtigosPendentes() {
        Thread.ofVirtual().name("verifica-incorporacao").start(() -> {
            for (Tarefas t : tarefasRepository.findAll()) {
                if (t.getTipoConteudo() == TipoConteudo.ARTIGO && t.getPermiteIncorporar() == null) {
                    t.setPermiteIncorporar(verificador.permite(t.getLink()));
                    tarefasRepository.save(t);
                }
            }
        });
    }

    /** Id do vídeo para links do YouTube (watch, youtu.be, shorts, embed, live). */
    public static Optional<String> idYoutube(String link) {
        if (link == null) return Optional.empty();
        Matcher m = ID_YOUTUBE.matcher(link.trim());
        return m.find() ? Optional.of(m.group(1)) : Optional.empty();
    }

    private static LocalDate inicioPeriodo(Tipo tipo) {
        LocalDate hoje = LocalDate.now();
        return tipo == Tipo.SEMANAL ? hoje.with(TemporalAdjusters.previousOrSame(DayOfWeek.SUNDAY)) : hoje;
    }

    @Transactional(readOnly = true)
    public List<TarefaResponse> listarDoDia(Long idUsuario) {
        List<ProgressoTarefas> progresso = progressoRepository
                .findByUsuarioIdUsuarioAndDataConclusaoGreaterThanEqual(idUsuario, inicioPeriodo(Tipo.SEMANAL));
        return tarefasRepository.findAll().stream()
                .map(t -> TarefaResponse.de(t, progresso.stream().anyMatch(p ->
                        p.getTarefa().getIdTarefa().equals(t.getIdTarefa())
                                && !p.getDataConclusao().isBefore(inicioPeriodo(t.getTipo())))))
                .toList();
    }

    /** Registra que o usuário abriu o artigo/vídeo. Reabrir não zera o tempo (a não ser que o início tenha expirado). */
    @Transactional
    public void iniciar(Long idUsuario, Long idTarefa) {
        Tarefas tarefa = obter(idTarefa);
        if (tarefa.getLink() == null) {
            throw ApiException.invalido("Essa missão não tem artigo ou vídeo.");
        }
        LocalDateTime agora = LocalDateTime.now();
        Optional<InicioConteudo> existente = inicioRepository.findByUsuarioIdUsuarioAndTarefaIdTarefa(idUsuario, idTarefa);
        if (existente.isPresent()) {
            InicioConteudo inicio = existente.get();
            if (inicio.getIniciadoEm().isBefore(agora.minus(VALIDADE_INICIO))) inicio.setIniciadoEm(agora);
            return;
        }
        inicioRepository.save(new InicioConteudo(usuarioService.obterParaAtualizar(idUsuario), tarefa, agora));
    }

    @Transactional
    public UsuarioResponse concluir(Long idUsuario, Long idTarefa) {
        Usuarios usuario = usuarioService.obterParaAtualizar(idUsuario);
        Tarefas tarefa = obter(idTarefa);
        if (progressoRepository.existsByUsuarioIdUsuarioAndTarefaIdTarefaAndDataConclusaoGreaterThanEqual(
                idUsuario, idTarefa, inicioPeriodo(tarefa.getTipo()))) {
            throw ApiException.conflito("Essa missão já foi concluída neste período.");
        }
        if (tarefa.getLink() != null) {
            conferirTempoDeConteudo(idUsuario, tarefa);
        }

        ProgressoTarefas p = new ProgressoTarefas();
        p.setUsuario(usuario);
        p.setTarefa(tarefa);
        p.setDataConclusao(LocalDate.now());
        p.setStatus(Status.CONCLUIDO);
        progressoRepository.save(p);

        usuario.setSaldo(usuario.getSaldo() + tarefa.getPontosRecompensa());
        usuarioService.registrarAtividade(usuario);
        return usuarioService.paraResponse(usuario);
    }

    private void conferirTempoDeConteudo(Long idUsuario, Tarefas tarefa) {
        String acao = tarefa.getTipoConteudo() == TipoConteudo.VIDEO ? "assistir ao vídeo" : "ler o artigo";
        InicioConteudo inicio = inicioRepository.findByUsuarioIdUsuarioAndTarefaIdTarefa(idUsuario, tarefa.getIdTarefa())
                .orElseThrow(() -> ApiException.invalido("Para concluir essa missão, primeiro você precisa " + acao + "."));
        Duration decorrido = Duration.between(inicio.getIniciadoEm(), LocalDateTime.now());
        if (decorrido.compareTo(VALIDADE_INICIO) > 0) {
            throw ApiException.invalido("Faz muito tempo que você abriu esse conteúdo. Abra de novo para concluir a missão.");
        }
        Duration minimo = Duration.ofSeconds(tarefa.getTempoMinimoSegundos()).minus(TOLERANCIA);
        if (decorrido.compareTo(minimo) < 0) {
            throw ApiException.invalido("Ainda não deu tempo: você precisa " + acao + " por pelo menos "
                    + formatarTempo(tarefa.getTempoMinimoSegundos()) + ".");
        }
        inicioRepository.delete(inicio);   // a próxima conclusão (amanhã/semana que vem) exige abrir de novo
    }

    private static String formatarTempo(int segundos) {
        if (segundos < 60) return segundos + " s";
        return segundos % 60 == 0 ? (segundos / 60) + " min" : (segundos / 60) + " min " + (segundos % 60) + " s";
    }

    @Transactional(readOnly = true)
    public List<TarefaResponse> listarTodas() {
        return tarefasRepository.findAll().stream().map(t -> TarefaResponse.de(t, false)).toList();
    }

    @Transactional
    public TarefaResponse salvar(Long idTarefa, TarefaRequest req) {
        Tarefas t = idTarefa == null ? new Tarefas() : obter(idTarefa);
        t.setTitulo(req.titulo().trim());
        t.setDescricao(req.descricao().trim());
        t.setPontosRecompensa(req.pontosRecompensa());
        t.setTipo(req.tipo());
        aplicarConteudo(t, req);
        return TarefaResponse.de(tarefasRepository.save(t), false);
    }

    private void aplicarConteudo(Tarefas t, TarefaRequest req) {
        String link = req.link() == null ? "" : req.link().trim();
        if (link.isEmpty()) {
            t.setLink(null);
            t.setTipoConteudo(null);
            t.setTempoMinimoSegundos(null);
            t.setPermiteIncorporar(null);
            return;
        }
        if (req.tipoConteudo() == null || req.tempoMinimoSegundos() == null) {
            throw ApiException.invalido("Missões com link precisam do tipo de conteúdo e do tempo mínimo.");
        }
        try {
            URI uri = URI.create(link);
            boolean web = "https".equals(uri.getScheme()) || "http".equals(uri.getScheme());
            if (!web || uri.getHost() == null) throw new IllegalArgumentException();
        } catch (IllegalArgumentException e) {
            throw ApiException.invalido("Link inválido: use um endereço completo começando com https://");
        }
        if (req.tipoConteudo() == TipoConteudo.VIDEO && idYoutube(link).isEmpty()) {
            throw ApiException.invalido("Para vídeo, use um link do YouTube (youtube.com/watch?v=... ou youtu.be/...).");
        }
        boolean linkMudou = !link.equals(t.getLink());
        t.setLink(link);
        t.setTipoConteudo(req.tipoConteudo());
        t.setTempoMinimoSegundos(req.tempoMinimoSegundos());
        if (req.tipoConteudo() != TipoConteudo.ARTIGO) {
            t.setPermiteIncorporar(null);
        } else if (linkMudou || t.getPermiteIncorporar() == null) {
            t.setPermiteIncorporar(verificador.permite(link));   // false = abre em outra aba
        }
    }

    @Transactional
    public void remover(Long idTarefa) {
        Tarefas t = obter(idTarefa);
        if (progressoRepository.existsByTarefaIdTarefa(idTarefa)) {
            throw ApiException.conflito("Essa tarefa já foi concluída por usuários e não pode ser removida.");
        }
        inicioRepository.deleteByTarefaIdTarefa(idTarefa);
        tarefasRepository.delete(t);
    }

    private Tarefas obter(Long idTarefa) {
        return tarefasRepository.findById(idTarefa)
                .orElseThrow(() -> ApiException.naoEncontrado("Tarefa não encontrada."));
    }
}
