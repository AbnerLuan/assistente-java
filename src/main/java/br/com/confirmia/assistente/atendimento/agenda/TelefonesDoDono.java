package br.com.confirmia.assistente.atendimento.agenda;

import java.util.ArrayList;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.agenda.AvisosDaAgenda;
import br.com.confirmia.assistente.agenda.AvisosDaAgenda.Telefone;
import br.com.confirmia.assistente.agenda.ConsultasDaAgenda;
import br.com.confirmia.assistente.atendimento.ContatosIgnorados;
import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;

/**
 * O cadastro dos telefones do dono que recebem o resumo e os avisos no privado (AG7, DG7.10, CAG7.6). Ao cadastrar, o telefone entra em {@code contato_ignorado} de cada número da agenda (apelido "Avisos da
 * agenda", criado por {@code agenda}), para a IA nunca atender o dono quando ele responde; ao remover, sai só a linha criada pela agenda (a que a equipe ignorou antes fica). Lista cheia (200): recusa e desfaz.
 */
@Component
@NoPerfilAtendimento
class TelefonesDoDono {

	static final String APELIDO = "Avisos da agenda";
	static final String CRIADO_POR = "agenda";

	private final AvisosDaAgenda avisos;
	private final ConsultasDaAgenda consultas;
	private final ContatosIgnorados ignorados;

	TelefonesDoDono(AvisosDaAgenda avisos, ConsultasDaAgenda consultas, ContatosIgnorados ignorados) {
		this.avisos = avisos;
		this.consultas = consultas;
		this.ignorados = ignorados;
	}

	private List<Long> numeros() {
		return consultas.numerosDaAgenda(consultas.agenda().idGravado());
	}

	/** {@link ContatosIgnorados.Invalido} no telefone ruim; {@link ContatosIgnorados.ListaCheia} se algum número está com 200; {@code limite_de_telefones} e {@code telefone_repetido} da agenda. */
	Telefone adicionar(String bruto, @Nullable Long usuarioId) {
		String telefone = ContatosIgnorados.normalizar(bruto);
		// O aviso vai ao privado de uma pessoa: só dígitos (8 a 20), nunca um @lid nem um grupo
		if (!telefone.matches("[0-9]{8,20}")) {
			throw new ContatosIgnorados.Invalido("contato", "Informe um telefone com DDD, só com números.");
		}
		Telefone novo = avisos.adicionarTelefone(telefone, usuarioId);
		var feitos = new ArrayList<Long>();
		try {
			for (long numeroId : numeros()) {
				try {
					ignorados.incluir(numeroId, telefone, APELIDO, CRIADO_POR);
					feitos.add(numeroId);
				}
				catch (ContatosIgnorados.Repetido jaIgnorado) {
					// a equipe já o ignorava: fica como está (e a remoção não o tira)
				}
			}
		}
		catch (RuntimeException falha) {
			feitos.forEach(n -> ignorados.removerCriadoPor(n, telefone, CRIADO_POR));
			avisos.removerTelefone(novo.id());
			throw falha;
		}
		return novo;
	}

	/** Remove; falso se o id não é da agenda. */
	boolean remover(long id) {
		var removido = avisos.removerTelefone(id);
		if (removido.isEmpty()) {
			return false;
		}
		for (long numeroId : numeros()) {
			ignorados.removerCriadoPor(numeroId, removido.get().telefone(), CRIADO_POR);
		}
		return true;
	}

	/**
	 * Põe os telefones do dono na lista de ignorados de todo número da agenda, inclusive os que foram apontados para ela depois do cadastro (nunca a IA atende o dono). Idempotente; lista cheia ou
	 * telefone já ignorado pela equipe ficam como estão. Nunca lança.
	 */
	void sincronizar() {
		try {
			var lista = avisos.telefones();
			if (lista.isEmpty()) {
				return;
			}
			for (long numeroId : numeros()) {
				for (var t : lista) {
					try {
						ignorados.incluir(numeroId, t.telefone(), APELIDO, CRIADO_POR);
					}
					catch (ContatosIgnorados.Repetido | ContatosIgnorados.ListaCheia jaTem) {
						// fica como está
					}
				}
			}
		}
		catch (RuntimeException falha) {
			org.slf4j.LoggerFactory.getLogger(TelefonesDoDono.class).error("Agenda: falha ao sincronizar os telefones do dono ({})",
					falha.getClass().getSimpleName());
		}
	}
}
