package br.com.confirmia.assistente.sessao;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Base64;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * QA da F4a: tokens hostis contra a camada da equipe. O token {@code admin} de antes da F4, o {@code e:<id>} de membro desativado ou com versão velha, o
 * {@code e:1} forjado sem a chave, o {@code acs} em qualquer rota e a troca da senha do dono.
 */
class TokensHostisDaEquipeQaTest extends BaseDaEquipe {

	private static final String OUTRO_SEGREDO = "outro-segredo-sintetico-com-mais-de-32-caracteres-xx";

	private static final List<String[]> ROTAS = List.of(new String[]{"GET", "/api/eu"}, new String[]{"GET", "/api/usuarios"},
			new String[]{"GET", "/api/status"},
			new String[]{"GET", "/api/logs"}, new String[]{"GET", "/api/conversas"}, new String[]{"GET", "/api/auditoria?limite=5"},
			new String[]{"POST", "/api/auth/renovar"}, new String[]{"POST", "/api/auth/passe"}, new String[]{"POST", "/api/auth/senha"},
			new String[]{"POST", "/api/usuarios"});

	private int chamar(String[] rota, String token) {
		var corpo = rota[0].equals("POST") ? "{}" : null;
		return status(enviar(rota[0], rota[1], token, corpo == null ? null : corpo.getBytes(java.nio.charset.StandardCharsets.UTF_8),
				corpo == null ? null : "application/json", null));
	}

	private static String semAssinatura(String token) {
		String[] p = token.split("\\.");
		return p[0] + "." + p[1] + ".";
	}

	private static String comOutraAssinatura(String token) {
		String[] p = token.split("\\.");
		String outra = assinarPublico("{\"alg\":\"HS256\",\"typ\":\"JWT\"}", new String(Base64.getUrlDecoder().decode(p[1])), OUTRO_SEGREDO);
		return p[0] + "." + p[1] + "." + outra.split("\\.")[2];
	}

	// --- admin de antes da F4a ---

	@Test
	void caf4_9_admin_antigo_vale_ate_o_ultimo_segundo_do_exp_e_nao_vale_nem_no_segundo_do_exp() {
		var claims = padrao("admin", null);
		claims.put("exp", agoraEpoch() + 1);
		String token = assinarMapa(claims);
		assertThat(status(obter("/api/eu", token))).as("um segundo antes do exp").isEqualTo(200);
		relogio.avancar(java.time.Duration.ofSeconds(1));
		assertThat(status(obter("/api/eu", token))).as("no instante do exp").isEqualTo(401);
		relogio.avancar(java.time.Duration.ofSeconds(3600));
		for (String[] rota : ROTAS) {
			assertThat(chamar(rota, token)).as("vencido: %s %s", rota[0], rota[1]).isEqualTo(401);
		}
	}

	@Test
	void caf4_9_admin_antigo_sem_exp_ou_com_exp_nao_numerico_ou_com_iat_no_futuro_da_401() {
		var semExp = padrao("admin", null);
		semExp.remove("exp");
		assertThat(status(obter("/api/eu", assinarMapa(semExp)))).isEqualTo(401);
		var textoExp = padrao("admin", null);
		textoExp.put("exp", "9999999999");
		assertThat(status(obter("/api/eu", assinarMapa(textoExp)))).isEqualTo(401);
		var futuro = padrao("admin", null);
		futuro.put("iat", agoraEpoch() + 86400);
		assertThat(status(obter("/api/eu", assinarMapa(futuro)))).isEqualTo(401);
		var nbf = padrao("admin", null);
		nbf.put("nbf", agoraEpoch() + 86400);
		assertThat(status(obter("/api/eu", assinarMapa(nbf)))).isEqualTo(401);
	}

	@Test
	void caf4_9_admin_e_e1_forjados_sem_a_chave_nunca_passam_em_nenhuma_rota() {
		String[] bons = {tokenDoDonoComIat(), tokenDoDonoDaEquipe()};
		for (String bom : bons) {
			var corpo = new String(Base64.getUrlDecoder().decode(bom.split("\\.")[1]));
			String[] forjados = {semAssinatura(bom), comOutraAssinatura(bom), assinarPublico("{\"alg\":\"none\",\"typ\":\"JWT\"}", corpo, SEGREDO),
					assinarPublico("{\"alg\":\"HS512\",\"typ\":\"JWT\"}", corpo, SEGREDO),
					assinarPublico("{\"alg\":\"hs256\",\"typ\":\"JWT\"}", corpo, SEGREDO),
					bom + "x", bom.substring(0, bom.length() - 2), bom + ".extra"};
			for (String forjado : forjados) {
				for (String[] rota : ROTAS) {
					assertThat(chamar(rota, forjado)).as("%s %s com token forjado", rota[0], rota[1]).isEqualTo(401);
				}
			}
		}
	}

