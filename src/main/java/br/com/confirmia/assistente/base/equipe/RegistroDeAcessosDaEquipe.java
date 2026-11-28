package br.com.confirmia.assistente.base.equipe;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.expurgo.ParteDoExpurgo;
import br.com.confirmia.assistente.base.seguranca.RegistroDeAcessos;

/**
 * O registro de acesso ao painel dos membros da equipe (spec J, D4; Marco Civil, art. 15): um por login bem-sucedido, com o membro, o IP e o momento, em
 * {@code equipe.registro_de_acesso_do_membro}. Mesmo prazo do registro dos clientes ({@link RegistroDeAcessos#MESES_DE_GUARDA} meses). Roda na camada da equipe, de onde o login do
 * membro já está; uma falha só loga. É também a parte do expurgo diário que apaga o vencido (na camada, fora de qualquer cliente).
 */
@Component
@Order(71)
public class RegistroDeAcessosDaEquipe implements ParteDoExpurgo {

	private static final Logger LOG = LoggerFactory.getLogger("assistente");

	private final JdbcClient jdbc;
	private final Clock relogio;

	RegistroDeAcessosDaEquipe(JdbcClient jdbc, Clock relogio) {
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	/** Grava o acesso do membro; abre a camada da equipe (login, sem contexto ligado). Uma falha loga e segue. */
	public void registrar(long membroId, String ip) {
		try {
			ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql("INSERT INTO equipe.registro_de_acesso_do_membro (membro_id, ip, momento) VALUES (?, ?, ?)")
					.params(membroId, ip, OffsetDateTime.now(relogio)).update());
		}
		catch (RuntimeException falhou) {
			LOG.warn("Registro de acesso do membro {} não gravado: {}", membroId, falhou.getClass().getSimpleName());
		}
	}

	@Override
	public Optional<String> expurgar() {
		int apagados = ContextoDoCliente.naCamadaDaEquipe(() -> jdbc.sql("DELETE FROM equipe.registro_de_acesso_do_membro WHERE momento < ?")
				.param(OffsetDateTime.now(relogio).minusMonths(RegistroDeAcessos.MESES_DE_GUARDA)).update());
		return apagados > 0
				? Optional.of("Expurgo: " + apagados + " registro(s) de acesso da equipe com mais de " + RegistroDeAcessos.MESES_DE_GUARDA + " meses apagados")
				: Optional.empty();
	}

	@Override
	public String mensagemDeFalha() {
		return "Falha no expurgo diário dos registros de acesso da equipe";
	}

	@Override
	public boolean daCamada() {
		return true;
	}
}
