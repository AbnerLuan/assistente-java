package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mockingDetails;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import br.com.confirmia.assistente.base.equipe.RepositorioDaEquipe;
import br.com.confirmia.assistente.base.seguranca.CatalogoDePermissoes;
import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * QA da F4a: o usuário de um cliente (B) nunca alcança a camada da equipe. Os pedidos de B rodam numa thread limpa (como na produção, onde o filtro roda sem
 * contexto; a thread do teste já traz o cliente 1 ligado). O alvo é o desvio 1: {@code naCamadaDaEquipe} aceita o cliente provisório do pedido, então nenhuma rota que B
 * alcança pode chegar ao repositório da equipe (a não ser o login, que é de todos).
 */
class ClienteContraACamadaQaTest extends BaseDaEquipe {

	@MockitoSpyBean
	RepositorioDaEquipe equipe;
	@Autowired
	RequestMappingHandlerMapping mapeamento;

	private long usuarioB;
	private String tokenB;

	@BeforeEach
	void semearB() {
		var banco = PostgresDeTeste.compartilhado();
		var permissoes = new ArrayList<String>();
		CatalogoDePermissoes.FUNCOES.keySet()
				.forEach(f -> permissoes.add("INSERT INTO painel_permissao (usuario_id, funcao, nivel, tenant_id) SELECT id, '" + f
						+ "', 'editar', 2 FROM painel_usuario WHERE login = 'b.admin'"));
		var comandos = new ArrayList<String>();
		comandos.add("INSERT INTO cliente (id, nome) VALUES (2, 'Cliente B do QA')");
		comandos.add(
				"INSERT INTO painel_usuario (login, nome, senha_hash, trocar_senha, criado_em, atualizado_em, tenant_id) VALUES ('b.admin', 'B', '" + HASH_PY
						+ "', false, now(), now(), 2)");
		comandos.addAll(permissoes);
		banco.semearComoDono(2, comandos.toArray(String[]::new));
		usuarioB = idDoUsuarioB();
		tokenB = tokenDoUsuarioComIat(usuarioB, 1);
	}

	@AfterEach
	void limparB() {
		// o TRUNCATE do próximo teste leva o cliente B embora; aqui só garante que o spy não guarde nada
		org.mockito.Mockito.clearInvocations(equipe);
	}