	@Test
	void caf4_9_token_de_usuario_de_cliente_nao_vira_membro_trocando_o_sub_sem_a_assinatura() {
		long id = usuarioDoPython("cli.usuario", Map.of("custos", "editar"));
		String dele = tokenDoUsuarioComIat(id, 1);
		JsonNode c = claims(dele);
		var forjado = new java.util.LinkedHashMap<String, Object>();
		forjado.put("sub", "e:1");
		forjado.put("v", 1);
		forjado.put("iat", c.get("iat").asLong());
		forjado.put("exp", c.get("exp").asLong());
		String corpoNovo = paraJson(forjado);
		String[] p = dele.split("\\.");
		String comAssinaturaAlheia = p[0] + "."
				+ Base64.getUrlEncoder().withoutPadding().encodeToString(corpoNovo.getBytes(java.nio.charset.StandardCharsets.UTF_8))
				+ "." + p[2];
		for (String[] rota : ROTAS) {
			assertThat(chamar(rota, comAssinaturaAlheia)).as("%s %s", rota[0], rota[1]).isEqualTo(401);
		}
		// e o próprio usuário continua sendo só ele
		assertThat(corpo(obter("/api/eu", dele)).get("tipo").asString()).isEqualTo("usuario");
		assertThat(status(obter("/api/usuarios", dele))).isEqualTo(403);
	}

	// --- membro desativado, versão velha ---

	@Test
	void caf4_8_membro_desativado_perde_todas_as_rotas_inclusive_renovar_e_troca_de_senha() {
		long id = membroDaEquipe("bia.equipe");
		String token = tokenDaEquipe(id, 1);
		assertThat(status(obter("/api/eu", token))).isEqualTo(200);
		naEquipe("UPDATE equipe.membro SET ativo = false WHERE id = " + id);
		for (String[] rota : ROTAS) {
			assertThat(chamar(rota, token)).as("%s %s", rota[0], rota[1]).isEqualTo(401);
		}
		// o login dele também fecha, com o mesmo 401 de um login que não existe
		var r = entrar("bia.equipe", SENHA, ip(77));
		assertThat(status(r)).isEqualTo(401);
		assertThat(detalhe(r)).isEqualTo(ERRO_LOGIN);
		assertThat(texto(r)).isEqualTo(texto(entrar("nao.existe.aqui", SENHA, ip(78))));
	}

	@Test
	void caf4_8_reativar_derruba_o_token_que_o_membro_tinha_antes_de_ser_desativado() {
		long id = membroDaEquipe("bia.equipe");
		String antigo = tokenDaEquipe(id, 1);
		naEquipe("UPDATE equipe.membro SET ativo = false WHERE id = " + id);
		// a CLI reativar sobe a versão
		naEquipe("UPDATE equipe.membro SET ativo = true, versao_sessao = versao_sessao + 1 WHERE id = " + id);
		assertThat(status(obter("/api/eu", antigo))).as("o token da versão 1 não ressuscita").isEqualTo(401);
		assertThat(status(obter("/api/eu", tokenDaEquipe(id, 2)))).isEqualTo(200);
	}

	@Test
	void caf4_8_troca_de_senha_pela_api_derruba_o_token_velho_em_todas_as_rotas_e_so_o_novo_vale() {
		long id = membroDaEquipe("bia.equipe");
		String velho = tokenDaEquipe(id, 1);
		var troca = json("POST", "/api/auth/senha", velho, mapa("senha_atual", SENHA, "senha_nova", SENHA_NOVA));
		assertThat(status(troca)).isEqualTo(200);
		String novo = tokenDe(troca);
		assertThat(claims(novo).get("v").asLong()).isEqualTo(2);
		for (String[] rota : ROTAS) {
			assertThat(chamar(rota, velho)).as("velho %s %s", rota[0], rota[1]).isEqualTo(401);
		}
		assertThat(status(obter("/api/eu", novo))).isEqualTo(200);
		// o token velho nem renova nem troca de novo
		assertThat(status(semCorpo("POST", "/api/auth/renovar", velho))).isEqualTo(401);
		assertThat(status(json("POST", "/api/auth/senha", velho, mapa("senha_atual", SENHA, "senha_nova", SENHA_OUTRA)))).isEqualTo(401);
		// a senha antiga morreu e a nova entra
		assertThat(status(entrar("bia.equipe", SENHA, ip(80)))).isEqualTo(401);
		assertThat(status(entrar("bia.equipe", SENHA_NOVA, ip(81)))).isEqualTo(200);
	}

