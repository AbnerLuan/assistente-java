package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.BaseDaAtivacao;

/**
 * Spec A, A4, CAA.25: com a chave {@code assistente.cobranca.cartao-na-ativacao} ligada, aprovar um cadastro sem cartão confirmado pelo Asaas e sem cortesia vigente dá
 * {@code 409 cobranca_pendente} e o cliente segue {@code pendente}; com o cartão confirmado ou com cortesia, a aprovação é a da C3. Com a chave desligada (o padrão) a aprovação é a da C3
 * sem mudança: os testes da C3 ({@code FilaDeAprovacaoTest}) passam iguais.
 */
@TestPropertySource(properties = "assistente.cobranca.cartao-na-ativacao=true")
class AprovacaoComCobrancaTest extends BaseDaAtivacao {

	@org.springframework.beans.factory.annotation.Autowired
	private br.com.confirmia.assistente.base.equipe.cobranca.asaas.AplicadorDePagamentos aplicador;
	@org.springframework.beans.factory.annotation.Autowired
	private br.com.confirmia.assistente.base.equipe.cobranca.Cobranca cobranca;

	@BeforeEach
	void plano() {
		naCamada(j -> j.sql("INSERT INTO equipe.plano (codigo, nome, ativo) VALUES ('estetica-essencial', 'Essencial de teste', true)").update());
		naCamada(j -> j.sql("INSERT INTO equipe.preco_do_plano (plano_id, periodicidade, valor_centavos, vigente_desde, motivo, criado_em) "
				+ "SELECT id, 'mensal', 10000, '2026-01-01T00:00:00-03:00', 'preço de teste', now() FROM equipe.plano").update());
	}

	private void assinatura(long cliente) {
		var r = enviar("POST", "/api/equipe/clientes/" + cliente + "/assinatura", tokenDaEquipe(),
				json("plano", "estetica-essencial", "periodicidade", "mensal", "teste_ate", "2026-12-30"));
		assertThat(status(r)).as(texto(r)).isEqualTo(201);
	}

	@Test
	void caa25_sem_cartao_e_sem_cortesia_a_aprovacao_da_409_e_o_cliente_segue_pendente() {
		var p = novoPendente("ana@clinica.com.br");
		preencherEEnviar(p, "Clínica Aurora");
		var semNada = aprovar(p.clienteId());
		assertThat(status(semNada)).isEqualTo(409);
		assertThat(detalhe(semNada)).isEqualTo("cobranca_pendente");
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT situacao FROM cliente")).isEqualTo("pendente");
		assinatura(p.clienteId());
		var semCartao = aprovar(p.clienteId());
		assertThat(status(semCartao)).as("a assinatura sozinha não basta").isEqualTo(409);
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT situacao FROM cliente")).isEqualTo("pendente");
	}

	@Test
	void caa25_com_o_cartao_confirmado_a_aprovacao_e_a_da_c3() {
		var p = novoPendente("ana@clinica.com.br");
		preencherEEnviar(p, "Clínica Aurora");
		assinatura(p.clienteId());
		long existente = escalarNaCamada(Long.class, "SELECT id FROM equipe.assinatura WHERE cliente_id = ?", p.clienteId());
		// o cartão é confirmado pelo caminho de verdade: a cobrança lida do Asaas (paga, no cartão) passa pelo AplicadorDePagamentos
		naCamada(j -> j.sql("INSERT INTO equipe.conta (cliente_id, razao_social, documento, email_cobranca, asaas_cliente_id, criado_em, atualizado_em) "
				+ "VALUES (?, 'Aurora Ltda', '11.222.333/0001-81', 'ana@clinica.com.br', 'cus_teste_aprovacao', now(), now())").params(p.clienteId()).update());
		var pago = tools.jackson.databind.json.JsonMapper.builder().build().readTree("{\"id\":\"pay_teste_aprovacao\",\"customer\":\"cus_teste_aprovacao\","
				+ "\"status\":\"RECEIVED\",\"value\":10.00,\"dueDate\":\"2026-12-30\",\"billingType\":\"CREDIT_CARD\",\"paymentDate\":\"2026-11-20\"}");
		assertThat(br.com.confirmia.assistente.base.teste.ForaDoContexto.chamar(() -> cobranca.naTransacao(() -> aplicador.aplicar(pago))).ignorado())
				.isFalse();
		assertThat(escalarNaCamada(Boolean.class, "SELECT cartao_confirmado_em IS NOT NULL FROM equipe.assinatura WHERE cliente_id = ?", p.clienteId()))
				.isTrue();
		var r = aprovar(p.clienteId());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT situacao FROM cliente")).isEqualTo("ativo");
		// spec B, CAB.5: a aprovação não cria outra assinatura e a existente fica intacta
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.assinatura WHERE cliente_id = ?", p.clienteId())).isEqualTo(1L);
		assertThat(escalarNaCamada(Long.class, "SELECT id FROM equipe.assinatura WHERE cliente_id = ?", p.clienteId())).isEqualTo(existente);
		assertThat(escalarNaCamada(String.class, "SELECT teste_ate::date::text FROM equipe.assinatura WHERE cliente_id = ?", p.clienteId()))
				.isEqualTo("2026-12-30");
	}

	@Test
	void caa25_com_cortesia_vigente_a_aprovacao_e_a_da_c3() {
		var p = novoPendente("ana@clinica.com.br");
		preencherEEnviar(p, "Clínica Aurora");
		assinatura(p.clienteId());
		var cortesia = enviar("POST", "/api/equipe/clientes/" + p.clienteId() + "/assinatura/condicoes", tokenDaEquipe(),
				json("tipo", "cortesia", "motivo", "cortesia de lançamento", "fim", "2026-12-30"));
		assertThat(status(cortesia)).as(texto(cortesia)).isEqualTo(201);
		var r = aprovar(p.clienteId());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT situacao FROM cliente")).isEqualTo("ativo");
	}
}
