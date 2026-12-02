package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import org.junit.jupiter.api.Test;

/** CAG7.2 (os exemplos da spec), a pergunta ambígua e a resposta citada que conclui o comando (DG7.5), CAG7.9 (uso e custo do comando). */
class ExemplosDoGrupoTest extends BaseDoGrupoDaAgenda {

	@Test
	void cag7_2_consulta_de_quinta_lista_o_dia() {
		marcadoEm(65, "Bia", "2026-10-22", 13);
		roteiro(ferramenta("agenda_do_dia", Map.of("data", "2026-10-22")), ferramenta("responder", resp("ok", false)));
		equipeDiz("agenda o que tem quinta?");
		assertThat(aoGrupo()).hasSize(1);
		assertThat(aoGrupo().getFirst()).contains("Bia").contains("10:00").doesNotContain("\n\n\n");
		assertThat(desfechoDoUltimo()).isEqualTo("executado");
	}

	@Test
	void cag7_2_bloqueio_cria_o_bloqueio_e_responde() {
		roteiro(ferramenta("agenda_bloquear", Map.of("inicio", "2026-10-20T12:00:00-03:00", "fim", "2026-10-20T13:00:00-03:00", "motivo", "almoço da equipe")),
				ferramenta("responder", resp("ok", false)));
		equipeDiz("agenda bloqueia terça das 12 às 13, almoço da equipe");
		assertThat(contarDaAgenda("agenda_bloqueio")).isEqualTo(1);
		assertThat(aoGrupo().getFirst()).startsWith("🔒");
	}

	@Test
	void cag7_2_aprova_o_pendente() {
		long id = marcadoNaSegunda(66, "Caio");
		semearAg("UPDATE agenda_compromisso SET situacao = 'pendente', pendente_ate = '2026-12-31T00:00:00Z' WHERE id = " + id);
		roteiro(ferramenta("agenda_aprovar", Map.of("compromisso_id", id)), ferramenta("responder", resp("ok", false)));
		equipeDiz("agenda aprova o Caio");
		assertThat(jdbc.sql("SELECT situacao FROM agenda_compromisso WHERE id = 66").query(String.class).single()).isEqualTo("marcado");
		assertThat(aoGrupo().getFirst()).startsWith("👍");
	}

	@Test
	void cag7_2_registra_a_falta() {
		long id = marcadoEm(67, "Dani", "2026-10-16", 13);
		roteiro(ferramenta("agenda_situacao", Map.of("compromisso_id", id, "situacao", "faltou")), ferramenta("responder", resp("ok", false)));
		equipeDiz("agenda a Dani faltou hoje de manhã");
		assertThat(jdbc.sql("SELECT situacao FROM agenda_compromisso WHERE id = 67").query(String.class).single()).isEqualTo("faltou");
		assertThat(aoGrupo().getFirst()).startsWith("🚫");
	}

	@Test
	void pergunta_ambigua_e_resposta_citada_concluem_o_comando() {
		long ana1 = marcadoNaSegunda(68, "Ana Souza", 13);
		marcadoNaSegunda(69, "Ana Lima", 15);
		roteiro(ferramenta("agenda_do_dia", Map.of("data", "2026-10-19")), ferramenta("responder", resp("Qual Ana: Souza (10:00) ou Lima (12:00)?", true)));
		equipeDiz("agenda cancela a Ana de segunda");
		assertThat(aoGrupo()).hasSize(1);
		assertThat(aoGrupo().getFirst()).contains("Ana Souza").endsWith("Qual Ana: Souza (10:00) ou Lima (12:00)?");
		assertThat(desfechoDoUltimo()).isEqualTo("pergunta");
		String perguntaId = jdbc.sql("SELECT pergunta_wa_msg_id FROM agenda_comando ORDER BY id DESC LIMIT 1").query(String.class).single();
		assertThat(perguntaId).isNotBlank();
		assertThat(contarDaAgenda("agenda_compromisso")).isEqualTo(2);

		// a resposta CITA a pergunta (sem o prefixo "agenda"): o comando conclui e o modelo recebe a pergunta anterior
		roteiro(ferramenta("agenda_cancelar", Map.of("compromisso_id", ana1)), ferramenta("responder", resp("ok", false)));
		equipeResponde("a Souza", perguntaId, "Qual Ana: Souza (10:00) ou Lima (12:00)?");
		assertThat(jdbc.sql("SELECT situacao FROM agenda_compromisso WHERE id = 68").query(String.class).single()).isEqualTo("cancelado");
		assertThat(jdbc.sql("SELECT situacao FROM agenda_compromisso WHERE id = 69").query(String.class).single()).isEqualTo("marcado");
		var ultima = chamadas().get(2).json().path("messages").get(0).path("content").toString();
		assertThat(ultima).contains("<pergunta_anterior>").contains("Qual Ana: Souza");
		// a resposta final cita a mensagem da equipe (quoted no sendText)
		assertThat(evo.pedidos().stream().filter(p -> p.caminho().contains("sendText")).reduce((a, b) -> b).orElseThrow().corpo()).contains("quoted");
		// uma resposta citando outra mensagem qualquer não vira comando
		int antes = chamadas().size();
		equipeResponde("a Lima", "OUTRA-MSG", "qualquer coisa");
		assertThat(chamadas()).hasSize(antes);
	}

	@Test
	void cag7_9_uso_do_comando_com_o_jid_do_grupo_voltas_e_custo() {
		roteiro(ferramenta("agenda_do_dia", Map.of("data", "2026-10-19")), ferramenta("responder", resp("Nada na segunda.", false)));
		equipeDiz("agenda o que tem segunda?");
		var uso = jdbc.sql("SELECT jid, conversa_id, custo_usd FROM uso WHERE tipo = 'agenda_comando'").query().listOfRows();
		assertThat(uso).hasSize(chamadas().size());
		assertThat(uso).allSatisfy(l -> {
			assertThat(l.get("jid")).isEqualTo(GRUPO_INTERNO);
			assertThat(l.get("conversa_id")).isNull();
		});
		var comando = jdbc.sql("SELECT voltas, custo_usd FROM agenda_comando").query().singleRow();
		assertThat(((Number) comando.get("voltas")).intValue()).isEqualTo(chamadas().size());
		assertThat(((Number) comando.get("custo_usd")).doubleValue())
				.isEqualTo(uso.stream().mapToDouble(l -> ((Number) l.get("custo_usd")).doubleValue()).sum(), org.assertj.core.data.Offset.offset(1e-9));
	}
}
