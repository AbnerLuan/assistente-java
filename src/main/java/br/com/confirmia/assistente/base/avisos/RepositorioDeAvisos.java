package br.com.confirmia.assistente.base.avisos;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Optional;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.seguranca.Permissoes;

/**
 * O SQL dos avisos jurídicos do cliente do contexto (spec J): o responsável (o usuário de menor id, o mesmo de {@code ContaDoCliente}) e a reserva de cada aviso
 * ({@code aviso_juridico}, V27). Quem chama liga o cliente.
 */
@Component
class RepositorioDeAvisos {

	private final JdbcClient jdbc;
	private final Clock relogio;
	private final Permissoes permissoes;

	RepositorioDeAvisos(JdbcClient jdbc, Clock relogio, Permissoes permissoes) {
		this.permissoes = permissoes;
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/**
	 * O login do responsável do cliente do contexto (é o e-mail dele), pela mesma regra do painel ({@link Permissoes#usuarioResponsavel}): o usuário ativo de menor id com
	 * {@code atendimento_exclusao} em editar. Vazio se não há (nada é enviado).
	 */
	Optional<String> loginDoResponsavel() {
		return permissoes.usuarioResponsavel().flatMap(this::loginDe);
	}

	/** O login de um usuário do cliente do contexto. */
	Optional<String> loginDe(long usuarioId) {
		return jdbc.sql("SELECT login FROM painel_usuario WHERE id = ?").param(usuarioId).query(String.class).optional();
	}

	/** Reserva o aviso: verdadeiro só para quem inseriu a linha (duas voltas, ou duas instâncias, reservam uma vez). */
	boolean reservar(String chave) {
		return jdbc.sql("INSERT INTO aviso_juridico (chave, reservado_em) VALUES (?, ?) ON CONFLICT(tenant_id, chave) DO NOTHING")
				.params(chave, OffsetDateTime.now(relogio)).update() == 1;
	}

	/** Solta a reserva de um envio que não saiu, para a volta seguinte tentar de novo. */
	void soltar(String chave) {
		jdbc.sql("DELETE FROM aviso_juridico WHERE chave = ?").param(chave).update();
	}
}
