package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import br.com.confirmia.assistente.base.teste.Propaga;

/** CA04.7: POST /api/auth/senha; portado de test_spec13_usuarios.py. */
class TrocaDaPropriaSenhaTest extends BaseDeSessao {

	private static final String URL = "/api/auth/senha";

	private org.springframework.test.web.servlet.MvcResult trocar(String token, String atual, String nova) {
		return json("POST", URL, token, mapa("senha_atual", atual, "senha_nova", nova));
	}

	@Test
	void ca04_7_sucesso_incrementa_versao_zera_trocar_senha_no_store_e_devolve_token_novo() {
		// port: test_ca13_5_trocar_a_propria_senha_derruba_as_outras_sessoes; test_ca13_6_primeiro_acesso...
		var criado = criarPelaApi(LOGIN, Map.of("numeros", "ver"));
		String tok = tokenDe(entrar(LOGIN, criado.provisoria()));
		assertThat(linhaDoUsuario(criado.id()).get("trocar_senha")).isEqualTo(1L);
		var r = trocar(tok, criado.provisoria(), SENHA_NOVA);
		assertThat(status(r)).isEqualTo(200);
		assertThat(cabecalho(r, "Cache-Control")).isEqualTo("no-store");
		var novo = claims(tokenDe(r));
		assertThat(novo.get("sub").asString()).isEqualTo("u:" + criado.id());
		assertThat(novo.get("v").asLong()).isEqualTo(2);
		assertThat(corpo(r).has("expira_em")).isTrue();
		var linha = linhaDoUsuario(criado.id());
		assertThat(linha.get("trocar_senha")).isEqualTo(0L);
		assertThat(linha.get("versao_sessao")).isEqualTo(2L);
		assertThat(linha.get("atualizado_em")).isEqualTo(agoraLocal());
		// a sessão antiga caiu, a nova vale, a senha antiga não entra e a nova sim
		assertThat(status(obter("/api/numeros", tok))).isEqualTo(401);
		assertThat(status(obter("/api/numeros", tokenDe(r)))).isEqualTo(200);
		assertThat(status(entrar(LOGIN, criado.provisoria()))).isEqualTo(401);
		assertThat(status(entrar(LOGIN, SENHA_NOVA, ip(5)))).isEqualTo(200);
	}

	@Test
	void ca04_7_dono_troca_a_senha_dele_no_banco_e_nao_recebe_mais_409() {
		// F4a (D7): o dono é um membro da equipe; antes era o 409 "troque no .env" (test_master_nao_troca_senha_pela_api). A bateria da equipe está em TrocaDeSenhaDaEquipeTest
		var r = trocar(tokenDoDonoComIat(), adminPassword, SENHA_NOVA);
		assertThat(status(r)).isEqualTo(200);
		assertThat(claims(tokenDe(r)).get("sub").asString()).isEqualTo("e:1");
	}

	@Test
	void ca04_7_sem_token_401() {
		assertThat(status(trocar(null, SENHA, SENHA_NOVA))).isEqualTo(401);
	}

	@Test
	void ca04_7_senha_atual_errada_da_422_e_a_sessao_continua() {
		// port: test_senha_atual_errada_da_422_conta_no_bloqueio_e_nao_derruba
		var p = prontoPelaApi(LOGIN, Map.of());
		var r = trocar(p.token(), "errada-errada", SENHA_OUTRA);
		assertThat(status(r)).isEqualTo(422);
		assertThat(detalhe(r)).isEqualTo("A senha atual não confere");
		assertThat(status(obter("/api/eu", p.token()))).isEqualTo(200);
		assertThat(versaoDe(p.id())).isEqualTo(2L);
	}

	@Test
	void ca04_7_senha_nova_fraca_nao_conta_no_bloqueio_nem_gasta_scrypt_na_atual() {
		// recusar_senha_fraca vem antes do scrypt e antes de contar a falha: 10 delas não bloqueiam
		var p = prontoPelaApi(LOGIN, Map.of());
		for (int i = 0; i < 10; i++) {
			assertThat(status(trocar(p.token(), "errada-errada", "curta"))).isEqualTo(422);
		}
		assertThat(status(trocar(p.token(), p.senha(), SENHA_OUTRA))).isEqualTo(200);
	}

