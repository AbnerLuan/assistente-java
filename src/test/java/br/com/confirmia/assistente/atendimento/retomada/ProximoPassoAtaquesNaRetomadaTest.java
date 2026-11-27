package br.com.confirmia.assistente.atendimento.retomada;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.agentes.PonteDasFalsas;
import br.com.confirmia.assistente.agentes.PonteDasFalsas.Nuvem;

/**
 * QA da fatia VP, condição 7 da D2 com a retomada e o próximo passo ligados: do pré-agendamento nascido do fluxo real até a volta da retomada quando o
 * próximo passo some, é cancelado ou fica velho para uma mensagem nova do contato.
 */
@TestPropertySource(properties = {"assistente.retomada.ativo=true", "assistente.proximo-passo.ativo=true"})
@Timeout(300)
class ProximoPassoAtaquesNaRetomadaTest extends BaseDaRetomada {

	private static final LocalDateTime QUARTA_12H = LocalDateTime.of(2026, 10, 14, 12, 0);

	private void linha(long conversa, String chave, String situacao, LocalDateTime criadoEm) {
		jdbc.sql("INSERT INTO proximo_passo (conversa_id, numero_id, wa_msg_id, nome, procedimento, preferencia_horario, situacao, criado_em, atualizado_em) "
				+ "VALUES (?, ?, ?, 'Maria', 'limpeza de pele', 'terça', ?, ?, ?)")
				.params(conversa, numA, chave, situacao, F.format(criadoEm), F.format(criadoEm))
				.update();
	}

	@Test
	void cav5_7_a1_o_pre_agendamento_do_fluxo_real_devolvido_a_ia_pelo_painel_nao_recebe_retomada_e_volta_a_receber_sem_ele() {
		var resumo = new LinkedHashMap<String, Object>();
		resumo.put("nome", "Maria");
		resumo.put("procedimento", "limpeza de pele");
		resumo.put("preferencia_horario", "terça");
		var decisao = new LinkedHashMap<String, Object>();
		decisao.put("acao", "transferir");
		decisao.put("motivo", "pre_agendamento");
		decisao.put("mensagem_cliente", "Já passo para a equipe confirmar o horário.");
		decisao.put("proximo_passo", resumo);
		PonteDasFalsas.nuvemRoteiro(Nuvem.decidir(decisao));
		cicloCom("quero marcar uma limpeza de pele");
		long c = conversaId(numA, CLI);
		assertThat(jdbc.sql("SELECT count(*) FROM proximo_passo WHERE conversa_id = ?").param(c).query(Long.class).single()).isEqualTo(1);
		// a equipe devolveu a conversa à IA; a última mensagem é da clínica e veio depois do contato (D2.5)
		jdbc.sql("UPDATE atendimento_conversa SET estado = 'ia' WHERE conversa_id = ?").param(c).update();
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).as("o objetivo já foi cumprido (D2.7)").isZero();
		assertThat(envios().stream().filter(e -> !e.number().equals(GRUPO_INTERNO)).count()).as("só a mensagem de transferência, nenhuma retomada")
				.isEqualTo(1);
		// o próximo passo some (expurgo, exclusão): a conversa volta a ser elegível
		jdbc.sql("DELETE FROM proximo_passo WHERE conversa_id = ?").param(c).update();
		assertThat(laco.voltar()).as("sem o próximo passo a retomada volta").isEqualTo(1);
	}

	@Test
	void cav5_7_a2_o_limite_e_inclusivo_o_resumo_criado_no_mesmo_instante_da_ultima_mensagem_do_contato_impede() {
		long c = retomavel(CLI);
		linha(c, "no-mesmo-instante", "pre_agendado", SEGUNDA_1830.minusMinutes(30));
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isZero();
	}

	@Test
	void cav5_7_a3_o_resumo_um_segundo_antes_da_ultima_mensagem_do_contato_nao_impede() {
		long c = retomavel(CLI);
		linha(c, "um-segundo-antes", "pre_agendado", SEGUNDA_1830.minusMinutes(30).minusSeconds(1));
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isEqualTo(1);
	}

	@Test
	void cav5_7_a4_pre_agendado_e_cancelado_na_mesma_conversa_pre_agendado_ainda_vale() {
		long c = retomavel(CLI);
		linha(c, "a", "pre_agendado", SEGUNDA_1830.minusMinutes(20));
		linha(c, "b", "cancelado", SEGUNDA_1830.minusMinutes(10));
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).as("há um pre_agendado depois da última mensagem do contato").isZero();
	}

	@Test
	void cav5_7_a5_o_proximo_passo_de_outro_numero_com_o_mesmo_contato_nao_impede_esta_conversa() {
		long c = retomavel(CLI);
		long outro = retomavel(numB, CLI, SEGUNDA_1830);
		jdbc.sql("INSERT INTO proximo_passo (conversa_id, numero_id, wa_msg_id, nome, procedimento, preferencia_horario, situacao, criado_em, atualizado_em) "
				+ "VALUES (?, ?, 'b', 'Maria', 'x', 'y', 'marcado', ?, ?)").params(outro, numB, F.format(SEGUNDA_1830.minusMinutes(20)),
						F.format(SEGUNDA_1830.minusMinutes(20)))
				.update();
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isEqualTo(1);
		assertThat(jdbc.sql("SELECT count(*) FROM retomada_envio WHERE conversa_id = ?").param(c).query(Long.class).single()).isEqualTo(1);
	}

	@Test
	void cav15_a6_com_a_retomada_e_o_proximo_passo_ligados_a_ferramenta_tem_os_dois_campos_opcionais() {
		config(numA, "modo", "sombra");
		PonteDasFalsas.nuvemRoteiro(Nuvem.naoResponder("x"));
		cicloCom("oi, quero ver meu pedido");
		var corpo = PonteDasFalsas.nuvemPedidos().getFirst().json();
		tools.jackson.databind.JsonNode decidir = null;
		for (var f : corpo.path("tools")) {
			if ("decidir".equals(f.path("name").asString())) {
				decidir = f;
			}
		}
		assertThat(decidir).isNotNull();
		var props = decidir.path("input_schema").path("properties");
		assertThat(props.has("sem_interesse")).isTrue();
		assertThat(props.has("proximo_passo")).isTrue();
		assertThat(decidir.path("input_schema").path("required").toString()).doesNotContain("sem_interesse").doesNotContain("proximo_passo");
	}
}
