package br.com.confirmia.assistente.atendimento.camadas;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.teste.BaseDaConta;
import tools.jackson.databind.JsonNode;

/**
 * Spec I2, CAI2.5, integração com o PostgreSQL de teste: a permissão "pode publicar a IA" por membro da equipe (V38). Desligada por padrão; só o dono liga e desliga, com motivo;
 * com ela ligada o membro faz o que o dono faz nas rotas de Configurações › IA e o histórico mostra quem publicou; o membro não liga a própria.
 */
@org.springframework.test.context.TestPropertySource(properties = "assistente.modelo-de-nicho.ativo=true")
@Timeout(300)
class QuemPublicaAIaTest extends BaseDaConta {

	private static final String REGRAS = "/api/equipe/ia/regras-fixas";
	private static final String ESTETICA = "/api/equipe/ia/segmentos/estetica";
	private static final String AJUSTES = "/api/equipe/ia/ajustes-padrao";
	private static final String MEMBROS = "/api/equipe/membros";

	private long idDaJu;
	private String tokenDaJu;

	private void criarJu() {
		idDaJu = escalarNaCamada(Long.class, "INSERT INTO equipe.membro (login, nome, senha_hash, papel, criado_em, atualizado_em) "
				+ "VALUES ('ju.i2', 'Ju', 'x', 'equipe', now(), now()) RETURNING id");
		long agora = relogio.instant().getEpochSecond();
		tokenDaJu = assinar(CABECALHO, "{\"sub\":\"e:" + idDaJu + "\",\"v\":1,\"iat\":" + agora + ",\"exp\":" + (agora + 3600) + "}", SEGREDO);
	}

	private MvcResult dono(String metodo, String url, Object... corpo) {
		return enviar(metodo, url, tokenDaEquipe(), corpo.length == 0 ? null : json(corpo));
	}

	private MvcResult ju(String metodo, String url, Object... corpo) {
		return enviar(metodo, url, tokenDaJu, corpo.length == 0 ? null : json(corpo));
	}