	@ParameterizedTest
	@CsvSource({"curta-123", "fulanofulano"})
	void ca04_7_regras_da_senha_nova_422_com_a_regra_e_nunca_com_a_senha(String nova) {
		// port: test_regras_da_senha_nova
		var criado = criarPelaApi("fulanofulano", Map.of());
		String tok = tokenDe(entrar("fulanofulano", criado.provisoria()));
		var r = trocar(tok, criado.provisoria(), nova);
		assertThat(status(r)).isEqualTo(422);
		assertThat(texto(r)).doesNotContain(nova);
		assertThat(status(obter("/api/eu", tok))).isEqualTo(200);
	}

	@Test
	void ca04_7_mensagens_das_regras_da_senha_nova() {
		var criado = criarPelaApi("fulanofulano", Map.of());
		String tok = tokenDe(entrar("fulanofulano", criado.provisoria()));
		assertThat(detalhe(trocar(tok, criado.provisoria(), "curta-123")))
				.isEqualTo("A senha precisa ter de 10 a 128 caracteres");
		assertThat(detalhe(trocar(tok, criado.provisoria(), "x".repeat(129))))
				.isEqualTo("A senha precisa ter de 10 a 128 caracteres");
		assertThat(detalhe(trocar(tok, criado.provisoria(), "  FULANOFULANO  ")))
				.isEqualTo("A senha não pode ser igual ao login");
	}

	@Test
	void ca04_7_limites_da_senha_nova_contam_caracteres_e_nao_unidades_utf16() {
		var criado = criarPelaApi(LOGIN, Map.of());
		String tok = tokenDe(entrar(LOGIN, criado.provisoria()));
		// 5 emojis = 5 caracteres no Python (< 10), embora tenham 10 unidades UTF-16
		assertThat(status(trocar(tok, criado.provisoria(), "😀".repeat(5)))).isEqualTo(422);
		// 127 'x' + emoji = 128 caracteres: passa
		String nova = "x".repeat(127) + "😀";
		var r = trocar(tok, criado.provisoria(), nova);
		assertThat(status(r)).isEqualTo(200);
		assertThat(status(entrar(LOGIN, nova, ip(7)))).isEqualTo(200);
	}

	@Test
	void ca04_7_senha_nova_igual_a_atual_da_422() {
		// port: test_senha_nova_igual_a_atual_da_422
		var criado = criarPelaApi(LOGIN, Map.of());
		String tok = tokenDe(entrar(LOGIN, criado.provisoria()));
		var r = trocar(tok, criado.provisoria(), criado.provisoria());
		assertThat(status(r)).isEqualTo(422);
		assertThat(detalhe(r)).isEqualTo("A senha nova precisa ser diferente da atual");
	}

	@Test
	void ca04_7_unicode_e_emoji_na_senha_nova_funciona() {
		// port: test_senha_com_unicode_e_emoji_funciona_e_surrogate_nao_quebra
		var criado = criarPelaApi(LOGIN, Map.of());
		String tok = tokenDe(entrar(LOGIN, criado.provisoria()));
		String nova = "Çãõ-😀-‮abc-senha";
		assertThat(status(trocar(tok, criado.provisoria(), nova))).isEqualTo(200);
		assertThat(status(entrar(LOGIN, nova, ip(3)))).isEqualTo(200);
		var r = json("POST", "/api/auth/login", null,
				"{\"usuario\": \"" + LOGIN + "\", \"senha\": \"\\ud800\\udfff-solto-\\ud800\"}");
		assertThat(status(r)).isEqualTo(401);
	}

	@Test
	void ca04_7_corpo_vazio_da_422_nunca_403_para_quem_precisa_trocar() {
		// port: test_ca13_6_com_trocar_senha_eu_e_troca_respondem
		long id = criarUsuario("trocando", Map.of("numeros", "editar"), 1, 1, 1);
		assertThat(status(json("POST", URL, tokenDoUsuarioComIat(id, 1), "{}"))).isEqualTo(422);
	}

	@Test
	void ca04_7_senha_atual_de_1024_chars_passa_na_validacao_e_de_1025_nao() {
		var p = prontoPelaApi(LOGIN, Map.of());
		var passa = trocar(p.token(), "x".repeat(1024), SENHA_OUTRA);
		assertThat(status(passa)).isEqualTo(422);
		assertThat(detalhe(passa)).isEqualTo("A senha atual não confere");
		var barra = trocar(p.token(), "x".repeat(1025), SENHA_OUTRA);
		assertThat(status(barra)).isEqualTo(422);
		assertThat(corpo(barra).get("detail").isArray()).isTrue();
		assertThat(corpo(barra).get("detail").get(0).get("loc").get(1).asString()).isEqualTo("senha_atual");
	}

