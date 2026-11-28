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
		naCamada(j -> j.sql("UPDATE equipe.assinatura SET cartao_confirmado_em = now() WHERE cliente_id = ?").params(p.clienteId()).update());
		var r = aprovar(p.clienteId());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(escalarNoCliente(p.clienteId(), String.class, "SELECT situacao FROM cliente")).isEqualTo("ativo");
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
