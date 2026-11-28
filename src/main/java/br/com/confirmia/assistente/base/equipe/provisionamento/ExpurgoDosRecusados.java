package br.com.confirmia.assistente.base.equipe.provisionamento;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;

import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;

import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;
import br.com.confirmia.assistente.base.cliente.IdDoCliente;
import br.com.confirmia.assistente.base.expurgo.ParteDoExpurgo;

/**
 * A retenção do cliente recusado (spec C, C3, D19), no expurgo diário: 90 dias depois da recusa o formulário, o usuário (e, em cascata, as permissões e a identidade dele) são apagados, o login dele na auditoria vira {@code usuario_expurgado:<id>} e o nome do cliente vira {@code cliente encerrado #<id>};
 * o {@code cliente} fica {@code encerrado}, sem dado pessoal, e os aceites ficam 5 anos (prova do contrato: a aplicação nem tem {@code DELETE} neles). A lista dos recusados vem da
 * camada da equipe ({@code equipe.ativacao}); o que é do cliente se apaga de dentro dele, pelo caminho explícito da F4. A marca {@code dados_apagados_em} evita olhar o mesmo cliente
 * todo dia.
 */
@Component
@Order(61)
class ExpurgoDosRecusados implements ParteDoExpurgo {

	private static final long DIAS_DE_RETENCAO = 90;
	private static final int LOTE = 100;

	private final RepositorioDeAtivacao ativacoes;
	private final FormularioDeAtivacao formulario;
	private final JdbcClient jdbc;
	private final Clock relogio;

	ExpurgoDosRecusados(RepositorioDeAtivacao ativacoes, FormularioDeAtivacao formulario, JdbcClient jdbc, Clock relogio) {
		this.ativacoes = ativacoes;
		this.formulario = formulario;
		this.jdbc = jdbc;
		this.relogio = relogio;
	}

	@Override
	public Optional<String> expurgar() {
		OffsetDateTime agora = OffsetDateTime.now(relogio);
		int apagados = ContextoDoCliente.naCamadaDaEquipe(() -> {
			int total = 0;
			for (long clienteId : ativacoes.recusadosParaExpurgar(agora.minusDays(DIAS_DE_RETENCAO), LOTE)) {
				List<Long> usuarios = ContextoDoCliente.entrarNoCliente(new IdDoCliente(clienteId),
						() -> jdbc.sql("SELECT id FROM painel_usuario ORDER BY id").query(Long.class).list());
				// A auditoria fica, mas sem o e-mail da pessoa no login (o id do usuário já não existe depois): a aplicação não tem UPDATE nela, só a função da V29, da camada
				for (long usuarioId : usuarios) {
					if (!ativacoes.anonimizarLoginDaAuditoria(clienteId, usuarioId, agora)) {
						throw new IllegalStateException(
								"O login do usuário " + usuarioId + " do cliente recusado " + clienteId + " não pôde ser anonimizado na auditoria");
					}
				}
				ContextoDoCliente.entrarNoCliente(new IdDoCliente(clienteId), () -> {
					formulario.apagar();
					jdbc.sql("DELETE FROM painel_usuario").update();
					return null;
				});
				if (!ativacoes.anonimizarClienteRecusado(clienteId)) {
					throw new IllegalStateException("O cliente recusado " + clienteId + " não pôde ser anonimizado");
				}
				ativacoes.marcarDadosApagados(clienteId, agora);
				total++;
			}
			return total;
		});
		return apagados > 0 ? Optional.of("Expurgo: dados de " + apagados + " cliente(s) recusado(s) apagados (formulário e usuário)") : Optional.empty();
	}

	@Override
	public String mensagemDeFalha() {
		return "Falha no expurgo diário dos clientes recusados";
	}

	@Override
	public boolean daCamada() {
		return true;
	}
}
