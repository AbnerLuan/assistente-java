package br.com.confirmia.assistente.isolamento;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

import br.com.confirmia.assistente.base.teste.ForaDoContexto;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;
import br.com.confirmia.assistente.base.teste.SementeDeTodasAsTabelas;
import br.com.confirmia.assistente.sessao.BaseDeSessao;

/**
 * CAF2.18, CAF2.19 e CAF2.20 (spec F2, F2b): a sessão fica no cliente do login e do token; login inexistente, token ausente ou inválido dão o 401
 * de sempre (nunca {@code SemClienteNoContexto}); a sessão {@code master} é a da instalação; nada do pedido (parâmetro, cabeçalho, corpo) escolhe o
 * cliente; as rotas de logs só respondem ao cliente da instalação. Cada pedido corre numa thread sem cliente, como na produção.
 */
class SessaoEntreClientesTest extends BaseDeSessao {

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
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + USUARIO_DE_B + ", 'logs', 'ver')",
				"INSERT INTO painel_permissao (usuario_id, funcao, nivel) VALUES (" + USUARIO_DE_B + ", 'agentes', 'editar')");
		// um usuário do cliente da instalação, com a função dos logs
		usuarioDoPython("ana.teste", Map.of("logs", "ver", "agentes", "editar"));
	}

	private MvcResult fora(String metodo, String url, String token, String jsonCru) {
		return ForaDoContexto.chamar(() -> enviar(metodo, url, token, jsonCru == null ? null : jsonCru.getBytes(java.nio.charset.StandardCharsets.UTF_8),
				jsonCru == null ? null : "application/json", null));
	}

	private String linhaDe(String sql) {
		try (Connection c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement(); var rs = s.executeQuery(sql)) {
			return rs.next() ? rs.getString(1) : null;
		}
		catch (SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	// --- CAF2.18 ---

	@Test
	void caf2_18_o_login_de_usuario_de_b_abre_a_sessao_no_cliente_b() {
		var login = ForaDoContexto.chamar(() -> entrar(LOGIN_DE_B, SENHA));
		assertThat(status(login)).isEqualTo(200);
		String token = tokenDe(login);
		assertThat(claims(token).get("sub").asString()).isEqualTo("u:" + USUARIO_DE_B);
		// a sessão está no cliente B: o /api/eu lê painel_usuario e painel_permissao de B (no cliente da instalação o usuário nem existiria)
		var eu = fora("GET", "/api/eu", token, null);
		assertThat(status(eu)).isEqualTo(200);
		assertThat(corpo(eu).get("id").asLong()).isEqualTo(USUARIO_DE_B);
		assertThat(corpo(eu).get("login").asString()).isEqualTo(LOGIN_DE_B);
		assertThat(corpo(eu).get("permissoes").get("agentes").asString()).isEqualTo("editar");
		// e o que ela vê é de B
		var agentes = fora("GET", "/api/agentes", token, null);
		assertThat(texto(agentes)).contains("ag-2-0").doesNotContain("ag-1-0");
		assertThat(linhaDe("SELECT ultimo_login_em IS NOT NULL FROM painel_usuario WHERE id = " + USUARIO_DE_B)).isEqualTo("t");
	}

	@Test
	void caf2_18_o_login_de_usuario_do_cliente_da_instalacao_continua_na_instalacao() {
		var login = ForaDoContexto.chamar(() -> entrar("ana.teste", SENHA));
		assertThat(status(login)).isEqualTo(200);
		var agentes = fora("GET", "/api/agentes", tokenDe(login), null);
		assertThat(texto(agentes)).contains("ag-1-0").doesNotContain("ag-2-0");
	}

	@Test
	void caf2_18_login_inexistente_da_o_mesmo_401_de_hoje_sem_tocar_em_tabela_de_negocio() {
		var inexistente = ForaDoContexto.chamar(() -> entrar("ninguem.aqui", SENHA));
		var senhaErrada = ForaDoContexto.chamar(() -> entrar(LOGIN_DE_B, "senha-errada-xx"));
		var senhaErradaDeA = ForaDoContexto.chamar(() -> entrar("ana.teste", "senha-errada-xx"));
		for (var r : List.of(inexistente, senhaErrada, senhaErradaDeA)) {
			assertThat(status(r)).isEqualTo(401);
			assertThat(detalhe(r)).isEqualTo(ERRO_LOGIN);
			assertThat(texto(r)).isEqualTo(texto(inexistente));
			assertThat(cabecalhos(r)).isEqualTo(cabecalhos(inexistente));
		}
	}

	@Test
	void caf2_18_token_ausente_ou_invalido_ou_de_usuario_que_nao_existe_da_o_401_de_hoje_sem_erro_de_contexto() {
		var ausente = fora("GET", "/api/eu", null, null);
		var lixo = fora("GET", "/api/eu", "isto.nao.e.um.token", null);
		var assinadoPorOutro = fora("GET", "/api/eu", assinar(CABECALHO, payload("\"u:" + USUARIO_DE_B + "\"", "1", expiraEm(java.time.Duration.ofHours(1))),
				"outro-segredo-sintetico-bem-diferente-e-longo"), null);
		var usuarioInexistente = fora("GET", "/api/eu", tokenDoUsuario(777), null);
		var vencido = fora("GET", "/api/eu", assinar(CABECALHO, payload("\"u:" + USUARIO_DE_B + "\"", "1", expiraEm(java.time.Duration.ofHours(-1))), SEGREDO),
				null);
		var versaoVelha = fora("GET", "/api/eu", tokenDoUsuario(USUARIO_DE_B, 99), null);
		for (var r : List.of(ausente, lixo, assinadoPorOutro, usuarioInexistente, vencido, versaoVelha)) {
			assertThat(status(r)).isEqualTo(401);
			assertThat(texto(r)).doesNotContain("SemCliente").doesNotContain("cliente");
		}
		// o mesmo corpo de hoje: o de token inválido, para token de usuário que não existe e para versão velha
		assertThat(texto(usuarioInexistente)).isEqualTo(texto(lixo));
		assertThat(texto(versaoVelha)).isEqualTo(texto(lixo));
		// e também em escrita e em rota sem sessão do painel (nada dá 500)
		assertThat(status(fora("POST", "/api/agentes", null, "{\"nome\":\"x\",\"system_prompt\":\"p\"}"))).isEqualTo(401);
		assertThat(status(fora("POST", "/api/agentes", tokenDoUsuario(777), "{\"nome\":\"x\",\"system_prompt\":\"p\"}"))).isEqualTo(401);
		assertThat(linhaDe("SELECT count(*) FROM agente WHERE nome = 'x'")).isEqualTo("0");
	}

	@Test
	void caf2_18_a_sessao_master_fica_no_cliente_da_instalacao() {
		var lista = fora("GET", "/api/agentes", tokenDoDono(), null);
		assertThat(status(lista)).isEqualTo(200);
		assertThat(texto(lista)).contains("ag-1-0").doesNotContain("ag-2-0");
		var login = ForaDoContexto.chamar(() -> entrarComoDono(adminPassword));
		assertThat(status(login)).isEqualTo(200);
		assertThat(texto(fora("GET", "/api/agentes", tokenDe(login), null))).contains("ag-1-0").doesNotContain("ag-2-0");
	}

	@Test
	void caf2_18_um_token_de_outro_cliente_no_cabecalho_nao_atrapalha_o_login_nem_o_cliente_do_login_vale() {
		// quem entra como usuário da instalação mandando, por engano, o token de um usuário de B: a rota sem sessão resolve o próprio cliente
		String tokenDeB = tokenDoUsuario(USUARIO_DE_B);
		var login = ForaDoContexto.chamar(() -> enviar("POST", "/api/auth/login", tokenDeB,
				paraJson(mapa("usuario", "ana.teste", "senha", SENHA)).getBytes(java.nio.charset.StandardCharsets.UTF_8), "application/json", null));
		assertThat(status(login)).isEqualTo(200);
		var eu = fora("GET", "/api/eu", tokenDe(login), null);
		assertThat(corpo(eu).get("login").asString()).isEqualTo("ana.teste");
	}

	// --- CAF2.19 ---

	@Test
	void caf2_19_nada_do_pedido_escolhe_o_cliente_parametro_cabecalho_e_corpo_valem_zero() {
		String tokenDeB = tokenDoUsuario(USUARIO_DE_B);
		for (long falso : new long[]{1, 2, 0, -1}) {
			var lista = ForaDoContexto.chamar(() -> chamar(MockMvcRequestBuilders.get("/api/agentes").param("tenant_id", String.valueOf(falso))
					.param("cliente_id", String.valueOf(falso)).param("tenant", "1").header("X-Tenant", falso).header("X-Tenant-Id", falso)
					.header("X-Cliente-Id", falso).header("Tenant", falso).header("Authorization", "Bearer " + tokenDeB)));
			assertThat(status(lista)).isEqualTo(200);
			assertThat(texto(lista)).as("tenant " + falso).contains("ag-2-0").doesNotContain("ag-1-0");
		}
		// escrita com os campos de cliente no corpo: o agente nasce em B, e o campo desconhecido não é gravado em lugar nenhum
		var criado = fora("POST", "/api/agentes", tokenDeB,
				"{\"nome\":\"novo-de-b\",\"system_prompt\":\"p\",\"tenant_id\":1,\"cliente_id\":1,\"X-Tenant\":1}");
		assertThat(status(criado)).isIn(200, 201);
		assertThat(linhaDe("SELECT tenant_id FROM agente WHERE nome = 'novo-de-b'")).isEqualTo("2");
		// a sessão do cliente da instalação, com os mesmos enfeites apontando para B, continua vendo só o dela
		var doDono = ForaDoContexto.chamar(() -> chamar(MockMvcRequestBuilders.get("/api/agentes").param("tenant_id", "2").header("X-Tenant", 2)
				.header("Authorization", "Bearer " + tokenDoDono())));
		assertThat(texto(doDono)).contains("ag-1-0").doesNotContain("ag-2-0").doesNotContain("novo-de-b");
	}

	// --- CAF2.20 ---

	@Test
	void caf2_20_as_rotas_de_logs_so_respondem_ao_cliente_da_instalacao() {
		semear(momento(0), "ERROR", "assistente", "registro de teste dos logs", null);
		String tokenDeB = tokenDoUsuario(USUARIO_DE_B);
		String semLogs = tokenDoUsuario(criarUsuario("sem.logs", Map.of("agentes", "ver"), 1, 1, 0));
		for (String rota : List.of("/api/logs", "/api/logs/origens")) {
			var deB = fora("GET", rota, tokenDeB, null);
			assertThat(status(deB)).as(rota).isEqualTo(403);
			assertThat(detalhe(deB)).as(rota).isEqualTo("logs");
			assertThat(texto(deB)).doesNotContain("registro de teste");
			// a mesma resposta de quem não tem a função: o usuário da instalação sem a permissão dos logs
			var semPermissao = fora("GET", rota, semLogs, null);
			assertThat(texto(deB)).as(rota).isEqualTo(texto(semPermissao));
			// o cliente da instalação, com a função, e o dono continuam vendo
			var daInstalacao = fora("GET", rota, tokenDoUsuario(idDe("ana.teste")), null);
			assertThat(status(daInstalacao)).as(rota).isEqualTo(200);
			assertThat(status(fora("GET", rota, tokenDoDono(), null))).as(rota).isEqualTo(200);
		}
		assertThat(texto(fora("GET", "/api/logs", tokenDoUsuario(idDe("ana.teste")), null))).contains("registro de teste");
	}

	private long idDe(String login) {
		return jdbc.sql("SELECT id FROM painel_usuario WHERE login = ?").param(login).query(Long.class).single();
	}
}
