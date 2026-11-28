package com.ambientiza.api.repositories;

import com.ambientiza.api.models.InicioConteudo;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface InicioConteudoRepository extends JpaRepository<InicioConteudo, Long> {
    Optional<InicioConteudo> findByUsuarioIdUsuarioAndTarefaIdTarefa(Long idUsuario, Long idTarefa);

    void deleteByTarefaIdTarefa(Long idTarefa);
}
