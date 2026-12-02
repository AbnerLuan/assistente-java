package br.com.confirmia.assistente.agenda;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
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

	PortaoDaAgenda(PropriedadesDaAgenda propriedades, FuncoesLiberadas funcoes) {
		this.propriedades = propriedades;
		this.funcoes = funcoes;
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
}
