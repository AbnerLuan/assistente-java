package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * O webhook de cliente encerrado (spec F4, F4b, D14, CAF4.22): {@code 200 {"ok": true}} (garantia 3), sem gravar nem tratar nada, nem o {@code webhook_evento}; o cliente
 * ativo ao lado segue como sempre, e o que volta a ativo volta a ser tratado. O suspenso passa pelo receptor como o ativo (a decisão de gravar sem responder é do tratamento:
 * {@code WebhookDeClienteSuspenso*Test}).
 */
abstract class WebhookDeClienteNaoAtivoBase extends BaseDoReceptor {

	private static final long B = 2;
	private static final long NUMERO_DE_B = 201;

	@BeforeEach
	void semearB() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(B, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(B, "INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (" + NUMERO_DE_B + ", '" + inst("b")
				+ "', 'B', false, true, 'desconhecido', now())");
		if (!ehAtendimento()) {
			banco.semearComoDono(B,
					"INSERT INTO conversa (id, numero_id, jid, tipo_jid, criada_em) VALUES (201, " + NUMERO_DE_B + ", '" + JID + "', 'individual', now())");
			prepararEntrega(JID);
		}
	}

	private MvcResult postarFora(String instancia, String waMsgId) {
		return ForaDoContexto.chamar(() -> postarMensagem(instancia, payload(JID, waMsgId, "oi")));
	}

	private long contarLinhas(String sql) {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getLong(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private static void situacao(long cliente, String situacao) {
		PostgresDeTeste.compartilhado().semearComoDono(cliente, "UPDATE cliente SET situacao = '" + situacao + "' WHERE id = " + cliente);
	}

	@Test
	void caf4_22_o_webhook_do_cliente_encerrado_da_200_ok_e_nao_grava_nem_trata_nada() {
		situacao(B, "encerrado");
		var r = postarFora(inst("b"), "K-ENCERRADO");
		assertThat(ok(r, true)).as("200 {\"ok\": true}, como sempre (garantia 3)").isTrue();
		nadaProcessado();
		assertThat(contarLinhas("SELECT count(*) FROM webhook_evento")).as("nem o webhook_evento").isZero();
		assertThat(contarLinhas("SELECT count(*) FROM conversa WHERE tenant_id = 2 AND autorizada")).isZero();
		// reentregue: continua ignorado
		assertThat(ok(postarFora(inst("b"), "K-ENCERRADO"), true)).isTrue();
		nadaProcessado();
		assertThat(contarLinhas("SELECT count(*) FROM webhook_evento")).isZero();
	}

	@Test
	void d15_o_webhook_do_cliente_pendente_e_tratado_como_o_de_um_encerrado() {
		situacao(B, "pendente");
		assertThat(ok(postarFora(inst("b"), "K-PENDENTE"), true)).as("200 {\"ok\": true} (garantia 3)").isTrue();
		nadaProcessado();
		assertThat(contarLinhas("SELECT count(*) FROM webhook_evento")).as("nem o webhook_evento").isZero();
		situacao(B, "ativo");
		assertThat(ok(postarFora(inst("b"), "K-LIBERADO"), true)).isTrue();
		assertThat(aguardar(() -> !destino().recebidas.isEmpty(), 30_000)).isTrue();
	}

	@Test
	void caf4_22_o_cliente_ativo_ao_lado_do_encerrado_segue_como_sempre() {
		situacao(B, "encerrado");
		assertThat(ok(postarFora(inst("b"), "K-DE-B"), true)).isTrue();
		assertThat(ok(postarFora(principal(), "K-DE-A"), true)).isTrue();
		assertThat(aguardar(() -> !destino().recebidas.isEmpty(), 30_000)).isTrue();
		nadaProcessadoAlemDe(1);
		assertThat(destino().recebidas.getFirst().numeroId()).isEqualTo(numeroId);
		assertThat(contarLinhas("SELECT count(*) FROM webhook_evento WHERE tenant_id = 1")).isEqualTo(1);
		assertThat(contarLinhas("SELECT count(*) FROM webhook_evento WHERE tenant_id = 2")).isZero();
	}

	private void nadaProcessadoAlemDe(int esperadas) {
		assentar();
		assertThat(destino().recebidas).hasSize(esperadas);
	}

	@Test
	void caf4_22_o_cliente_suspenso_passa_pelo_receptor_como_o_ativo_e_o_que_volta_a_ativo_volta_a_ser_tratado() {
		situacao(B, "suspenso");
		assertThat(ok(postarFora(inst("b"), "K-SUSPENSO"), true)).isTrue();
		assertThat(aguardar(() -> !destino().recebidas.isEmpty(), 30_000)).as("o evento chegou ao tratamento, que decide gravar sem responder").isTrue();
		assertThat(contarLinhas("SELECT count(*) FROM webhook_evento WHERE tenant_id = 2")).isEqualTo(1);
		destino().zerar();
		situacao(B, "encerrado");
		assertThat(ok(postarFora(inst("b"), "K-DE-NOVO"), true)).isTrue();
		nadaProcessado();
		situacao(B, "ativo");
		assertThat(ok(postarFora(inst("b"), "K-ATIVO"), true)).isTrue();
		assertThat(aguardar(() -> !destino().recebidas.isEmpty(), 30_000)).isTrue();
		assertThat(contarLinhas("SELECT count(*) FROM webhook_evento WHERE wa_msg_id = 'K-DE-NOVO'")).isZero();
	}
}
