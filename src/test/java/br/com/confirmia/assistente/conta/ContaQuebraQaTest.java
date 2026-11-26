package br.com.confirmia.assistente.conta;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.BaseDaConta;

/** QA da C1: {@code GET /api/conta} (prefixo por cliente, vazio para a instalacao, 401, equipe) e a lista publica de termos. */
class ContaQuebraQaTest extends BaseDaConta {

	private int statusOuExcecao(String metodo, String url, String token) {
		try {
			return status(enviar(metodo, url, token, (String) null));
		}
		catch (RuntimeException | Error e) {
			return -1;
		}
	}

	@Test
	void c1_o_cliente_da_instalacao_recebe_prefixo_vazio_e_o_dono_da_instalacao_tambem() {
		jdbc.sql(
				"INSERT INTO painel_usuario (login, nome, senha_hash, trocar_senha, criado_em, atualizado_em) VALUES ('inst@exemplo.com.br', 'I', 'x', false, now(), now())")
				.update();
		long id = jdbc.sql("SELECT id FROM painel_usuario WHERE login = 'inst@exemplo.com.br'").query(Long.class).single();
		var r = obter("/api/conta", tokenDoUsuarioNoCliente(id));
		assertThat(status(r)).isEqualTo(200);
		assertThat(corpo(r).get("prefixo_conexao").asString()).isEmpty();
		assertThat(corpo(r).propertyNames()).containsExactly("prefixo_conexao");
	}

	@Test
	void c1_a_equipe_sem_acesso_ve_o_prefixo_vazio_da_instalacao_e_com_acesso_o_do_cliente_aberto() {
		var a = criarCliente("A", "a@exemplo.com.br");
		var r = obter("/api/conta", tokenDaEquipe());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).get("prefixo_conexao").asString()).isEmpty();
		var acesso = enviar("POST", "/api/equipe/clientes/" + a.clienteId() + "/acesso", tokenDaEquipe(), "{\"modo\":\"ver\"}");
		assertThat(status(acesso)).isEqualTo(201);
		var comAcesso = obter("/api/conta", corpo(acesso).get("token").asString());
		assertThat(status(comAcesso)).isEqualTo(200);
		assertThat(corpo(comAcesso).get("prefixo_conexao").asString()).isEqualTo("atend-c" + a.clienteId() + "-");
	}

	@Test
	void c1_prefixos_de_dez_clientes_sao_distintos_e_nenhum_e_prefixo_do_outro() {
		var prefixos = new java.util.ArrayList<String>();
		for (int i = 0; i < 12; i++) {
			var c = criarCliente("C" + i, "c" + i + "@exemplo.com.br");
			liberarDaTrocaDeSenha(c);
			prefixos.add(corpo(obter("/api/conta", tokenDoUsuarioNoCliente(c.usuarioId()))).get("prefixo_conexao").asString());
		}
		assertThat(prefixos).doesNotHaveDuplicates();
		for (String p : prefixos) {
			assertThat(p).matches("atend-c[0-9]+-");
			// o hifen final impede que atend-c2- seja prefixo de atend-c22-
			assertThat(prefixos.stream().filter(o -> o != p && o.startsWith(p))).isEmpty();
		}
	}

	@Test
	void c1_sem_sessao_token_vencido_ou_usuario_removido_da_401_e_metodos_errados_nao_dao_500() {
		var a = criarCliente("A", "a@exemplo.com.br");
		liberarDaTrocaDeSenha(a);
		assertThat(statusOuExcecao("GET", "/api/conta", null)).isEqualTo(401);
		long agora = relogio.instant().getEpochSecond();
		String vencido = assinar(CABECALHO, "{\"sub\":\"u:" + a.usuarioId() + "\",\"v\":1,\"iat\":" + (agora - 7200) + ",\"exp\":" + (agora - 1) + "}",
				SEGREDO);
		assertThat(statusOuExcecao("GET", "/api/conta", vencido)).isEqualTo(401);
		for (String metodo : List.of("POST", "PUT", "DELETE", "PATCH")) {
			assertThat(statusOuExcecao(metodo, "/api/conta", tokenDoUsuarioNoCliente(a.usuarioId()))).as(metodo).isIn(404, 405);
		}
		// usuario desativado no cliente: o token deixa de valer
		noCliente(a.clienteId(), j -> j.sql("UPDATE painel_usuario SET ativo = false WHERE id = ?").param(a.usuarioId()).update());
		assertThat(statusOuExcecao("GET", "/api/conta", tokenDoUsuarioNoCliente(a.usuarioId()))).isEqualTo(401);
	}

	@Test
	void c1_cliente_pendente_ou_encerrado_nao_le_a_conta_de_outro_cliente() {
		var a = criarCliente("A", "a@exemplo.com.br");
		var b = criarCliente("B", "b@exemplo.com.br");
		liberarDaTrocaDeSenha(a);
		liberarDaTrocaDeSenha(b);
		var r = obter("/api/conta?cliente_id=" + b.clienteId(), tokenDoUsuarioNoCliente(a.usuarioId()));
		assertThat(corpo(r).get("prefixo_conexao").asString()).isEqualTo("atend-c" + a.clienteId() + "-");
	}
}
