package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

import br.com.confirmia.assistente.base.equipe.cobranca.ReguaDaCobranca;
import br.com.confirmia.assistente.base.equipe.cobranca.asaas.ClienteDoAsaas;
import br.com.confirmia.assistente.base.equipe.cobranca.asaas.ReprocessoDoAsaas;
import br.com.confirmia.assistente.base.teste.BaseDoCadastro;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;

/**
 * Spec A, CAA.5, CAA.10, CAA.16 e CAA.18: com as chaves no padrão (régua {@code desligada}, Asaas e webhook desligados) a produção segue idêntica: a régua não roda, nenhum cliente HTTP
 * do Asaas existe, as rotas do Asaas e o webhook dão {@code 404}, e a cobrança de um cliente sem assinatura é {@code {"estado": null}}.
 */
class CobrancaDesligadaTest extends BaseDoCadastro {

	@Autowired
	private ApplicationContext contexto;
	@Autowired
	private ReguaDaCobranca regua;

	@Test
	void caa5_com_a_regua_desligada_ela_nao_roda_nem_com_assinatura_vencida() {
		var c = criarCliente("Clínica A", "a@exemplo.com.br");
		naCamada(j -> j.sql("INSERT INTO equipe.plano (codigo, nome, ativo) VALUES ('teste-plano', 'Plano', true)").update());
		naCamada(j -> j.sql("INSERT INTO equipe.assinatura (cliente_id, plano_id, periodicidade, estado, teste_ate, criado_em, atualizado_em) "
				+ "SELECT ?, id, 'mensal', 'teste', '2026-10-01T00:00:00-03:00', now(), now() FROM equipe.plano WHERE codigo = 'teste-plano'")
				.params(c.clienteId()).update());
		relogio.avancar(java.time.Duration.ofDays(90));
		var volta = ForaDoContexto.chamar(() -> regua.volta());
		assertThat(volta.tratadas()).isZero();
		assertThat(volta.mudancas()).isZero();
		assertThat(escalarNoCliente(c.clienteId(), String.class, "SELECT situacao FROM cliente")).isEqualTo("ativo");
		assertThat(escalarNaCamada(String.class, "SELECT estado FROM equipe.assinatura WHERE cliente_id = ?", c.clienteId())).isEqualTo("teste");
	}

	@Test
	void caa16_nenhum_cliente_http_do_asaas_existe_e_as_rotas_dao_404() {
		assertThat(contexto.getBeanNamesForType(ClienteDoAsaas.class)).isEmpty();
		assertThat(contexto.getBeanNamesForType(ReprocessoDoAsaas.class)).isEmpty();
		var c = criarCliente("Clínica A", "a@exemplo.com.br");
		assertThat(status(enviar("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/asaas", tokenDaEquipe(), json("forma", "cartao"))))
				.isEqualTo(404);
		assertThat(status(enviar("POST", "/api/equipe/clientes/" + c.clienteId() + "/assinatura/asaas/sincronizar", tokenDaEquipe(), (String) null)))
				.isEqualTo(404);
	}

	@Test
	void caa18_com_a_chave_do_webhook_desligada_a_rota_da_404_mesmo_com_o_token_certo() {
		var r = enviar("POST", "/api/asaas/webhook", null, "{\"id\":\"evt_teste_1\",\"event\":\"PAYMENT_RECEIVED\"}",
				Map.of("asaas-access-token", "qualquer-token"));
		assertThat(status(r)).isEqualTo(404);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.evento_asaas")).isZero();
	}

	@Test
	void caa10_cliente_sem_assinatura_recebe_estado_nulo() {
		var c = criarCliente("Clínica A", "a@exemplo.com.br");
		liberarDaTrocaDeSenha(c);
		var r = obter("/api/conta/cobranca", tokenDoUsuarioNoCliente(c.usuarioId()));
		assertThat(status(r)).isEqualTo(200);
		assertThat(texto(r)).isEqualTo("{\"estado\":null}");
	}
}
