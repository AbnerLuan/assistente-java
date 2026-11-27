package br.com.confirmia.assistente.base.equipe.provisionamento;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.avisos.ConfirmacaoDoAceite;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.cliente.SessaoDaEquipe;
import br.com.confirmia.assistente.base.erro.ErroHttp;
import br.com.confirmia.assistente.base.termos.DocumentosVigentes;
import br.com.confirmia.assistente.base.termos.RegistroDeAceites;

/**
 * O aceite manual (spec C, C1, D8): enquanto o autocadastro não existe, o cliente aceita por escrito no WhatsApp e a equipe registra aqui, com a evidência (texto
 * curto) e o membro que registrou. Entra no cliente pelo caminho explícito da equipe; nada vai ao WhatsApp.
 */
@Component
public class AceiteManualDaEquipe {

	private final DocumentosVigentes termos;
	private final RegistroDeAceites aceites;
	private final JdbcClient jdbc;
	private final ConfirmacaoDoAceite confirmacao;

	AceiteManualDaEquipe(DocumentosVigentes termos, RegistroDeAceites aceites, JdbcClient jdbc, ConfirmacaoDoAceite confirmacao) {
		this.termos = termos;
		this.aceites = aceites;
		this.jdbc = jdbc;
		this.confirmacao = confirmacao;
	}

	/** {@code 404} se o cliente não existe; {@code 422} se o documento ou a versão não existem no repositório. */
	public void registrar(long clienteId, String documento, String versao, String evidencia, String ip, String agente) {
		SessaoDaEquipe membro = ContextoDoCliente.equipe().orElseThrow(() -> new IllegalStateException("Só a sessão da equipe registra aceite manual"));
		if (!termos.existe(documento, versao)) {
			throw new ErroHttp(422, "O documento " + documento + " não tem a versão " + versao);
		}
		ContextoDoCliente.naCamadaDaEquipe(() -> ContextoDoCliente.entrarNoCliente(new IdDoCliente(clienteId), () -> {
			// A política de cliente só deixa ver a linha do próprio cliente: existe ou não existe
			if (jdbc.sql("SELECT count(*) FROM cliente WHERE id = ?").param(clienteId).query(Long.class).single() == 0) {
				throw new ErroHttp(404, "Cliente não encontrado");
			}
			var gravado = aceites.gravar(documento, versao, RegistroDeAceites.MANUAL, null, ip, agente, evidencia, membro.membroId());
			// O aceite manual não tem usuário: a confirmação vai ao responsável do cliente, que aceitou por escrito (spec J, D2)
			gravado.idNovo().ifPresent(id -> confirmacao.confirmar(java.util.List.of(id)));
			return null;
		}));
	}
}
