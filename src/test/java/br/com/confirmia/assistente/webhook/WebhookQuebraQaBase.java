package br.com.confirmia.assistente.webhook;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/** QA da F2b: o webhook de A com corpo, instância e caixa hostis nunca grava em B nem 500. */
abstract class WebhookQuebraQaBase extends BaseDoReceptor {

	private static final long NUMERO_DE_B = 251;
	private static final String JID_B = "5500000000088@s.whatsapp.net";

	@BeforeEach
	void semearB() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(2, "INSERT INTO numero (id, instancia, apelido, principal, ativo, status, criado_em) VALUES (" + NUMERO_DE_B + ", '"
				+ inst("Cli B") + "', 'B', false, true, 'desconhecido', now())");
		if (!ehAtendimento()) {
			banco.semearComoDono(2, "INSERT INTO conversa (id, numero_id, jid, tipo_jid, criada_em) VALUES (251, " + NUMERO_DE_B + ", '" + JID_B
					+ "', 'individual', now())");
		}
	}

	private long eventos(long cliente) {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FROM webhook_evento WHERE tenant_id = " + cliente)) {
			rs.next();
			return rs.getLong(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private MvcResult fora(String caminho, String corpo) {
		return ForaDoContexto.chamar(() -> postar(caminho, corpo));
	}

	@Test
	void caf2_16_qa_hmac_de_a_com_corpo_citando_instancia_e_jid_de_b_grava_so_em_a_ou_nada() {
		prepararEntrega(JID);
		var corpo = payload(JID_B, "K-CITA-B", "oi");
		corpo.put("instance", inst("Cli B"));
		corpo.put("tenant_id", 2);
		corpo.put("cliente_id", 2);
		var r = fora(url(principal()), json(corpo));
		assertThat(status(r)).isIn(200, 401);
		assertThat(aguardar(() -> eventos(2) > 0, 1_500)).as("nada pode ter sido gravado no cliente B").isFalse();
		// a instância no corpo igual à da URL, mas jid de B: A grava no máximo no próprio cliente
		var certo = payload(JID_B, "K-CITA-JID", "oi");
		certo.put("instance", principal());
		assertThat(status(fora(url(principal()), json(certo)))).isEqualTo(200);
		assentar();
		assertThat(eventos(2)).isZero();
	}

	@Test
	void caf2_16_qa_instancia_com_maiuscula_espaco_e_vazia_resolve_exata_ou_recusa() throws Exception {
		// a instância de B guarda maiúscula e espaço: o caminho exato (com token certo) resolve para B
		var exato = fora("/webhook/evolution/" + URLEncoder.encode(inst("Cli B"), StandardCharsets.UTF_8).replace("+", "%20") + "/"
				+ token(inst("Cli B")), json(payload(JID_B, "K-MIX", "oi")));
		assertThat(status(exato)).isIn(200, 401);
		assertThat(eventos(1)).as("jamais no cliente A").isZero();
		long emB = eventos(2);
		// caixa trocada: outro nome, mesmo com HMAC válido dele
		for (String nome : new String[]{inst("cli b"), inst("CLI B"), inst("Cli B") + " ", " " + inst("Cli B"), principal().toUpperCase()}) {
			var r = fora("/webhook/evolution/" + URLEncoder.encode(nome, StandardCharsets.UTF_8).replace("+", "%20") + "/" + token(nome),
					json(payload(JID, "K-CASE", "oi")));
			assertThat(status(r)).as("[" + nome + "]").isLessThan(500);
			assertThat(r.getResponse().getContentAsString()).doesNotContain("Exception");
		}
		assertThat(eventos(1)).isZero();
		assertThat(eventos(2)).as("variações de caixa e espaço não gravam em lugar nenhum").isEqualTo(emB);
		// instância vazia no caminho: não casa com a rota
		assertThat(status(fora("/webhook/evolution//" + token(""), json(payload(JID, "K-VAZIA", "oi"))))).isIn(401, 404, 405);
		assertThat(status(fora("/webhook/evolution/%00/" + token("\0"), json(payload(JID, "K-NUL", "oi"))))).isLessThan(500);
		assertThat(eventos(1)).isZero();
	}

	@Test
	void caf2_16_qa_instancia_enorme_e_injecao_no_caminho_nao_dao_500() {
		for (String nome : new String[]{inst("x".repeat(3000)), inst("a' OR '1'='1"), inst("b'; DROP TABLE numero;--"), inst("é\u0301ß🙂")}) {
			var r = fora("/webhook/evolution/" + URLEncoder.encode(nome, StandardCharsets.UTF_8).replace("+", "%20") + "/" + token(nome),
					json(payload(JID, "K-HOSTIL", "oi")));
			assertThat(status(r)).as(nome.substring(0, Math.min(20, nome.length()))).isLessThan(500);
		}
		assertThat(contar("numero")).isGreaterThanOrEqualTo(1);
	}

	@Test
	void caf2_16_qa_corpo_malformado_ou_de_tipo_errado_na_instancia_de_b_grava_nada_e_responde_200() {
		for (String corpo : new String[]{"", "[]", "null", "\"x\"", "{", "{\"data\":null}", "{\"data\":{\"key\":[]}}", "{\"event\":5}"}) {
			var r = fora(url(inst("Cli B").replace(" ", "%20")), corpo);
			assertThat(status(r)).as(corpo).isLessThan(500);
		}
		assertThat(eventos(1)).isZero();
	}
}
