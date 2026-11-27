package br.com.confirmia.assistente.base.seguranca;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.expurgo.ParteDoExpurgo;

/**
 * O registro de acesso ao painel dos usuários do cliente (spec J, D4; Marco Civil, art. 15): um por login bem-sucedido, com o usuário, o login, o IP e o momento
 * ({@code timestamptz}). Guardado por {@link #MESES_DE_GUARDA} meses de calendário e apagado depois pelo expurgo diário (nunca antes, e não por mais tempo: art. 16). Roda no
 * contexto do cliente do login. Uma falha ao gravar só loga (sem o IP): o login não cai por causa do registro. É também a parte do expurgo diário que o apaga, em cada cliente.
 */
@Component
@Order(70)
public class RegistroDeAcessos implements ParteDoExpurgo {

	/** O prazo mínimo e máximo de guarda do registro de acesso: 6 meses (Marco Civil, art. 15). */
	public static final int MESES_DE_GUARDA = 6;

	private static final Logger LOG = LoggerFactory.getLogger("assistente");

	private final JdbcClient jdbc;
	private final Clock relogio;

	RegistroDeAcessos(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/** Grava o acesso do usuário no cliente do contexto; uma falha loga e segue. */
	public void registrar(long usuarioId, String login, String ip) {
		try {
			jdbc.sql("INSERT INTO registro_de_acesso (usuario_id, login, ip, momento) VALUES (?, ?, ?, ?)")
					.params(usuarioId, login, ip, OffsetDateTime.now(relogio))
					.update();
		}
		catch (RuntimeException falhou) {
			LOG.warn("Registro de acesso do usuário {} não gravado: {}", usuarioId, falhou.getClass().getSimpleName());
		}
	}

	@Override
	public Optional<String> expurgar() {
		int apagados = jdbc.sql("DELETE FROM registro_de_acesso WHERE momento < ?").param(OffsetDateTime.now(relogio).minusMonths(MESES_DE_GUARDA)).update();
		return apagados > 0 ? Optional.of("Expurgo: " + apagados + " registro(s) de acesso com mais de " + MESES_DE_GUARDA + " meses apagados")
				: Optional.empty();
	}

	@Override
	public String mensagemDeFalha() {
		return "Falha no expurgo diário dos registros de acesso";
	}
}
