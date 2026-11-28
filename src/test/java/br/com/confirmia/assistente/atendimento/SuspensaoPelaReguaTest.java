package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.base.equipe.cobranca.Cobranca;
import br.com.confirmia.assistente.base.equipe.cobranca.ReguaDaCobranca;
import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * Spec A, CAA.4 e CAA.6: o cliente suspenso PELA RÉGUA (a assinatura foi semeada por SQL no cliente da instalação, que a API recusa de propósito) para de responder: o webhook da Evolution
 * grava a mensagem e mais nada; e, quando a baixa manual o reativa, nenhuma conversa gravada durante a suspensão recebe resposta (F4, D14).
 */
@TestPropertySource(properties = "assistente.cobranca.regua.modo=ativa")
@Timeout(180)
class SuspensaoPelaReguaTest extends BaseDoAgendador {

	@Autowired
	private ReguaDaCobranca regua;
	@Autowired
	private Cobranca cobranca;

	private JdbcClient naCamada() {
		return JdbcClient.create(PostgresDeTeste.compartilhado().comoDonoNaCamada());
	}

	@BeforeEach
	void semear() {
		ligar("ia_primeiro");
		var j = naCamada();
		j.sql("INSERT INTO equipe.plano (codigo, nome, ativo) VALUES ('plano-de-teste', 'Plano de teste', true)").update();
		j.sql("INSERT INTO equipe.preco_do_plano (plano_id, periodicidade, valor_centavos, vigente_desde, motivo, criado_em) SELECT id, 'mensal', 10000, '2026-01-01T00:00:00-03:00', 'teste', now() "
				+ "FROM equipe.plano").update();
		j.sql("INSERT INTO equipe.assinatura (cliente_id, plano_id, periodicidade, estado, teste_ate, preco_id, criado_em, atualizado_em) "
				+ "SELECT 1, p.id, 'mensal', 'teste', '2026-10-08T00:00:00-03:00', x.id, now(), now() FROM equipe.plano p JOIN equipe.preco_do_plano x ON x.plano_id = p.id")
				.update();
	}

	/** O próximo contexto do Spring sobe conferindo que o cliente da instalação está ativo (CAF2.14): o banco compartilhado não pode ficar suspenso. */
	@AfterEach
	void reativar() {
		PostgresDeTeste.compartilhado().semearComoDono(1, "UPDATE cliente SET situacao = 'ativo' WHERE id = 1");
	}

	private String situacaoDoCliente() {
		return JdbcClient.create(PostgresDeTeste.compartilhado().comoSuperusuario()).sql("SELECT situacao FROM cliente WHERE id = 1").query(String.class)
				.single();
	}

	private void suspenderPelaRegua() {
		assertThat(ForaDoContexto.chamar(() -> regua.volta()).mudancas()).isEqualTo(1);
		assertThat(situacaoDoCliente()).isEqualTo("suspenso");
	}

	@Test
	void caa4_depois_da_suspensao_da_regua_o_webhook_da_evolution_grava_e_nao_responde() {
		suspenderPelaRegua();
		cliente("oi, escrevendo depois da suspensão pela régua");
		assentar();
		assertThat(contar("webhook_evento", "")).isEqualTo(1);
		assertThat(mensagensDe(numA, CLI).getFirst().get("conteudo").toString()).contains("depois da suspensão pela régua");
		vencer();
		assertThat(rodarAgendador()).isZero();
		assertThat(PonteDasFalsas.anthropicPedidos()).isZero();
		assertThat(empresa.quantos()).isZero();
		assertThat(envios()).isEmpty();
		assertThat(pedidos()).isEmpty();
		assertThat(contar("mensagem_enviada", "")).isZero();
	}

	@Test
	void caa6_a_baixa_manual_reativa_e_nenhuma_conversa_gravada_na_suspensao_recebe_resposta() {
		suspenderPelaRegua();
		cliente("primeira, na suspensão");
		cliente("segunda, na suspensão");
		assentar();
		var quem = new Cobranca.Quem(1, "dono");
		var baixa = ForaDoContexto.chamar(() -> cobranca.baixaManual(1, 10_000, LocalDate.of(2026, 10, 8),
				OffsetDateTime.of(2026, 10, 12, 10, 0, 0, 0, ZoneOffset.UTC), "Pix direto", quem));
		assertThat(baixa).as("estado depois da baixa").containsEntry("estado", "ativa");
		assertThat(situacaoDoCliente()).isEqualTo("ativo");
		vencer(3600);
		assertThat(rodarAgendador()).as("nada pendente das mensagens da suspensão").isZero();
		assertThat(empresa.quantos()).isZero();
		assertThat(envios()).as("zero envios às conversas gravadas na suspensão").isEmpty();
		assertThat(pedidos()).isEmpty();
		assertThat(contar("mensagem_enviada", "")).isZero();
	}
}
