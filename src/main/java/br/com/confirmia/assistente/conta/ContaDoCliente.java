package br.com.confirmia.assistente.conta;

import java.util.HashSet;
import java.util.List;

import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import br.com.confirmia.assistente.base.config.NoPerfilAtendimento;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.termos.DocumentosVigentes;
import br.com.confirmia.assistente.base.termos.RegistroDeAceites;

/**
 * O que o cliente faz na própria conta (spec C, C1): aceitar os termos vigentes. O responsável é o primeiro usuário do cliente (o que o provisionamento criou: o de
 * menor id); a equipe registra o aceite manual por outra rota.
 */
@Component
@NoPerfilAtendimento
class ContaDoCliente {

	/** Um documento que o corpo do pedido quer aceitar. */
	record Pedido(String documento, String versao) {
	}

	private final JdbcClient jdbc;
	private final TransactionTemplate transacao;
	private final DocumentosVigentes termos;
	private final RegistroDeAceites aceites;

	ContaDoCliente(JdbcClient jdbc, TransactionTemplate transacao, DocumentosVigentes termos, RegistroDeAceites aceites) {
		this.jdbc = jdbc;
		this.transacao = transacao;
		this.termos = termos;
		this.aceites = aceites;
	}

	/**
	 * Registra o aceite de cada documento pedido (todos ou nenhum). {@code 403 "responsavel"} se quem pede não é o responsável; {@code 422} se o documento não existe,
	 * se a versão não é a vigente ou se o mesmo documento vem duas vezes.
	 */
	void aceitar(@Nullable Long usuarioId, List<Pedido> pedidos, @Nullable String ip, @Nullable String agente) {
		if (usuarioId == null || !ehResponsavel(usuarioId)) {
			throw new ErroHttp(403, "responsavel");
		}
		var vistos = new HashSet<String>();
		for (Pedido pedido : pedidos) {
			var vigente = termos.vigente(pedido.documento());
			if (vigente.isEmpty() || !vigente.get().versao().equals(pedido.versao())) {
				throw new ErroHttp(422, "A versão " + pedido.versao() + " de " + pedido.documento() + " não é a vigente");
			}
			if (!vistos.add(pedido.documento())) {
				throw new ErroHttp(422, "O documento " + pedido.documento() + " aparece mais de uma vez");
			}
		}
		transacao.executeWithoutResult(status -> pedidos
				.forEach(p -> aceites.registrar(p.documento(), p.versao(), RegistroDeAceites.PAINEL, usuarioId, ip, agente, null, null)));
	}

	private boolean ehResponsavel(long usuarioId) {
		Long primeiro = jdbc.sql("SELECT min(id) FROM painel_usuario").query(Long.class).single();
		return primeiro != null && primeiro == usuarioId;
	}
}
