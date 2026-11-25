package br.com.confirmia.assistente.isolamento;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.function.Supplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.webhook.BaseDoReceptor;

/**
 * CAF2.16 (spec F2, F2b): o webhook da instância de B grava no cliente B, nada de A muda, e a resposta é a de sempre; o de A grava em A; a instância
 * que ninguém tem não grava nada. O pedido chega a uma thread sem cliente (o webhook não tem sessão: o cliente vem da instância do caminho,
 * depois do token HMAC). Evolution e canal falsos, sem rede.
 */
abstract class WebhookEntreClientesBase extends BaseDoReceptor {

	private static final long B = 2;
	private static final long NUMERO_DE_B = 201;
	private static final String JID_DE_B = "5500000000099@s.whatsapp.net";

	@BeforeEach
	void semearB() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(B, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(B,
				"INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (" + NUMERO_DE_B + ", '" + inst("b")
						+ "', 'B', false, true, 'desconhecido', now())");
		if (!ehAtendimento()) {
			banco.semearComoDono(B,
					"INSERT INTO conversa (id, numero_id, jid, tipo_jid, criada_em) VALUES (201, " + NUMERO_DE_B + ", '" + JID + "', 'individual', now())");
			banco.semearComoDono(B, "INSERT INTO conversa (id, numero_id, jid, tipo_jid, criada_em) VALUES (202, " + NUMERO_DE_B + ", '" + JID_DE_B
					+ "', 'individual', now())");
			prepararEntrega(JID);
		}
	}

	private MvcResult postarFora(String instancia, String waMsgId, String jid) {
		return ForaDoContexto.chamar(() -> postarMensagem(instancia, payload(jid, waMsgId, "oi")));
	}

	private long contagemDoEvento(String waMsgId, long cliente) {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection();
				var s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FROM webhook_evento WHERE wa_msg_id = '" + waMsgId + "' AND tenant_id = " + cliente)) {
			rs.next();
			return rs.getLong(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private long totalDeEventos() {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection();
				var s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FROM webhook_evento")) {
			rs.next();
			return rs.getLong(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	@Test
	void caf2_16_a_mensagem_da_instancia_de_b_e_gravada_no_cliente_b_e_nada_de_a_muda() {
		var r = postarFora(inst("b"), "K-DE-B", JID);
		assertThat(ok(r, true)).as("200 {\"ok\": true}").isTrue();
		assertThat(aguardar(() -> !destino().recebidas.isEmpty(), 30_000)).as("a mensagem chegou ao destino").isTrue();
		assertThat(destino().recebidas.getFirst().numeroId()).as("o número de B, não o de A").isEqualTo(NUMERO_DE_B);
		assertThat(contagemDoEvento("K-DE-B", 2)).isEqualTo(1);
		assertThat(contagemDoEvento("K-DE-B", 1)).isZero();
		assertThat(totalDeEventos()).as("nenhuma outra linha em lugar nenhum").isEqualTo(1);
	}

	@Test
	void caf2_16_a_mensagem_da_instancia_de_a_e_gravada_no_cliente_a_e_nada_de_b_muda() {
		var r = postarFora(principal(), "K-DE-A", JID);
		assertThat(ok(r, true)).isTrue();
		assertThat(aguardar(() -> !destino().recebidas.isEmpty(), 30_000)).isTrue();
		assertThat(destino().recebidas.getFirst().numeroId()).isEqualTo(numeroId);
		assertThat(contagemDoEvento("K-DE-A", 1)).isEqualTo(1);
		assertThat(contagemDoEvento("K-DE-A", 2)).isZero();
		assertThat(totalDeEventos()).isEqualTo(1);
	}

	@Test
	void caf2_16_instancia_que_nenhum_cliente_tem_da_a_recusa_de_hoje_e_nao_grava_nada() {
		// o token HMAC é de quem conhece o segredo; sem número em cliente nenhum é a mesma recusa de sempre (CA03.1), sem detalhe
		for (String instancia : List.of(inst("fantasma"), inst("b") + "x", inst("b") + "/")) {
			var r = ForaDoContexto
					.chamar(() -> postar("/webhook/evolution/" + instancia.replace("/", "%2F") + "/" + token(instancia), json(payload(JID, "K-X", "oi"))));
			assertThat(ok(r, false)).as(instancia).isTrue();
		}
		nadaProcessado();
		assertThat(totalDeEventos()).isZero();
	}

	@Test
	void caf2_16_token_de_uma_instancia_na_url_de_outra_e_recusado_sem_gravar() {
		var r = ForaDoContexto.chamar(() -> postar("/webhook/evolution/" + inst("b") + "/" + token(principal()), json(payload(JID, "K-CRUZADO", "oi"))));
		assertThat(ok(r, false)).isTrue();
		nadaProcessado();
		assertThat(totalDeEventos()).isZero();
	}

	@Test
	void caf2_16_um_authorization_de_usuario_de_outro_cliente_no_webhook_nao_muda_o_cliente_da_instancia() {
		// o webhook não usa sessão do painel: o que vale é a instância. Um Authorization de usuário de B numa chamada à instância de A grava em A
		String tokenDeB = tokenDoUsuario(criarUsuarioDeB());
		var r = ForaDoContexto.chamar(() -> chamar(MockMvcRequestBuilders.post(url(principal())).header("Authorization", "Bearer " + tokenDeB)
				.contentType("application/json").content(json(payload(JID, "K-COM-TOKEN", "oi")))));
		assertThat(ok(r, true)).isTrue();
		assertThat(aguardar(() -> !destino().recebidas.isEmpty(), 30_000)).isTrue();
		assertThat(contagemDoEvento("K-COM-TOKEN", 1)).isEqualTo(1);
		assertThat(contagemDoEvento("K-COM-TOKEN", 2)).isZero();
	}

	@Test
	void caf2_16_a_mesma_conversa_chegando_nos_dois_clientes_ao_mesmo_tempo_grava_cada_uma_no_seu() throws Exception {
		List<Supplier<MvcResult>> tarefas = List.of(() -> postarFora(principal(), "K-PAR", JID), () -> postarFora(inst("b"), "K-PAR", JID),
				() -> postarFora(principal(), "K-PAR-2", JID), () -> postarFora(inst("b"), "K-PAR-2", JID));
		for (var r : emParalelo(tarefas)) {
			assertThat(ok(r, true)).isTrue();
		}
		assertThat(aguardar(() -> destino().recebidas.size() == 4, 30_000)).as("as quatro chegaram").isTrue();
		assertThat(contagemDoEvento("K-PAR", 1)).isEqualTo(1);
		assertThat(contagemDoEvento("K-PAR", 2)).isEqualTo(1);
		assertThat(contagemDoEvento("K-PAR-2", 1)).isEqualTo(1);
		assertThat(contagemDoEvento("K-PAR-2", 2)).isEqualTo(1);
		assertThat(destino().recebidas.stream().filter(m -> m.numeroId() == NUMERO_DE_B).count()).isEqualTo(2);
		assertThat(destino().recebidas.stream().filter(m -> m.numeroId() == numeroId).count()).isEqualTo(2);
	}

	private long criarUsuarioDeB() {
		PostgresDeTeste.compartilhado().semearComoDono(B, "INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) "
				+ "VALUES (290, 'bia.webhook', 'Bia', 'x', false, now(), now())");
		return 290;
	}
}
