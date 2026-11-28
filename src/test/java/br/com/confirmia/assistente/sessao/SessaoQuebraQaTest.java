package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.SementeDeTodasAsTabelas;

/**
 * QA da F2b: tenta quebrar a resolução do cliente pelo token, pelo login e pelo passe. Cada pedido corre numa thread sem cliente.
 */
class SessaoQuebraQaTest extends BaseDeSessao {

	private static final long USUARIO_DE_B = 290;
	private static final String LOGIN_DE_B = "bia.b";

	@BeforeEach
	void semearAEB() {
		var banco = PostgresDeTeste.compartilhado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'B')");
		banco.semearComoDono(1, SementeDeTodasAsTabelas.doCliente(1));
		banco.semearComoDono(2, SementeDeTodasAsTabelas.doCliente(2));
		banco.semearComoDono(2,
				"INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (" + USUARIO_DE_B + ", '"
						+ LOGIN_DE_B + "', 'Bia', '" + HASH_PY + "', false, now(), now())",
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + USUARIO_DE_B + ", 'agentes', 'editar')");
		usuarioDoPython("ana.teste", Map.of("agentes", "editar", "logs", "ver"));
	}

	private MvcResult fora(String metodo, String url, String token) {
		return ForaDoContexto.chamar(() -> enviar(metodo, url, token, null, null, null));
	}

	private String escalar(String sql) {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			rs.next();
			return rs.getString(1);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private void comoDono(String sql) {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement()) {
			s.execute(sql);
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	private long idDe(String login) {
		return jdbc.sql("SELECT id FROM painel_usuario WHERE login = ?").param(login).query(Long.class).single();
	}

	@Test
	void caf2_15_qa_sub_alterado_sem_assinatura_valida_nao_vira_usuario_de_outro_cliente() {
		String valido = tokenDoUsuario(USUARIO_DE_B);
		String[] partes = valido.split("\\.");
		var b64 = java.util.Base64.getUrlEncoder().withoutPadding();
		String subDeA = b64.encodeToString(payload("\"u:" + idDe("ana.teste") + "\"", "1", expiraEm(Duration.ofHours(1))).getBytes());
		// cabeçalho e assinatura de B, payload de A
		var adulterado = fora("GET", "/api/agentes", partes[0] + "." + subDeA + "." + partes[2]);
		assertThat(status(adulterado)).isEqualTo(401);
		assertThat(texto(adulterado)).doesNotContain("ag-1-0").doesNotContain("ag-2-0");
		// sem assinatura, e alg none
		assertThat(status(fora("GET", "/api/agentes", partes[0] + "." + subDeA + "."))).isEqualTo(401);
		String none = b64.encodeToString("{\"alg\":\"none\"}".getBytes()) + "." + subDeA + ".";
		assertThat(status(fora("GET", "/api/agentes", none))).isEqualTo(401);
	}

	@Test
	void caf2_15_qa_sub_malformado_negativo_enorme_ou_nao_numerico_da_401_sem_500() {
		for (String sub : List.of("\"u:abc\"", "\"u:-1\"", "\"u:0\"", "\"u:01\"", "\"u: 2\"", "\"u:99999999999999999999999\"", "\"u:9223372036854775807\"",
				"\"u:1.5\"", "\"u:\"", "\"u:" + USUARIO_DE_B + "x\"", "\"U:" + USUARIO_DE_B + "\"", "\"u:" + USUARIO_DE_B + "\\n\"", "\"ADMIN\"", "\"admin \"",
				"12", "null", "[\"u:" + USUARIO_DE_B + "\"]", "{\"a\":1}", "true", "\"u:\\u0660\"")) {
			String token = assinar(CABECALHO, payload(sub, "1", expiraEm(Duration.ofHours(1))), SEGREDO);
			var r = fora("GET", "/api/eu", token);
			assertThat(status(r)).as(sub).isEqualTo(401);
		}
		// v ausente, booleano, texto, enorme
		for (String v : List.of("true", "\"1\"", "1.0", "99999999999999999999999", "null", "[1]")) {
			String token = assinar(CABECALHO, payload("\"u:" + USUARIO_DE_B + "\"", v, expiraEm(Duration.ofHours(1))), SEGREDO);
			assertThat(status(fora("GET", "/api/eu", token))).as("v=" + v).isEqualTo(401);
		}
		assertThat(status(fora("GET", "/api/eu", assinar(CABECALHO, payload("\"u:" + USUARIO_DE_B + "\"", null, expiraEm(Duration.ofHours(1))), SEGREDO))))
				.isEqualTo(401);
	}

	@Test
	void caf2_15_qa_usuario_de_b_desativado_apagado_ou_com_versao_velha_nao_entra() {
		String token = tokenDoUsuario(USUARIO_DE_B);
		assertThat(status(fora("GET", "/api/eu", token))).isEqualTo(200);
		comoDono("UPDATE painel_usuario SET ativo = false WHERE id = " + USUARIO_DE_B);
		var inativo = fora("GET", "/api/eu", token);
		assertThat(status(inativo)).isEqualTo(401);
		assertThat(status(fora("GET", "/api/agentes", token))).isEqualTo(401);
		comoDono("UPDATE painel_usuario SET ativo = true, versao_sessao = 5 WHERE id = " + USUARIO_DE_B);
		assertThat(status(fora("GET", "/api/eu", token))).isEqualTo(401);
		assertThat(status(fora("GET", "/api/eu", tokenDoUsuario(USUARIO_DE_B, 5)))).isEqualTo(200);
		comoDono("DELETE FROM painel_permissao WHERE usuario_id = " + USUARIO_DE_B);
		comoDono("DELETE FROM painel_usuario WHERE id = " + USUARIO_DE_B);
		assertThat(status(fora("GET", "/api/eu", tokenDoUsuario(USUARIO_DE_B, 5)))).isEqualTo(401);
	}

	@Test
	void caf2_15_qa_dois_cabecalhos_authorization_nunca_misturam_clientes() {
		String deB = tokenDoUsuario(USUARIO_DE_B);
		String dono = tokenDoDono();
		for (String[] par : new String[][]{{deB, dono}, {dono, deB}}) {
			var r = ForaDoContexto.chamar(() -> chamar(MockMvcRequestBuilders.get("/api/agentes").header("Authorization", "Bearer " + par[0])
					.header("Authorization", "Bearer " + par[1])));
			int s = status(r);
			String corpo = texto(r);
			// o que valer, vale inteiro: ou só B, ou só A, ou 401; nunca os dois nem 500
			assertThat(s).isIn(200, 401);
			if (s == 200) {
				boolean soB = corpo.contains("ag-2-0") && !corpo.contains("ag-1-0");
				boolean soA = corpo.contains("ag-1-0") && !corpo.contains("ag-2-0");
				assertThat(soA || soB).as(corpo).isTrue();
			}
		}
		// um cabeçalho com dois tokens numa linha só
		var junto = ForaDoContexto
				.chamar(() -> chamar(MockMvcRequestBuilders.get("/api/agentes").header("Authorization", "Bearer " + deB + ", Bearer " + dono)));
		assertThat(status(junto)).isEqualTo(401);
	}

	@Test
	void caf2_18_qa_token_de_b_no_cabecalho_do_passe_e_do_login_do_dono_nao_prende_o_cliente_de_b() {
		String deB = tokenDoUsuario(USUARIO_DE_B);
		var login = ForaDoContexto.chamar(() -> enviar("POST", "/api/auth/login", deB, paraJson(mapa("usuario", "dono", "senha", adminPassword)).getBytes(),
				"application/json", null));
		assertThat(status(login)).isEqualTo(200);
		var lista = fora("GET", "/api/agentes", tokenDe(login));
		assertThat(texto(lista)).contains("ag-1-0").doesNotContain("ag-2-0");
		// passe com token de B: qualquer que seja a resposta, nunca 500
		var passe = ForaDoContexto.chamar(() -> enviar("POST", "/api/auth/passe/trocar", deB, "{\"passe\":\"x\"}".getBytes(), "application/json", null));
		assertThat(status(passe)).isLessThan(500);
	}

	@Test
	void caf2_18_qa_login_unico_no_banco_o_mesmo_login_nao_existe_em_dois_clientes() {
		// a chave do login é global (ChavesGlobais): um segundo cliente não pode ter o login de A, senão a resolução seria ambígua
		org.junit.jupiter.api.Assertions.assertThrows(IllegalStateException.class, () -> PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO painel_usuario (id, login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES (291, 'ana.teste', 'Clone', '"
						+ HASH_PY + "', false, now(), now())"));
		// e com outra caixa ou espaços o login normalizado não casa com ninguém
		for (String login : List.of("ANA.TESTE", " ana.teste", "ana.teste ", "Ana.Teste")) {
			var r = ForaDoContexto.chamar(() -> entrar(login, SENHA));
			assertThat(status(r)).as(login).isIn(200, 401);
		}
		// login enorme e com NUL
		assertThat(status(ForaDoContexto.chamar(() -> entrar("x".repeat(100_000), SENHA)))).isLessThan(500);
		assertThat(status(ForaDoContexto.chamar(() -> entrar("ana.teste\u0000", SENHA)))).isLessThan(500);
		assertThat(status(ForaDoContexto.chamar(() -> entrar("ana.teste' OR '1'='1", SENHA)))).isEqualTo(401);
		assertThat(status(ForaDoContexto.chamar(() -> entrar("\u202eana.teste", SENHA)))).isLessThan(500);
	}

	@Test
	void caf2_20_qa_b_nao_chega_aos_logs_por_cabecalho_parametro_nem_pelo_nivel_da_funcao() {
		semear(momento(0), "ERROR", "assistente", "registro-secreto-da-operacao", null);
		PostgresDeTeste.compartilhado().semearComoDono(2,
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + USUARIO_DE_B + ", 'logs', 'editar')");
		String deB = tokenDoUsuario(USUARIO_DE_B);
		for (String rota : List.of("/api/logs", "/api/logs?limite=1000&origem=assistente&q=registro", "/api/logs/origens", "/api/logs/")) {
			var r = ForaDoContexto.chamar(() -> chamar(MockMvcRequestBuilders.get(rota).header("Authorization", "Bearer " + deB)
					.header("X-Tenant", "1").param("tenant_id", "1")));
			assertThat(texto(r)).as(rota).doesNotContain("registro-secreto");
			assertThat(status(r)).as(rota).isIn(403, 404, 307);
		}
		// o dono do cliente da instalação continua lendo
		assertThat(texto(fora("GET", "/api/logs", tokenDoDono()))).contains("registro-secreto");
		assertThat(escalar("SELECT count(*) FROM painel_permissao WHERE usuario_id = " + USUARIO_DE_B + " AND funcao = 'logs'")).isEqualTo("1");
	}
}
