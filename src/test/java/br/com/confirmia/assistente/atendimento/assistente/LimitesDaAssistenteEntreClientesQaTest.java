package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * QA da F3b, CAF3.18 com dois clientes de verdade pelo HTTP: o usuário do painel de B (cliente 2, resolvido pelo token) com o custo do mês de B estourado
 * recebe o 429 sem chamar a IA, enquanto a assistente técnica de A (cliente da instalação, sem limite e com consumo enorme) responde.
 */
@Timeout(120)
class LimitesDaAssistenteEntreClientesQaTest extends BaseDaAssistente {

	/** O usuário do cliente B: a assistente técnica é função técnica (spec P, D5) e nunca vale para ele. */
	private String tokenDeB;
	/** A sessão de acesso da equipe a B (modo editar): quem usa a assistente técnica de B. */
	private String acessoDaEquipeEmB;

	private long doBanco(String sql) {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getLong(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	@BeforeEach
	void semearB() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(2,
				"INSERT INTO painel_usuario (login, nome, senha_hash, ativo, versao_sessao, trocar_senha, criado_em, atualizado_em) VALUES ('usuario-b', 'B', 'x', "
						+ "true, 1, false, '2026-10-01T00:00:00', '2026-10-01T00:00:00')");
		long id = doBanco("SELECT id FROM painel_usuario WHERE login = 'usuario-b'");
		banco.semearComoDono(2, "INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + id + ", 'atendimento_assistente', 'ver')");
		tokenDeB = tokenDoUsuario(id);
		String membro = assinar(CABECALHO,
				"{\"sub\":\"e:1\",\"v\":1,\"iat\":" + relogio.instant().getEpochSecond() + ",\"exp\":" + expiraEm(java.time.Duration.ofHours(1)) + "}",
				SEGREDO);
		var aberto = semCliente(() -> mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/equipe/clientes/2/acesso")
				.header("Authorization", "Bearer " + membro).contentType("application/json")
				.content("{\"modo\":\"editar\",\"motivo\":\"assistente tecnica\"}".getBytes(java.nio.charset.StandardCharsets.UTF_8))).andReturn());
		assertThat(status(aberto)).isEqualTo(201);
		acessoDaEquipeEmB = corpo(aberto).get("token").asString();
	}

	private <T> T semCliente(java.util.concurrent.Callable<T> acao) {
		return br.com.confirmia.assistente.base.teste.ForaDoContexto.chamar(() -> {
			try {
				return acao.call();
			}
			catch (RuntimeException e) {
				throw e;
			}
			catch (Exception e) {
				throw new IllegalStateException(e);
			}
		});
	}

	private void usoDeA(double custo) {
		jdbc.sql("INSERT INTO uso (jid, modelo, tipo, custo_usd, criado_em) VALUES ('j', 'm', 'atendimento_resposta', ?, ?)")
				.params(custo, agoraMenos(60, false)).update();
	}

	private void usoEmLimiteDeB(String limite, double custo) {
		PostgresDeTeste.compartilhado().semearComoDono(2, "INSERT INTO limite_do_cliente (tenant_id, custo_ia_mes_usd) VALUES (2, " + limite + ")",
				"INSERT INTO uso (jid, modelo, tipo, custo_usd, criado_em) VALUES ('j', 'm', 'atendimento_resposta', " + custo + ", '"
						+ agoraMenos(60, false) + "')");
	}

	@Test
	void caf3_18_qa_o_usuario_de_cliente_de_b_recebe_403_na_assistente_tecnica() {
		var deB = semCliente(() -> perguntarComo(tokenDeB, "oi"));
		assertThat(deB.status()).isEqualTo(403);
		assertThat(chamadas()).as("a IA não foi chamada").isEmpty();
	}

	@Test
	void caf3_18_qa_b_estourado_recebe_429_pelo_http_e_a_de_a_responde() {
		usoEmLimiteDeB("10", 10);
		usoDeA(5000);
		var deB = semCliente(() -> perguntarComo(acessoDaEquipeEmB, "oi"));
		assertThat(deB.status()).isEqualTo(429);
		assertThat(deB.corpo()).isEqualTo("{\"detail\":\"" + TEXTO_LIMITE + "\"}");
		assertThat(chamadas()).as("a IA não foi chamada para B").isEmpty();
		ok(perguntar("oi"));
		assertThat(chamadas()).as("só a pergunta de A chegou à IA").hasSize(1);
		assertThat(doBanco("SELECT count(*) FROM aviso_de_limite WHERE tenant_id = 1")).isZero();
		assertThat(doBanco("SELECT count(*) FROM aviso_de_limite WHERE tenant_id = 2 AND tipo = 'custo_ia_mes' AND limiar = 100")).isEqualTo(1);
	}

	@Test
	void caf3_18_qa_b_abaixo_do_limite_responde_mesmo_com_a_estourada_em_uso_alto() {
		usoEmLimiteDeB("10", 3);
		usoDeA(5000);
		ok(semCliente(() -> perguntarComo(acessoDaEquipeEmB, "oi")));
		assertThat(chamadas()).hasSize(1);
	}

	@Test
	void caf3_18_qa_o_429_de_b_repetido_grava_um_aviso_so() {
		usoEmLimiteDeB("10", 10);
		for (int i = 0; i < 3; i++) {
			final int n = i;
			assertThat(semCliente(() -> perguntarComo(acessoDaEquipeEmB, "oi " + n)).status()).isEqualTo(429);
		}
		assertThat(doBanco("SELECT count(*) FROM aviso_de_limite WHERE tenant_id = 2 AND limiar = 100")).isEqualTo(1);
	}
}
