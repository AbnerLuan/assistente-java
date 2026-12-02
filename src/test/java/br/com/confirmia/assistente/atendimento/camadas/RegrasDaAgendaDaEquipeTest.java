package br.com.confirmia.assistente.atendimento.camadas;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.web.servlet.MvcResult;

import br.com.confirmia.assistente.base.teste.BaseDaConta;
import tools.jackson.databind.JsonNode;

/**
 * CAG4.16 (as rotas, DG4.9): a equipe lê a versão 1 que a migração publicou, o administrador grava rascunho, vê a prévia (com o bloco logo depois das regras fixas e sem cache), publica com
 * motivo, volta para uma versão e vê quem publicou; os demais membros leem e recebem 403 "administrador" ao gravar, descartar ou publicar; o 409 de versão que mudou; os cinco erros de entrada.
 */
@Timeout(300)
class RegrasDaAgendaDaEquipeTest extends BaseDaConta {

	private static final String BASE = "/api/equipe/ia/regras-da-agenda";

	private String tokenDaJu;
	private long idDaJu;

	@org.junit.jupiter.api.BeforeEach
	@org.junit.jupiter.api.AfterEach
	void voltarAV2() {
		escalarNaCamada(Long.class, "WITH d AS (DELETE FROM equipe.ia_regras_da_agenda_versao WHERE versao > 2 RETURNING 1) SELECT count(*) FROM d");
		escalarNaCamada(Long.class, "WITH d AS (DELETE FROM equipe.ia_rascunho WHERE camada = 'regras_da_agenda' RETURNING 1) SELECT count(*) FROM d");
	}

	private void criarJu() {
		idDaJu = escalarNaCamada(Long.class, "INSERT INTO equipe.membro (login, nome, senha_hash, papel, criado_em, atualizado_em) "
				+ "VALUES ('ju.ag4', 'Ju', 'x', 'equipe', now(), now()) RETURNING id");
		long agora = relogio.instant().getEpochSecond();
		tokenDaJu = assinar(CABECALHO, "{\"sub\":\"e:" + idDaJu + "\",\"v\":1,\"iat\":" + agora + ",\"exp\":" + (agora + 3600) + "}", SEGREDO);
	}

	private MvcResult dono(String metodo, String url, Object... corpo) {
		return enviar(metodo, url, tokenDaEquipe(), corpo.length == 0 ? null : json(corpo));
	}

	private JsonNode ok(MvcResult r) {
		assertThat(status(r)).as(texto(r)).isEqualTo(200);
		return corpo(r);
	}

	@Test
	void a_equipe_le_a_v2_da_migracao_e_o_dono_edita_previa_publica_e_volta() {
		var lida = ok(dono("GET", BASE));
		assertThat(lida.path("publicada").path("versao").asInt()).isEqualTo(2);
		assertThat(lida.path("publicada").path("texto").asString()).startsWith("- Só ofereça horários devolvidos por agenda_horarios")
				.endsWith("- Termine sempre com decidir.");
		assertThat(lida.path("rascunho").isNull()).isTrue();
		assertThat(lida.path("pode_publicar").asBoolean()).isTrue();

		assertThat(ok(dono("PUT", BASE + "/rascunho", "texto", "- rascunho da agenda", "base_versao", 2)).path("rascunho").path("texto").asString())
				.isEqualTo("- rascunho da agenda");
		var previa = ok(dono("POST", BASE + "/previa", "texto", "- texto da prévia")).path("system");
		assertThat(previa.get(0).path("text").asString()).startsWith("Você é o atendimento automático");
		assertThat(previa.get(1).path("text").asString()).isEqualTo("<regras_da_agenda>\n- texto da prévia\n</regras_da_agenda>");
		assertThat(previa.get(1).has("cache_control")).isFalse();
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.ia_regras_da_agenda_versao")).as("a prévia não grava").isEqualTo(2L);

		assertThat(status(dono("POST", BASE + "/publicar", "texto", "- nova"))).as("sem motivo").isEqualTo(422);
		assertThat(ok(dono("POST", BASE + "/publicar", "texto", "- regra v2", "motivo", "ajuste de teste", "base_versao", 2)).path("versao").asInt())
				.isEqualTo(3);
		assertThat(status(dono("POST", BASE + "/publicar", "texto", "- outra", "motivo", "base velha", "base_versao", 2))).as("outra versão saiu")
				.isEqualTo(409);
		assertThat(ok(dono("GET", BASE)).path("rascunho").isNull()).as("publicar apaga o rascunho").isTrue();
		assertThat(ok(dono("POST", BASE + "/versoes/1/voltar", "motivo", "a 3 piorou")).path("versao").asInt()).isEqualTo(4);
		var historico = ok(dono("GET", BASE + "/versoes"));
		assertThat(historico.get(0).path("versao").asInt()).isEqualTo(4);
		assertThat(historico.get(0).has("texto")).isFalse();
		assertThat(ok(dono("GET", BASE + "/versoes/4")).path("texto").asString()).startsWith("- Só ofereça horários");
		assertThat(status(dono("GET", BASE + "/versoes/99"))).isEqualTo(404);
		assertThat(status(dono("DELETE", BASE + "/rascunho"))).isIn(200, 204);
		assertThat(status(dono("PUT", BASE + "/rascunho", "texto", 5))).isEqualTo(422);
	}

	@Test
	void o_membro_sem_a_permissao_ve_mas_recebe_403_administrador_ao_gravar_descartar_ou_publicar() {
		criarJu();
		assertThat(corpo(enviar("GET", BASE, tokenDaJu, (String) null)).path("pode_publicar").asBoolean()).isFalse();
		for (String[] c : new String[][]{{"PUT", BASE + "/rascunho"}, {"POST", BASE + "/publicar"}, {"POST", BASE + "/versoes/1/voltar"}}) {
			var r = enviar(c[0], c[1], tokenDaJu, json("texto", "X", "motivo", "tentativa"));
			assertThat(status(r)).as(c[0] + " " + c[1]).isEqualTo(403);
			assertThat(detalhe(r)).isEqualTo("administrador");
		}
		assertThat(status(enviar("DELETE", BASE + "/rascunho", tokenDaJu, (String) null))).isEqualTo(403);
		assertThat(status(enviar("POST", BASE + "/previa", tokenDaJu, json("texto", "X")))).as("a prévia só calcula").isEqualTo(200);
		assertThat(escalarNaCamada(Long.class, "SELECT count(*) FROM equipe.ia_regras_da_agenda_versao")).isEqualTo(2L);
	}
}
