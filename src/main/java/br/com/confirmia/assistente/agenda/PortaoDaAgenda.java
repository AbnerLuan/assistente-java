package br.com.confirmia.assistente.agenda;

import java.util.Optional;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.equipe.FuncoesLiberadas;

/**
 * O único ponto que decide se a agenda vale (DA6): a chave geral {@code assistente.agenda.ativo} e a função extra {@code agenda} ligada para o cliente do contexto. As operações e o motor
 * recusam com {@code agenda_desligada} quando o portão fecha, sem ler tabela da agenda.
 */
@Component
@NoPerfilAtendimento
@EnableConfigurationProperties(PropriedadesDaAgenda.class)
public class PortaoDaAgenda {

	public static final String FUNCAO = "agenda";

	private final PropriedadesDaAgenda propriedades;
	private final FuncoesLiberadas funcoes;
	private final JdbcClient jdbc;

	PortaoDaAgenda(PropriedadesDaAgenda propriedades, FuncoesLiberadas funcoes, JdbcClient jdbc) {
		this.propriedades = propriedades;
		this.funcoes = funcoes;
		this.jdbc = jdbc;
	}

	/** A chave geral está ligada (não olha o cliente). */
	public boolean chaveLigada() {
		return propriedades.ativo();
	}

	/** A chave geral e a função do cliente do contexto. */
	public boolean valeParaCliente() {
		return propriedades.ativo() && funcoes.ligada(FUNCAO);
	}

	/** Recusa com {@code agenda_desligada} se o portão está fechado. */
	public void exigir() {
		if (!valeParaCliente()) {
			throw new ErroDaAgenda("agenda_desligada");
		}
	}

	/**
	 * A agenda vale para o número (DG4.2)? Primeiro o portão do cliente (sem ler tabela da agenda se fechado); depois uma leitura só de {@code agenda_numero} e {@code agenda}: vazio se o número
	 * não aponta, a agenda está inativa ou o {@code modo_ia} é {@code desligada}.
	 */
	public Optional<AgendaDoNumero> valeParaNumero(long numeroId) {
		return ler(numeroId, true);
	}

	/**
	 * O mesmo para a equipe pelo grupo (AG7, DG7.1): a agenda ativa a que o número aponta, <b>sem olhar o {@code modo_ia}</b> (a agenda da equipe funciona com a IA da agenda desligada). Vazio se o portão fecha,
	 * o número não aponta ou a agenda está inativa.
	 */
	public Optional<AgendaDoNumero> valeParaEquipe(long numeroId) {
		return ler(numeroId, false);
	}

	private Optional<AgendaDoNumero> ler(long numeroId, boolean comModoDaIa) {
		if (!valeParaCliente()) {
			return Optional.empty();
		}
		return jdbc.sql("SELECT a.id, a.fuso, a.modo_ia, a.ia_altera_ate_horas, a.ofertas, a.sugerir_apos_faltas, a.pendente_validade_min, a.lista_de_espera "
				+ "FROM agenda_numero an JOIN agenda a ON a.id = an.agenda_id WHERE an.numero_id = ? AND a.ativa"
				+ (comModoDaIa ? " AND a.modo_ia <> 'desligada'" : "")).param(numeroId)
				.query((rs, i) -> {
					int lido = rs.getInt("sugerir_apos_faltas");
					Integer faltas = rs.wasNull() ? null : lido;
					return new AgendaDoNumero(rs.getLong("id"), rs.getString("fuso"), rs.getString("modo_ia"), rs.getInt("ia_altera_ate_horas"),
							rs.getInt("ofertas"),
							faltas, rs.getInt("pendente_validade_min"), rs.getBoolean("lista_de_espera"));
				}).optional();
	}
}