	private long idDoUsuarioB() {
		try (var c = PostgresDeTeste.compartilhado().comoSuperusuario().getConnection(); var s = c.createStatement();
				var rs = s.executeQuery("SELECT id FROM painel_usuario WHERE login = 'b.admin'")) {
			rs.next();
			return rs.getLong(1);
		}
		catch (java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	/** Roda na thread limpa, sem o cliente 1 do teste: o filtro liga o cliente do token, como na produção. */
	private <T> T semContexto(Callable<T> chamada) {
		var pool = Executors.newSingleThreadExecutor();
		try {
			return pool.submit(chamada).get();
		}
		catch (Exception erro) {
			throw new IllegalStateException(erro);
		}
		finally {
			pool.shutdownNow();
		}
	}

	private MvcResult comoB(String metodo, String url, String token, String corpoJson) {
		return semContexto(() -> {
			var b = MockMvcRequestBuilders.request(org.springframework.http.HttpMethod.valueOf(metodo), url);
			if (token != null) {
				b.header("Authorization", "Bearer " + token);
			}
			if (corpoJson != null) {
				b.contentType("application/json").content(corpoJson.getBytes(StandardCharsets.UTF_8));
			}
			return mvc.perform(b).andReturn();
		});
	}

	private void semInteracaoComAEquipe(String quando) {
		assertThat(mockingDetails(equipe).getInvocations()).as("B nunca chega ao repositório da equipe: %s", quando).isEmpty();
	}

	@Test
	void caf4_17_o_usuario_b_com_todas_as_funcoes_e_dono_de_si_mesmo_e_nao_da_equipe() {
		var eu = comoB("GET", "/api/eu", tokenB, null);
		assertThat(status(eu)).isEqualTo(200);
		assertThat(corpo(eu).get("tipo").asString()).isEqualTo("usuario");
		assertThat(corpo(eu).get("login").asString()).isEqualTo("b.admin");
		semInteracaoComAEquipe("/api/eu");
	}

	@Test
	void caf4_17_todas_as_rotas_get_do_painel_com_o_token_de_b_nunca_tocam_a_camada_nem_devolvem_membro() {
		List<String> urls = mapeamento.getHandlerMethods().keySet().stream()
				.filter(i -> i.getMethodsCondition().getMethods().contains(org.springframework.web.bind.annotation.RequestMethod.GET))
				.flatMap(i -> i.getPatternValues().stream()).filter(p -> p.startsWith("/api/") && !p.contains("{") && !p.contains("*"))
				.distinct().sorted().collect(Collectors.toList());
		assertThat(urls).isNotEmpty();
		var vazamentos = new ArrayList<String>();
		int ok = 0;
		for (String url : urls) {
			var r = comoB("GET", url, tokenB, null);
			String corpo = texto(r);
			assertThat(status(r)).as(url).isNotEqualTo(500);
			if (status(r) == 200) {
				ok++;
			}
			if (corpo.contains("scrypt$") || corpo.contains("equipe:") || corpo.contains("\"dono\"") || corpo.contains("Administrador")) {
				vazamentos.add(url + " -> " + status(r));
			}
		}
		assertThat(ok).as("o varrido precisa alcançar rotas de verdade (200), não só 403").isGreaterThanOrEqualTo(3);
		assertThat(vazamentos).as("rotas que mostram a camada da equipe a B").isEmpty();
		semInteracaoComAEquipe("GET de todas as rotas");
	}

	@Test
	void caf4_17_as_rotas_de_sessao_de_b_nao_abrem_a_camada() {
		var renovar = comoB("POST", "/api/auth/renovar", tokenB, null);
		assertThat(status(renovar)).as(texto(renovar)).isEqualTo(200);
		assertThat(status(comoB("POST", "/api/auth/passe", tokenB, null))).isIn(403, 404);
		assertThat(status(comoB("POST", "/api/auth/senha", tokenB, "{\"senha_atual\": \"errada-total\", \"senha_nova\": \"Outra-Senha-Boa-2026\"}")))
				.isIn(401, 422);
		assertThat(status(comoB("GET", "/api/usuarios", tokenB, null))).isEqualTo(403);
		assertThat(status(comoB("POST", "/api/usuarios", tokenB, "{\"login\": \"dono\", \"nome\": \"x\", \"permissoes\": {}}"))).isEqualTo(403);
		semInteracaoComAEquipe("renovar, passe, senha, usuarios");
	}

	@Test
	void caf4_17_b_com_token_de_membro_forjado_ou_com_o_sub_do_dono_nao_entra() {
		// o id do usuário de B nunca vira o do membro: e:<id de B> não existe e e:1 sem assinatura da instalação não passa
		assertThat(status(comoB("GET", "/api/eu", tokenDaEquipe(usuarioB + 500, 1), null))).isEqualTo(401);
		String forjado = tokenB.substring(0, tokenB.lastIndexOf('.') + 1);
		assertThat(status(comoB("GET", "/api/eu", forjado, null))).isEqualTo(401);
		assertThat(status(comoB("GET", "/api/usuarios", forjado, null))).isEqualTo(401);
	}

	// --- login com o Authorization de B no cabeçalho (desvio 1) ---

	@Test
	void caf4_17_login_do_dono_com_o_authorization_de_b_no_cabecalho_da_o_mesmo_resultado_de_sempre_e_nao_500() {
		var certa = comoB("POST", "/api/auth/login", tokenB, "{\"usuario\": \"dono\", \"senha\": \"" + adminPassword + "\"}");
		assertThat(status(certa)).isEqualTo(200);
		assertThat(claims(tokenDe(certa)).get("sub").asString()).isEqualTo("e:1");
		var errada = comoB("POST", "/api/auth/login", tokenB, "{\"usuario\": \"dono\", \"senha\": \"errada\"}");
		assertThat(status(errada)).isEqualTo(401);
		assertThat(detalhe(errada)).isEqualTo(ERRO_LOGIN);
		var usuario = comoB("POST", "/api/auth/login", tokenB, "{\"usuario\": \"dono\", \"senha\": \"errada\"}");
		assertThat(status(usuario)).isEqualTo(401);
		assertThat(detalhe(usuario)).isEqualTo(ERRO_LOGIN);
		// o próprio b faz login com o token dele no cabeçalho: segue o caminho do cliente B
		var proprio = comoB("POST", "/api/auth/login", tokenB, "{\"usuario\": \"b.admin\", \"senha\": \"" + SENHA + "\"}");
		assertThat(status(proprio)).isEqualTo(200);
		assertThat(claims(tokenDe(proprio)).get("sub").asString()).isEqualTo("u:" + usuarioB);
		// o login de B com o token do membro no cabeçalho também
		var comTokenDoDono = comoB("POST", "/api/auth/login", tokenDoDonoDaEquipe(), "{\"usuario\": \"b.admin\", \"senha\": \"" + SENHA + "\"}");
		assertThat(status(comTokenDoDono)).isEqualTo(200);
	}

	@Test
	void caf4_17_o_login_de_b_nao_deixa_a_camada_aberta_para_o_pedido_seguinte_de_b() {
		for (int i = 0; i < 3; i++) {
			assertThat(status(comoB("POST", "/api/auth/login", tokenB, "{\"usuario\": \"dono\", \"senha\": \"" + adminPassword + "\"}"))).isEqualTo(200);
			var eu = comoB("GET", "/api/eu", tokenB, null);
			assertThat(status(eu)).isEqualTo(200);
			assertThat(corpo(eu).get("login").asString()).isEqualTo("b.admin");
		}
		// e na conexão crua do pool da aplicação nenhuma chave ficou aberta
		try (var c = PostgresDeTeste.compartilhado().comoApp().getConnection(); var s = c.createStatement();
				var rs = s.executeQuery("SELECT count(*) FROM equipe.membro")) {
			rs.next();
			assertThat(rs.getLong(1)).as("a conexão do cliente 1 (sem camada) não lê a equipe").isZero();
		}
		catch (java.sql.SQLException erro) {
			throw new IllegalStateException(erro);
		}
	}

	@Test
	void caf4_17_login_de_b_com_senha_do_dono_e_do_dono_com_senha_de_b_nao_cruzam() {
		assertThat(status(comoB("POST", "/api/auth/login", null, "{\"usuario\": \"b.admin\", \"senha\": \"" + adminPassword + "\"}"))).isEqualTo(401);
		assertThat(status(comoB("POST", "/api/auth/login", null, "{\"usuario\": \"dono\", \"senha\": \"" + SENHA + "\"}"))).isEqualTo(401);
		assertThat(status(comoB("POST", "/api/auth/login", null, "{\"senha\": \"" + SENHA + "\"}"))).isEqualTo(401);
	}
}
