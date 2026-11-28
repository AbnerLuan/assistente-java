package br.com.confirmia.assistente.suporte;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * A faixa do "ver como" no servidor (spec Suporte, S3, D8 e D9; CAS.12 e CAS.13, a parte da API): {@code GET /api/equipe/acesso-atual} diz o que mostrar a partir do acesso
 * gravado, o "Encerrar" e o "Passar a editar" só alcançam o próprio acesso, e o usuário do painel e o membro na instalação dele recebem 403 "master".
 */
class AcessoAtualTest extends BaseDoSuporte {

	private static final String ATUAL = "/api/equipe/acesso-atual";

	private String tokenDeAcesso(String modo, String motivo) {
		return tokenDaResposta(abrirAcesso(tokenDoDonoDaEquipe(), A, modo, motivo));
	}

	private static long auditoriaDe(long cliente, String metodo, String rota) {
		return Long.parseLong(comoSuperusuario(
				"SELECT count(*) FROM painel_auditoria WHERE tenant_id = " + cliente + " AND metodo = '" + metodo + "' AND rota = '" + rota + "'"));
	}

	@Test
	void cas12_a_faixa_le_o_nome_o_modo_e_a_expiracao_do_acesso_gravado() {
		String token = tokenDeAcesso("ver", null);
		var resposta = obterFora(ATUAL, token);
		assertThat(status(resposta)).isEqualTo(200);
		assertThat(resposta.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
		var corpo = corpo(resposta);
		assertThat(corpo.get("acesso_id").asLong()).isEqualTo(acessoDoToken(token));
		assertThat(corpo.get("cliente_id").asLong()).isEqualTo(A);
		assertThat(corpo.get("cliente_nome").asString()).isEqualTo(comoSuperusuario("SELECT nome FROM cliente WHERE id = " + A));
		assertThat(corpo.get("modo").asString()).isEqualTo("ver");
		assertThat(corpo.get("expira_em").asString())
				.isEqualTo(java.time.format.DateTimeFormatter.ISO_INSTANT.format(java.time.Instant.ofEpochSecond(claims(token).get("exp").asLong())));
		assertThat(texto(resposta)).doesNotContain(token);
	}

	@Test
	void quem_nao_esta_em_sessao_de_acesso_recebe_403_master_e_sem_token_401() {
		String deA = tokenDoUsuarioDeA();
		for (String token : List.of(deA, tokenDoDonoDaEquipe())) {
			for (var rota : List.of(new String[]{"GET", ATUAL, null}, new String[]{"DELETE", ATUAL, null},
					new String[]{"POST", ATUAL + "/editar", "{\"motivo\": \"suporte da cliente\"}"})) {
				var resposta = pedirFora(rota[0], rota[1], token, rota[2]);
				assertThat(status(resposta)).as(rota[0] + " " + rota[1]).isEqualTo(403);
				assertThat(corpo(resposta).get("detail").asString()).isEqualTo("master");
			}
		}
		assertThat(status(obterFora(ATUAL, null))).isEqualTo(401);
	}

	@Test
	void o_encerrar_fecha_so_o_proprio_acesso_e_o_token_deixa_de_valer() {
		String token = tokenDeAcesso("ver", null);
		String outro = tokenDeAcesso("ver", null);
		long antes = auditoriaDe(A, "DELETE", "/api/equipe/acessos/{id}");
		assertThat(status(pedirFora("DELETE", ATUAL, token, null))).isEqualTo(204);
		assertThat(status(obterFora(ATUAL, token))).as("o token do acesso encerrado").isEqualTo(401);
		assertThat(status(obterFora(ATUAL, outro))).as("o outro acesso segue vigente").isEqualTo(200);
		assertThat(auditoriaDe(A, "DELETE", "/api/equipe/acessos/{id}")).as("o encerramento na auditoria de A").isEqualTo(antes + 1);
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.acesso WHERE id = " + acessoDoToken(token) + " AND encerrado_em IS NOT NULL")).isEqualTo("1");
	}

	@Test
	void cas13_passar_a_editar_sem_motivo_nao_abre_nada() {
		String token = tokenDeAcesso("ver", null);
		long abertos = Long.parseLong(comoSuperusuario("SELECT count(*) FROM equipe.acesso"));
		for (String corpo : List.of("{}", "{\"motivo\": \"\"}", "{\"motivo\": \"ab\"}", "{\"motivo\": \"  a \"}", "{\"motivo\": 7}",
				"{\"motivo\": \"" + "x".repeat(501) + "\"}",
				"{\"motivo\": \"suporte\", \"modo\": \"editar\"}")) {
			assertThat(status(pedirFora("POST", ATUAL + "/editar", token, corpo))).as(corpo.length() > 60 ? "501" : corpo).isEqualTo(422);
		}
		assertThat(Long.parseLong(comoSuperusuario("SELECT count(*) FROM equipe.acesso"))).isEqualTo(abertos);
		assertThat(status(obterFora(ATUAL, token))).as("o acesso de leitura segue valendo").isEqualTo(200);
	}

	@Test
	void cas13_com_motivo_encerra_o_ver_abre_o_editar_e_a_auditoria_de_a_tem_as_duas_linhas() {
		String ver = tokenDeAcesso("ver", null);
		long aberturas = auditoriaDe(A, "POST", "/api/equipe/clientes/{id}/acesso");
		long encerramentos = auditoriaDe(A, "DELETE", "/api/equipe/acessos/{id}");
		var resposta = pedirFora("POST", ATUAL + "/editar", ver, "{\"motivo\": \"  ajustar o modelo da clinica  \"}");
		assertThat(status(resposta)).isEqualTo(201);
		assertThat(resposta.getResponse().getHeader("Cache-Control")).isEqualTo("no-store");
		var corpo = corpo(resposta);
		assertThat(corpo.get("modo").asString()).isEqualTo("editar");
		assertThat(corpo.get("cliente_id").asLong()).isEqualTo(A);
		String editar = corpo.get("token").asString();
		assertThat(acessoDoToken(editar)).isNotEqualTo(acessoDoToken(ver));
		assertThat(status(obterFora(ATUAL, ver))).as("o de leitura foi encerrado").isEqualTo(401);
		var atual = corpo(obterFora(ATUAL, editar));
		assertThat(atual.get("modo").asString()).isEqualTo("editar");
		assertThat(comoSuperusuario("SELECT motivo FROM equipe.acesso WHERE id = " + acessoDoToken(editar))).isEqualTo("ajustar o modelo da clinica");
		assertThat(auditoriaDe(A, "POST", "/api/equipe/clientes/{id}/acesso")).as("a abertura do editar").isEqualTo(aberturas + 1);
		assertThat(auditoriaDe(A, "DELETE", "/api/equipe/acessos/{id}")).as("o encerramento do ver").isEqualTo(encerramentos + 1);
	}

	@Test
	void ja_em_edicao_nao_passa_de_novo_e_o_encerrar_do_editar_funciona() {
		String editar = tokenDeAcesso("editar", "ajustar o modelo da clinica");
		assertThat(status(pedirFora("POST", ATUAL + "/editar", editar, "{\"motivo\": \"mais uma vez\"}"))).isEqualTo(409);
		assertThat(status(pedirFora("DELETE", ATUAL, editar, null))).isEqualTo(204);
		assertThat(status(obterFora(ATUAL, editar))).isEqualTo(401);
	}

	@Test
	void acesso_vencido_da_401_na_faixa() {
		String token = tokenDeAcesso("ver", null);
		relogio.definir(AGORA.plusMinutes(61));
		assertThat(status(obterFora(ATUAL, token))).isEqualTo(401);
	}

	@Test
	void passar_a_editar_nao_prolonga_a_expiracao_do_ver() {
		String ver = tokenDeAcesso("ver", null);
		String venceDoVer = corpo(obterFora(ATUAL, ver)).get("expira_em").asString();
		relogio.definir(AGORA.plusMinutes(30));
		var resposta = pedirFora("POST", ATUAL + "/editar", ver, "{\"motivo\": \"ajustar o modelo da clinica\"}");
		assertThat(status(resposta)).isEqualTo(201);
		String editar = corpo(resposta).get("token").asString();
		assertThat(corpo(resposta).get("expira_em").asString()).isEqualTo(venceDoVer);
		assertThat(corpo(obterFora(ATUAL, editar)).get("expira_em").asString()).isEqualTo(venceDoVer);
		assertThat(claims(editar).get("exp").asLong()).isEqualTo(claims(ver).get("exp").asLong());
	}

	private static List<Integer> emParalelo(java.util.concurrent.Callable<Integer> a, java.util.concurrent.Callable<Integer> b) throws Exception {
		var largada = new java.util.concurrent.CountDownLatch(1);
		var pool = java.util.concurrent.Executors.newFixedThreadPool(2);
		try {
			var fa = pool.submit(() -> {
				largada.await();
				return a.call();
			});
			var fb = pool.submit(() -> {
				largada.await();
				return b.call();
			});
			largada.countDown();
			return List.of(fa.get(30, java.util.concurrent.TimeUnit.SECONDS), fb.get(30, java.util.concurrent.TimeUnit.SECONDS));
		}
		finally {
			pool.shutdownNow();
		}
	}

	@Test
	void duas_trocas_ao_mesmo_tempo_abrem_um_so_editar_e_a_outra_recebe_409() throws Exception {
		String ver = tokenDeAcesso("ver", null);
		long antes = Long.parseLong(comoSuperusuario("SELECT count(*) FROM equipe.acesso WHERE modo = 'editar'"));
		var status = emParalelo(() -> status(pedirFora("POST", ATUAL + "/editar", ver, "{\"motivo\": \"primeira troca\"}")),
				() -> status(pedirFora("POST", ATUAL + "/editar", ver, "{\"motivo\": \"segunda troca\"}")));
		// A perdedora recebe 409 se chegou antes do commit da vencedora, ou 401 se chegou depois (o token do `ver` já está encerrado): os dois negam, só um 201 existe
		assertThat(status.stream().filter(s -> s == 201).count()).isEqualTo(1);
		assertThat(status.stream().filter(s -> s != 201)).allMatch(s -> s == 409 || s == 401);
		assertThat(Long.parseLong(comoSuperusuario("SELECT count(*) FROM equipe.acesso WHERE modo = 'editar'"))).isEqualTo(antes + 1);
		assertThat(comoSuperusuario("SELECT count(*) FROM equipe.acesso WHERE id = " + acessoDoToken(ver) + " AND encerrado_em IS NOT NULL")).isEqualTo("1");
	}

	@Test
	void dois_encerramentos_ao_mesmo_tempo_so_um_recebe_204() throws Exception {
		String token = tokenDeAcesso("ver", null);
		long antes = auditoriaDe(A, "DELETE", "/api/equipe/acessos/{id}");
		var status = emParalelo(() -> status(pedirFora("DELETE", ATUAL, token, null)), () -> status(pedirFora("DELETE", ATUAL, token, null)));
		assertThat(status.stream().filter(s -> s == 204).count()).isEqualTo(1);
		assertThat(status.stream().filter(s -> s != 204)).allMatch(s -> s == 409 || s == 401);
		assertThat(auditoriaDe(A, "DELETE", "/api/equipe/acessos/{id}")).as("uma linha só de encerramento").isEqualTo(antes + 1);
	}
}
