package br.com.confirmia.assistente.atendimento.assistente;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agentes.PonteDaAssistente;
import br.com.confirmia.assistente.nucleo.CatalogoDePermissoes;
import br.com.confirmia.assistente.nucleo.CatalogoDePermissoes.Rota;

/**
 * CA17.1 (perfis e catálogo, ATENDIMENTO) e CA17.2 (autenticação, permissão e auditoria), portes de test_spec42_assistente.py
 * (CA42.1 e CA42.2). Todo teste termina com os pedidos à AnthropicFalsa iguais ao roteiro (a base confere o contrato) e zero à
 * Evolution e à empresa.
 */
class AcessoDaAssistenteTest extends BaseDaAssistente {

	// port: test_spec42_assistente.py::test_ca42_1_atendimento_tem_as_quatro_rotas_e_a_funcao
	@Test
	void ca17_1_atendimento_tem_as_quatro_rotas_e_a_funcao() {
		assertThat(ok(get(R_SITUACAO)).path("configurada").asBoolean()).isTrue();
		assertThat(get(R_FIOS).corpo()).isEqualTo("[]");
		assertThat(get(R_FIOS + "/inexistente").status()).isEqualTo(404);
		assertThat(perguntar("Como está o servidor?").status()).isEqualTo(200);
		assertThat(CatalogoDePermissoes.funcoesDoPerfil("ATENDIMENTO")).contains("atendimento_assistente");
		assertThat(CatalogoDePermissoes.catalogoDoPerfil("ATENDIMENTO")).anyMatch(f -> "atendimento_assistente".equals(f.get("funcao")));
	}

	// port: test_spec42_assistente.py::test_ca42_1_as_quatro_rotas_estao_em_ver_na_funcao
	@Test
	void ca17_1_as_quatro_rotas_estao_em_ver_na_funcao() {
		var f = CatalogoDePermissoes.FUNCOES.get("atendimento_assistente");
		assertThat(Set.copyOf(f.ver())).isEqualTo(Set.of(new Rota("GET", "/api/atendimento/assistente"),
				new Rota("GET", "/api/atendimento/assistente/fios"), new Rota("GET", "/api/atendimento/assistente/fios/{fio_id}"),
				new Rota("POST", "/api/atendimento/assistente/perguntar")));
		assertThat(f.niveis()).containsExactly("ver");
		assertThat(f.perfis()).containsExactly("ATENDIMENTO");
	}

	// port: test_spec42_assistente.py::test_ca42_2_sem_a_funcao_as_quatro_rotas_dao_403_e_nada_e_chamado
	@Test
	void ca17_2_sem_a_funcao_as_quatro_rotas_dao_403_e_nada_e_chamado() {
		var u = usuario("logs", Map.of("logs", "ver", "atendimento_integracao", "editar"));
		for (String rota : List.of(R_SITUACAO, R_FIOS, R_FIOS + "/abc")) {
			var r = getComo(u.token(), rota);
			assertThat(r.status()).as(rota).isEqualTo(403);
			assertThat(r.corpo()).isEqualTo("{\"detail\":\"atendimento_assistente\"}");
		}
		var p = perguntar("Como está o servidor?", null, u.token());
		assertThat(p.status()).isEqualTo(403);
		assertThat(p.corpo()).isEqualTo("{\"detail\":\"atendimento_assistente\"}");
		assertThat(chamadas()).isEmpty();
		assertThat(linhas()).isEmpty();
	}

	// port: test_spec42_assistente.py::test_ca42_2_usuario_sem_nenhuma_permissao_da_403
	@Test
	void ca17_2_usuario_sem_nenhuma_permissao_da_403() {
		var u = usuario("vazio", Map.of());
		assertThat(perguntar("oi", null, u.token()).status()).isEqualTo(403);
		assertThat(chamadas()).isEmpty();
	}

	// port: test_spec42_assistente.py::test_ca42_2_master_pergunta
	@Test
	void ca17_2_master_pergunta() {
		var r = perguntarOk("Como está o servidor?");
		assertThat(r.path("resposta").asString()).endsWith("Fontes: manual técnico");
		assertThat(linhas()).extracting(m -> m.get("login")).containsExactly("master", "master");
		assertThat(linhas()).extracting(m -> m.get("usuario_id")).containsExactly(null, null);
	}

	// port: test_spec42_assistente.py::test_ca42_2_usuario_com_a_funcao_pergunta
	@Test
	void ca17_2_usuario_com_a_funcao_pergunta() {
		var t = usuario("tecnica", SO_ASSISTENTE);
		ok(perguntar("Como está o servidor?", null, t.token()));
		assertThat(linhas()).extracting(m -> m.get("login")).containsExactly("tecnica", "tecnica");
		assertThat(linhas()).extracting(m -> ((Number) m.get("usuario_id")).longValue()).containsExactly(t.id(), t.id());
		assertThat(getComo(t.token(), R_SITUACAO).status()).isEqualTo(200);
	}