	@Test
	void caf4_8_duas_trocas_de_senha_ao_mesmo_tempo_com_o_mesmo_token_so_uma_vale() throws Exception {
		long id = membroDaEquipe("bia.equipe");
		String velho = tokenDaEquipe(id, 1);
		var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
		try {
			var largada = new java.util.concurrent.CountDownLatch(1);
			var a = pool.submit(br.com.confirmia.assistente.base.cliente.ContextoDoCliente.propagar((java.util.concurrent.Callable<Integer>) () -> {
				largada.await();
				return status(json("POST", "/api/auth/senha", velho, mapa("senha_atual", SENHA, "senha_nova", SENHA_NOVA)));
			}));
			var b = pool.submit(br.com.confirmia.assistente.base.cliente.ContextoDoCliente.propagar((java.util.concurrent.Callable<Integer>) () -> {
				largada.await();
				return status(json("POST", "/api/auth/senha", velho, mapa("senha_atual", SENHA, "senha_nova", SENHA_OUTRA)));
			}));
			largada.countDown();
			var codigos = List.of(a.get(), b.get());
			assertThat(codigos.stream().filter(c -> c == 200).count()).as("%s", codigos).isEqualTo(1);
			assertThat(versaoDoMembro(id)).isEqualTo(2);
		}
		finally {
			pool.shutdownNow();
		}
	}

	// --- acs ---

	@Test
	void caf4_9_acs_em_qualquer_forma_e_em_qualquer_rota_derruba_o_token_da_equipe() {
		for (Object acs : new Object[]{7, 0, "", "x", false, true, List.of(), Map.of(), java.util.Collections.singletonList(null)}) {
			for (String sub : new String[]{"e:1", "admin"}) {
				var claims = padrao(sub, sub.equals("admin") ? null : 1L);
				claims.put("acs", acs);
				String token = assinarMapa(claims);
				for (String[] rota : ROTAS) {
					assertThat(chamar(rota, token)).as("acs=%s sub=%s %s %s", acs, sub, rota[0], rota[1]).isEqualTo(401);
				}
			}
		}
		// acs null explícito
		var nulo = padrao("e:1", 1L);
		nulo.put("acs", null);
		assertThat(status(obter("/api/eu", assinarMapa(nulo)))).as("acs: null explícito").isEqualTo(401);
	}

	@Test
	void caf4_9_acs_nao_deixa_o_membro_nem_ler_como_usuario_pelo_sub_u() {
		// um token da equipe com o sub trocado para u:<id do membro> não vira usuário nenhum
		var claims = padrao("u:1", 1L);
		claims.put("acs", 1);
		assertThat(status(obter("/api/usuarios", assinarMapa(claims)))).isIn(401, 403);
	}

	// --- janela de transição: o admin antigo e a senha redefinida ---

	@Test
	void caf4_8_o_admin_antigo_sobrevive_a_redefinicao_de_senha_e_o_renovar_o_converte_numa_sessao_nova_REGISTRO_DE_RISCO() {
		// Caracteriza o que a D6 aceita (tokens admin valem até o exp, o renovar os converte): a redefinição de senha pela CLI sobe a versao_sessao, mas o admin
		// não tem versão e continua valendo; renovado, vira e:1 com a versão NOVA e a sessão dura até 7 dias do login original. Quem redefine a senha porque
		// suspeita de um token roubado de antes da F4a precisa saber disto (ver o relatório do QA).
		String admin = tokenDoDonoComIat();
		naEquipe("UPDATE equipe.membro SET senha_hash = senha_hash, versao_sessao = versao_sessao + 1 WHERE id = 1");
		assertThat(status(obter("/api/eu", admin))).as("o admin de antes não cai com a redefinição").isEqualTo(200);
		assertThat(status(obter("/api/eu", tokenDoDonoDaEquipe()))).as("o e:1 da versão antiga cai").isEqualTo(401);
		var renovado = semCorpo("POST", "/api/auth/renovar", admin);
		assertThat(status(renovado)).isEqualTo(200);
		assertThat(claims(tokenDe(renovado)).get("v").asLong()).isEqualTo(2);
	}

	@Test
	void caf4_8_dono_desativado_derruba_admin_antigo_e_e1_em_todas_as_rotas() {
		naEquipe("UPDATE equipe.membro SET ativo = false WHERE papel = 'dono'");
		for (String token : new String[]{tokenDoDonoComIat(), tokenDoDonoDaEquipe(), tokenAdminAntigo()}) {
			for (String[] rota : ROTAS) {
				assertThat(chamar(rota, token)).as("%s %s", rota[0], rota[1]).isEqualTo(401);
			}
		}
		assertThat(status(entrarComoDono(adminPassword, ip(90)))).isEqualTo(401);
	}

	@Test
	void caf4_8_sem_dono_nenhum_no_banco_o_admin_antigo_da_401_e_nao_500() {
		naEquipe("DELETE FROM equipe.membro");
		var r = obter("/api/eu", tokenDoDonoComIat());
		assertThat(status(r)).isEqualTo(401);
		assertThat(status(obter("/api/eu", tokenDaEquipe(1, 1)))).isEqualTo(401);
	}
}