	@Test
	void ca04_7_a_senha_nova_nao_aparece_na_auditoria_nem_na_resposta() {
		var criado = criarPelaApi(LOGIN, Map.of());
		String tok = tokenDe(entrar(LOGIN, criado.provisoria()));
		var r = trocar(tok, criado.provisoria(), SENHA_NOVA);
		assertThat(texto(r)).doesNotContain(SENHA_NOVA).doesNotContain(criado.provisoria());
		assertThat(auditoriaTodas().toString()).doesNotContain(SENHA_NOVA).doesNotContain(criado.provisoria());
	}

	@Test
	void ca04_7_duas_sessoes_com_troca_de_senha_entre_elas() {
		// port: test_duas_sessoes_do_mesmo_usuario_com_troca_de_senha_entre_elas
		prontoPelaApi(LOGIN, Map.of("numeros", "ver"), SENHA_NOVA);
		String a = tokenDe(entrar(LOGIN, SENHA_NOVA, ip(1)));
		String b = tokenDe(entrar(LOGIN, SENHA_NOVA, ip(2)));
		assertThat(status(obter("/api/numeros", a))).isEqualTo(200);
		assertThat(status(obter("/api/numeros", b))).isEqualTo(200);
		var r = trocar(a, SENHA_NOVA, SENHA_OUTRA);
		assertThat(status(r)).isEqualTo(200);
		assertThat(status(obter("/api/numeros", a))).isEqualTo(401);
		assertThat(status(obter("/api/numeros", b))).isEqualTo(401);
		assertThat(status(trocar(b, SENHA_OUTRA, "Terceira-Senha-9"))).isEqualTo(401);
		assertThat(status(obter("/api/numeros", tokenDe(r)))).isEqualTo(200);
		assertThat(status(entrar(LOGIN, SENHA_NOVA, ip(3)))).isEqualTo(401);
		assertThat(status(entrar(LOGIN, SENHA_OUTRA, ip(4)))).isEqualTo(200);
	}

	/** Corrida real: 6 trocas com o mesmo token e novas senhas diferentes; o UPDATE condicionado à versão deixa uma só. */
	@Test
	void ca04_7_update_condicionado_a_versao_so_uma_troca_concorrente_ganha() throws Exception {
		// port: test_a_propria_troca_de_senha_respeita_redefinicao_concorrente (versão simultânea)
		var p = prontoPelaApi(LOGIN, Map.of());
		var pool = Executors.newFixedThreadPool(6);
		var largada = new CountDownLatch(1);
		var futuros = new ArrayList<Future<Integer>>();
		for (int i = 0; i < 6; i++) {
			String nova = "Senha-Concorrente-" + i + "-xyz";
			futuros.add(pool.submit(Propaga.call(() -> {
				largada.await();
				return status(trocar(p.token(), p.senha(), nova));
			})));
		}
		largada.countDown();
		List<Integer> codigos = new ArrayList<>();
		for (var f : futuros) {
			codigos.add(f.get());
		}
		pool.shutdownNow();
		assertThat(codigos.stream().filter(c -> c == 200).count()).isEqualTo(1);
		assertThat(codigos.stream().filter(c -> c == 401).count()).isEqualTo(5);
		assertThat(versaoDe(p.id())).isEqualTo(3L);
	}

	@Test
	void ca04_7_redefinicao_pelo_dono_no_meio_derruba_a_troca_antiga() {
		// versão avançada por fora (o dono redefiniu): o token da troca fica velho => 401, senha não muda
		var p = prontoPelaApi(LOGIN, Map.of());
		jdbc.sql("UPDATE painel_usuario SET versao_sessao = versao_sessao + 1 WHERE id = ?").param(p.id()).update();
		assertThat(status(trocar(p.token(), p.senha(), SENHA_OUTRA))).isEqualTo(401);
		assertThat(status(entrar(LOGIN, SENHA_OUTRA, ip(8)))).isEqualTo(401);
		assertThat(status(entrar(LOGIN, p.senha(), ip(9)))).isEqualTo(200);
	}
}
