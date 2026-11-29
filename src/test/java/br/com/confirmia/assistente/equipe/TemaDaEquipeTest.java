package br.com.confirmia.assistente.equipe;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.BaseDaConta;

/**
 * Spec T2, CAT2.1 a CAT2.4: a paleta do painel da equipe é uma só para a instalação (a linha de {@code painel_do_cliente} do cliente 1); só a sessão da equipe sem acesso a cliente
 * lê e grava; valor fora das três paletas dá 422 e nada muda; a escrita fica na auditoria.
 */
class TemaDaEquipeTest extends BaseDaConta {

	private static final String ROTA = "/api/equipe/tema";

	private String temaGravado() {
		return noCliente(1, j -> j.sql("SELECT tema FROM painel_do_cliente").query(String.class).optional().orElse(null));
	}

	@Test
	void cat2_1_sem_escolha_a_leitura_traz_deu_retorno() {
		var r = obter(ROTA, tokenDaEquipe());
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		assertThat(corpo(r).propertyNames()).containsExactly("tema");
		assertThat(corpo(r).get("tema").asString()).isEqualTo("deu-retorno");
	}

	@Test
	void cat2_2_grava_cada_paleta_le_de_volta_e_deixa_linha_na_auditoria() {
		int escritas = 0;
		for (String tema : List.of("otimiza", "deu-retorno-escuro", "deu-retorno")) {
			var r = enviar("PUT", ROTA, tokenDaEquipe(), json("tema", tema));
			assertThat(status(r)).as(texto(r)).isEqualTo(200);
			assertThat(corpo(r).get("tema").asString()).isEqualTo(tema);
			assertThat(corpo(obter(ROTA, tokenDaEquipe())).get("tema").asString()).isEqualTo(tema);
			assertThat(temaGravado()).isEqualTo(tema);
			escritas++;
			assertThat(escalarNoCliente(1, Long.class,
					"SELECT count(*) FROM painel_auditoria WHERE rota = ? AND metodo = 'PUT' AND login = 'equipe:dono' AND status = 200",
					ROTA)).isEqualTo(escritas);
		}
	}

	@Test
	void cat2_3_valor_invalido_da_422_com_loc_tema_e_nada_muda() {
		assertThat(status(enviar("PUT", ROTA, tokenDaEquipe(), json("tema", "otimiza")))).isEqualTo(200);
		for (String corpo : List.of("{\"tema\":\"azul\"}", "{\"tema\":\"Otimiza\"}", "{\"tema\":\"\"}", "{\"tema\":null}", "{\"tema\":3}",
				"{\"tema\":[\"otimiza\"]}", "{}")) {
			var r = enviar("PUT", ROTA, tokenDaEquipe(), corpo);
			assertThat(status(r)).as(corpo + " " + texto(r)).isEqualTo(422);
			assertThat(corpo(r).get("detail").get(0).get("loc").toString()).as(corpo).isEqualTo("[\"body\",\"tema\"]");
		}
		var extra = enviar("PUT", ROTA, tokenDaEquipe(), "{\"tema\":\"deu-retorno\",\"cor\":\"#fff\"}");
		assertThat(status(extra)).as(texto(extra)).isEqualTo(422);
		assertThat(corpo(extra).get("detail").get(0).get("loc").toString()).isEqualTo("[\"body\",\"cor\"]");
		assertThat(status(enviar("PUT", ROTA, tokenDaEquipe(), "[]"))).isEqualTo(422);
		assertThat(temaGravado()).isEqualTo("otimiza");
	}

	@Test
	void cat2_4_usuario_do_painel_e_sessao_de_acesso_recebem_403_master_e_sem_token_401() {
		var c = criarCliente("Clínica Ativa", "ativa@exemplo.com.br");
		liberarDaTrocaDeSenha(c);
		String doUsuario = tokenDoUsuarioNoCliente(c.usuarioId());
		var acesso = enviar("POST", "/api/equipe/clientes/" + c.clienteId() + "/acesso", tokenDaEquipe(), json("modo", "editar", "motivo", "suporte do teste"));
		assertThat(status(acesso)).as(texto(acesso)).isEqualTo(201);
		String doAcesso = corpo(acesso).get("token").asString();
		for (String token : List.of(doUsuario, doAcesso)) {
			var le = obter(ROTA, token);
			assertThat(status(le)).isEqualTo(403);
			assertThat(detalhe(le)).isEqualTo("master");
			var grava = enviar("PUT", ROTA, token, json("tema", "otimiza"));
			assertThat(status(grava)).isEqualTo(403);
			assertThat(detalhe(grava)).isEqualTo("master");
		}
		assertThat(status(obter(ROTA, null))).isEqualTo(401);
		assertThat(status(enviar("PUT", ROTA, null, json("tema", "otimiza")))).isEqualTo(401);
		assertThat(temaGravado()).as("nada mudou").isNull();
		assertThat(escalarNoCliente(c.clienteId(), Long.class, "SELECT count(*) FROM painel_do_cliente WHERE tema <> 'deu-retorno'")).isZero();
	}
}