	private JsonNode ok(MvcResult r) {
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	private void ligar(boolean ligada, String motivo) {
		ok(dono("PUT", MEMBROS + "/" + idDaJu + "/publicar-ia", "ligada", ligada, "motivo", motivo));
	}

	private void juPublicaEstaRecusado() {
		for (String[] chamada : new String[][]{{"PUT", REGRAS + "/rascunho"}, {"POST", REGRAS + "/publicar"}, {"POST", REGRAS + "/versoes/1/voltar"},
				{"PUT", ESTETICA + "/rascunho"}, {"POST", ESTETICA + "/publicar"}, {"POST", ESTETICA + "/versoes/1/voltar"}, {"PUT", AJUSTES}}) {
			var r = enviar(chamada[0], chamada[1], tokenDaJu, json("texto", "X", "motivo", "tentativa"));
			assertThat(status(r)).as(chamada[0] + " " + chamada[1]).isEqualTo(403);
			assertThat(detalhe(r)).isEqualTo("administrador");
		}
		assertThat(status(enviar("DELETE", REGRAS + "/rascunho", tokenDaJu, (String) null))).isEqualTo(403);
	}

	@Test
	void sem_a_permissao_o_membro_ve_mas_recebe_403_administrador_e_o_pode_publicar_e_falso() {
		criarJu();
		assertThat(ok(ju("GET", REGRAS)).path("pode_publicar").asBoolean()).isFalse();
		assertThat(ok(ju("GET", AJUSTES)).path("pode_publicar").asBoolean()).isFalse();
		juPublicaEstaRecusado();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.ia_regras_fixas_versao")).isEqualTo(1L);
		var lista = ok(dono("GET", MEMBROS));
		var linhaDaJu = lista.get(1);
		assertThat(linhaDaJu.path("login").asString()).isEqualTo("ju.i2");
		assertThat(linhaDaJu.path("publicar_ia").asBoolean()).as("desligada por padrão").isFalse();
		assertThat(linhaDaJu.path("motivo").isNull()).isTrue();
	}

	@Test
	void o_dono_liga_com_motivo_o_membro_publica_e_o_historico_mostra_quem_publicou() {
		criarJu();
		var ligada = ok(dono("PUT", MEMBROS + "/" + idDaJu + "/publicar-ia", "ligada", true, "motivo", "Ela cuida dos modelos"));
		assertThat(ligada.path("publicar_ia").asBoolean()).isTrue();
		assertThat(ligada.path("motivo").asString()).isEqualTo("Ela cuida dos modelos");
		assertThat(ligada.path("por").asString()).as("quem ligou: o dono").isEqualTo("Administrador");
		assertThat(ligada.path("em").asString()).isNotBlank();

		assertThat(ok(ju("GET", REGRAS)).path("pode_publicar").asBoolean()).isTrue();
		assertThat(ok(ju("GET", ESTETICA)).path("pode_publicar").asBoolean()).isTrue();
		assertThat(ok(ju("GET", AJUSTES)).path("pode_publicar").asBoolean()).isTrue();

		// o que o dono faz, o membro faz, sempre com motivo
		assertThat(status(ju("POST", REGRAS + "/publicar", "texto", "REGRA DA JU"))).as("sem motivo").isEqualTo(422);
		assertThat(ok(ju("PUT", REGRAS + "/rascunho", "texto", "RASCUNHO DA JU")).path("rascunho").path("texto").asString()).isEqualTo("RASCUNHO DA JU");
		assertThat(ok(ju("POST", REGRAS + "/publicar", "texto", "REGRA DA JU", "motivo", "ajuste da Ju")).path("versao").asInt()).isEqualTo(2);
		assertThat(ok(ju("POST", REGRAS + "/versoes/1/voltar", "motivo", "a 2 piorou")).path("versao").asInt()).isEqualTo(3);
		assertThat(status(ju("DELETE", REGRAS + "/rascunho"))).isIn(200, 204);

		var historico = ok(ju("GET", REGRAS + "/versoes"));
		assertThat(historico.get(0).path("versao").asInt()).isEqualTo(3);
		assertThat(historico.get(0).path("publicado_por").asString()).as("o histórico mostra quem publicou: a Ju").isEqualTo("Ju");
		assertThat(historico.get(1).path("publicado_por").asString()).isEqualTo("Ju");
		assertThat(escalarNaCamada(Long.class, "SELECT publicado_por FROM equipe.ia_regras_fixas_versao WHERE versao = 2")).isEqualTo(idDaJu);

		assertThat(status(ju("POST", ESTETICA + "/versoes/1/voltar", "motivo", "volta da Ju", "confirmar_texto_pendente", true))).isEqualTo(200);
		assertThat(status(ju("PUT", AJUSTES, "ajustes", java.util.Map.of("agrupamento_s", 10), "motivo", "mais calma"))).isEqualTo(200);
		// a permissão não dá acesso às rotas de membros
		assertThat(detalhe(ju("GET", MEMBROS))).isEqualTo("administrador");
	}

	@Test
	void o_dono_desliga_com_motivo_e_o_membro_volta_a_receber_403() {
		criarJu();
		ligar(true, "por um tempo");
		assertThat(ok(ju("POST", REGRAS + "/publicar", "texto", "REGRA DA JU", "motivo", "enquanto ligada")).path("versao").asInt()).isEqualTo(2);
		var desligada = ok(dono("PUT", MEMBROS + "/" + idDaJu + "/publicar-ia", "ligada", false, "motivo", "terminou o prazo"));
		assertThat(desligada.path("publicar_ia").asBoolean()).isFalse();
		assertThat(desligada.path("motivo").asString()).isEqualTo("terminou o prazo");
		assertThat(ok(ju("GET", REGRAS)).path("pode_publicar").asBoolean()).isFalse();
		juPublicaEstaRecusado();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.ia_regras_fixas_versao")).isEqualTo(2L);
		// só inclusão: cada mudança é uma linha (quem, quando e por quê ficam)
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.membro_permissao WHERE membro_id = " + idDaJu)).isEqualTo(2L);
		assertThat(escalarNaCamada(Long.class,
				"SELECT count(*) FROM equipe.membro_permissao WHERE por = (SELECT id FROM equipe.membro WHERE papel = 'dono') AND em IS NOT NULL"))
				.isEqualTo(2L);
	}

	@Test
	void o_membro_nao_liga_a_propria_permissao_nem_lista_os_membros() {
		criarJu();
		var r = ju("PUT", MEMBROS + "/" + idDaJu + "/publicar-ia", "ligada", true, "motivo", "me liguei");
		assertThat(status(r)).isEqualTo(403);
		assertThat(detalhe(r)).isEqualTo("administrador");
		assertThat(detalhe(ju("GET", MEMBROS))).isEqualTo("administrador");
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.membro_permissao")).isZero();
		// com a permissão ligada por outro, ainda não liga a própria nem a de outro
		ligar(true, "motivo valido");
		assertThat(status(ju("PUT", MEMBROS + "/" + idDaJu + "/publicar-ia", "ligada", false, "motivo", "me desliguei"))).isEqualTo(403);
	}

	@Test
	void validacoes_do_dono_motivo_obrigatorio_membro_inexistente_e_o_proprio_dono() {
		criarJu();
		String url = MEMBROS + "/" + idDaJu + "/publicar-ia";
		for (String motivo : new String[]{"", "  ", "ab"}) {
			assertThat(status(dono("PUT", url, "ligada", true, "motivo", motivo))).as(motivo).isEqualTo(422);
		}
		assertThat(status(dono("PUT", url, "ligada", true))).isEqualTo(422);
		assertThat(status(dono("PUT", url, "ligada", "sim", "motivo", "abc def"))).isEqualTo(422);
		assertThat(status(dono("PUT", url, "motivo", "abc def"))).isEqualTo(422);
		assertThat(status(dono("PUT", MEMBROS + "/99999/publicar-ia", "ligada", true, "motivo", "abc def"))).isEqualTo(404);
		assertThat(status(dono("PUT", MEMBROS + "/abc/publicar-ia", "ligada", true, "motivo", "abc def"))).isEqualTo(422);
		long idDoDono = escalarNaCamada(Long.class, "SELECT id FROM equipe.membro WHERE papel = 'dono'");
		var r = dono("PUT", MEMBROS + "/" + idDoDono + "/publicar-ia", "ligada", true, "motivo", "abc def");
		assertThat(status(r)).isEqualTo(422);
		assertThat(detalhe(r)).isEqualTo("dono_ja_publica");
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.membro_permissao")).isZero();
	}

	@Test
	void usuario_de_cliente_recebe_403_master_nas_rotas_novas_e_sem_token_401() {
		var c = criarCliente("Empresa Quem Publica", "quem-publica-i2@exemplo.com.br");
		liberarDaTrocaDeSenha(c);
		String doUsuario = tokenDoUsuarioNoCliente(c.usuarioId());
		assertThat(detalhe(obter(MEMBROS, doUsuario))).isEqualTo("master");
		var r = enviar("PUT", MEMBROS + "/1/publicar-ia", doUsuario, json("ligada", true, "motivo", "abc def"));
		assertThat(status(r)).isEqualTo(403);
		assertThat(detalhe(r)).isEqualTo("master");
		assertThat(status(obter(MEMBROS, null))).isEqualTo(401);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.membro_permissao")).isZero();
	}
}