	// port: test_spec42_assistente.py::test_ca42_2_a_funcao_some_a_resposta_volta_a_ser_403
	@Test
	void ca17_2_a_funcao_some_a_proxima_pergunta_volta_a_ser_403() {
		var t = usuario("tecnica", SO_ASSISTENTE);
		ok(perguntar("oi", null, t.token()));
		jdbc.sql("DELETE FROM painel_permissao WHERE usuario_id = ?").param(t.id()).update();
		assertThat(perguntar("oi", null, t.token()).status()).isEqualTo(403);
	}

	// port: test_spec42_assistente.py::test_ca42_2_sem_token_e_token_ruim_dao_401
	@Test
	void ca17_2_sem_token_token_ruim_e_vencido_dao_401_sem_pedido_nem_linha() {
		assertThat(http("POST", API + R_PERGUNTAR, null, "{\"pergunta\":\"oi\"}").status()).isEqualTo(401);
		assertThat(http("GET", API + R_FIOS, null, (String) null).status()).isEqualTo(401);
		assertThat(perguntar("oi", null, "abc.def.ghi").status()).isEqualTo(401);
		long vencido = expiraEm(Duration.ofHours(-1));
		String token = assinar(CABECALHO, payload("\"admin\"", null, vencido), SEGREDO);
		assertThat(perguntar("oi", null, token).status()).isEqualTo(401);
		assertThat(chamadas()).isEmpty();
		assertThat(linhas()).isEmpty();
		assertThat(auditoriaDoAtendimento()).isEmpty();
	}

	// port: test_spec42_assistente.py::test_ca42_2_usuario_inativo_ou_sessao_antiga_da_401
	@Test
	void ca17_2_usuario_inativo_ou_sessao_antiga_da_401() {
		var t = usuario("tecnica", SO_ASSISTENTE);
		jdbc.sql("UPDATE painel_usuario SET versao_sessao = 2 WHERE id = ?").param(t.id()).update();
		assertThat(perguntar("oi", null, t.token()).status()).isEqualTo(401);
		jdbc.sql("UPDATE painel_usuario SET versao_sessao = 1, ativo = 0 WHERE id = ?").param(t.id()).update();
		assertThat(perguntar("oi", null, t.token()).status()).isEqualTo(401);
		assertThat(chamadas()).isEmpty();
		assertThat(linhas()).isEmpty();
	}

	// port: test_spec42_assistente.py::test_ca42_2_a_pergunta_entra_na_auditoria_sem_o_texto
	@Test
	void ca17_2_a_pergunta_entra_na_auditoria_com_o_status_real_e_sem_o_texto() {
		var t = usuario("tecnica", SO_ASSISTENTE);
		ok(perguntar("pergunta-secreta-para-auditoria", null, t.token()));
		get(R_SITUACAO);
		getComo(t.token(), R_FIOS);
		var a = jdbc.sql("SELECT * FROM painel_auditoria WHERE rota LIKE '%assistente%'").query().listOfRows();
		assertThat(a).hasSize(1);
		assertThat(a.get(0).get("metodo")).isEqualTo("POST");
		assertThat(a.get(0).get("login")).isEqualTo("tecnica");
		assertThat(((Number) a.get(0).get("usuario_id")).longValue()).isEqualTo(t.id());
		assertThat(((Number) a.get(0).get("status")).intValue()).isEqualTo(200);
		assertThat(a.get(0).get("rota")).isEqualTo("/api/atendimento/assistente/perguntar");
		assertThat(a.get(0).toString()).doesNotContain("pergunta-secreta");
		// 404, 409, 422 e 429 também gravam o status real
		perguntar("x", "nao-existe");
		config17.chave = "";
		perguntar("x");
		config17.zerar();
		perguntarComCorpo("{}");
		semearPerguntas(30, 5, null, "master");
		perguntar("x");
		var status = jdbc.sql("SELECT status FROM painel_auditoria WHERE rota LIKE '%assistente%' ORDER BY id").query(Integer.class).list();
		assertThat(status).containsExactly(200, 404, 409, 422, 429);
	}

	// CA17.1 (PESSOAL): ver PessoalSemRotasDaAssistenteTest
	@Test
	void ca17_2_o_master_e_a_funcao_ver_perguntam_e_o_dono_tem_usuario_id_nulo() {
		PonteDaAssistente.roteiro(resposta("a\nFontes: x"));
		var r = ok(perguntar("oi"));
		assertThat(r.path("fio_id").asString()).hasSize(32);
		assertThat(linhas().get(0).get("usuario_id")).isNull();
	}
}
