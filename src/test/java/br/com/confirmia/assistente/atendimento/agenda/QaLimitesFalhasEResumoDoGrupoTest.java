package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.agenda.AvisosDaAgenda;
import br.com.confirmia.assistente.agentes.PonteDasFalsas;

/**
 * QA da AG7: limites (60/61/62), dependências fora do ar (Evolution e modelo), resumo da manhã (uma vez com duas instâncias, virada de dia, teto de 2 h) e janela do dono. Evolution e nuvem falsas, relógio de teste.
 */
class QaLimitesFalhasEResumoDoGrupoTest extends BaseDoGrupoDaAgenda {

	private static final String DONO = "5542977770001";

	@Autowired
	ResumoDaManha resumo;
	@Autowired
	AvisosDaAgenda avisos;
	@Autowired
	TelefonesDoDono telefones;
	@Autowired
	AvisoAoGrupoDaAgenda grupoAviso;

	private void agora(int dia, int h, int m, int s) {
		relogio.definir(LocalDateTime.of(2026, 10, dia, h, m, s));
	}

	private List<String> aoDono() {
		return envios().stream().filter(e -> e.number().startsWith(DONO)).map(Enviado::text).toList();
	}

	private long sendTexts() {
		return evo.chamadas("sendtext").size();
	}

	private long evento(long compromisso) {
		return jdbc.sql("INSERT INTO agenda_evento (compromisso_id, tipo, origem, em) VALUES (?, 'criado', 'ia', now()) RETURNING id").param(compromisso)
				.query(Long.class).single();
	}

	// ---------- limites ----------

	private void semearComandos(int n, String criadoEm) {
		for (int i = 0; i < n; i++) {
			semearAg("INSERT INTO agenda_comando (numero_id, grupo_jid, wa_msg_id, desfecho, criado_em, concluido_em) VALUES (" + numA + ", '" + GRUPO_INTERNO
					+ "', 'lim" + criadoEm.hashCode() + "-" + i
					+ "', 'executado', '" + criadoEm + "', '" + criadoEm + "')");
		}
	}

	@Test
	void cag7_8_59_antes_o_60_executa_o_61_avisa_o_62_e_ignorado() {
		semearComandos(58, "2026-10-16T14:20:00-03:00");
		roteiro(ferramenta("responder", resp("ok 60", false)), ferramenta("responder", resp("nao deveria", false)));
		equipeDiz("agenda hoje");
		assertThat(aoGrupo()).as("o 59o ainda executa").containsExactly("ok 60");
		equipeDiz("agenda hoje 2");
		assertThat(chamadas()).as("o 60o executa").hasSize(2);
		equipeDiz("agenda hoje 3");
		assertThat(aoGrupo().getLast()).as("o 61o recebe o aviso").isEqualTo(TextosDoGrupo.LIMITE);
		equipeDiz("agenda hoje 4");
		equipeDiz("agenda hoje 5");
		assertThat(aoGrupo()).hasSize(3);
		assertThat(chamadas()).hasSize(2);
		assertThat(desfechoDoUltimo()).isEqualTo("limite");
	}

	@Test
	void cag7_8_comandos_de_mais_de_uma_hora_atras_nao_contam_e_depois_de_1h_o_aviso_volta() {
		semearComandos(70, "2026-10-16T12:00:00-03:00");
		roteiro(ferramenta("responder", resp("ok", false)));
		equipeDiz("agenda hoje");
		assertThat(aoGrupo()).containsExactly("ok");
		semearComandos(62, "2026-10-16T14:25:00-03:00");
		equipeDiz("agenda hoje 2");
		assertThat(aoGrupo().getLast()).isEqualTo(TextosDoGrupo.LIMITE);
		equipeDiz("agenda hoje 3");
		assertThat(aoGrupo()).hasSize(2);
		relogio.avancar(java.time.Duration.ofMinutes(70));
		roteiro(ferramenta("responder", resp("de novo", false)));
		equipeDiz("agenda hoje 4");
		assertThat(aoGrupo().getLast()).isEqualTo("de novo");
	}

	// ---------- Evolution fora do ar ----------

	@Test
	void evolution_500_na_resposta_incerta_executa_uma_vez_e_nao_reenvia_no_reprocesso() {
		long id = marcadoNaSegunda(60, "Maria");
		roteiro(ferramenta("agenda_cancelar", Map.of("compromisso_id", id)), ferramenta("responder", resp("ok", false)),
				ferramenta("responder", resp("outra volta", false)));
		evo.falhar("sendtext", "500");
		var m = msg(GRUPO_INTERNO, "EVO500").participant(MEMBRO).texto("agenda cancela a Maria");
		postar("atend-a", m);
		assentar();
		long tentativas = sendTexts();
		postar("atend-a", m);
		assentar();
		assertThat(sendTexts()).as("incerta nunca reenvia").isEqualTo(tentativas);
		assertThat(tentativas).isEqualTo(1);
		assertThat(chamadas()).hasSize(2);
		assertThat(jdbc.sql("SELECT situacao FROM agenda_compromisso WHERE id = 60").query(String.class).single()).isEqualTo("cancelado");
		assertThat(comandos()).isEqualTo(1);
	}

	@Test
	void evolution_com_resposta_invalida_ou_recusada_nao_derruba_o_webhook_nem_reenvia() {
		for (String modo : new String[]{"nao_json", "400", "sem_key_id", "key_vazio"}) {
			evo.falhar("sendtext", modo);
			roteiro(ferramenta("responder", resp("ok " + modo, false)));
			long antes = sendTexts();
			equipeDiz("agenda hoje " + modo);
			assertThat(sendTexts() - antes).as("modo " + modo).isEqualTo(1);
		}
		assertThat(comandos()).isEqualTo(4);
	}

	// ---------- modelo fora do ar ----------

	@Test
	void modelo_com_500_texto_solto_corte_ou_duas_ferramentas_vira_a_resposta_fixa_uma_vez() {
		PonteDasFalsas.Nuvem[] falhas = {PonteDasFalsas.Nuvem.erro(500), PonteDasFalsas.Nuvem.texto("Claro! Cancelei tudo."),
				PonteDasFalsas.Nuvem.corpoCru(200, "isto não é json"),
				PonteDasFalsas.Nuvem.maxTokens(Map.of("texto", "x", "pergunta", false)),
				PonteDasFalsas.Nuvem.duasFerramentas(Map.of("texto", "a", "pergunta", false), Map.of("texto", "b", "pergunta", false))};
		int n = 0;
		for (PonteDasFalsas.Nuvem falha : falhas) {
			PonteDasFalsas.nuvemPadrao(falha);
			roteiro(falha, falha, falha);
			equipeDiz("agenda hoje " + n++);
			assertThat(aoGrupo()).hasSize(n);
			assertThat(aoGrupo().getLast()).isEqualTo(TextosDoGrupo.FALHA);
			assertThat(desfechoDoUltimo()).isIn("erro", "fora_do_contrato");
		}
	}

	@Test
	void responder_fora_do_contrato_texto_de_601_pergunta_nao_booleana_ou_campo_extra_vira_falha() {
		Object[][] casos = {{"x".repeat(601), false}, {"", false}, {"   ", false}, {"ok", "true"}};
		int n = 0;
		for (Object[] c : casos) {
			roteiro(ferramenta("responder", Map.of("texto", c[0], "pergunta", c[1])));
			equipeDiz("agenda hoje " + n++);
			assertThat(aoGrupo().getLast()).as("caso " + n).isEqualTo(TextosDoGrupo.FALHA);
			assertThat(desfechoDoUltimo()).isEqualTo("fora_do_contrato");
		}
		roteiro(ferramenta("responder", Map.of("texto", "ok", "pergunta", false, "extra", "x")));
		equipeDiz("agenda hoje extra");
		assertThat(aoGrupo().getLast()).isEqualTo(TextosDoGrupo.FALHA);
		roteiro(ferramenta("agenda_inventada", Map.of("x", 1)));
		equipeDiz("agenda hoje inventada");
		assertThat(aoGrupo().getLast()).isEqualTo(TextosDoGrupo.FALHA);
	}

	@Test
	void ferramenta_com_argumentos_de_tipo_errado_nao_estoura_e_nao_escreve() {
		long id = marcadoNaSegunda(60, "Maria");
		roteiro(ferramenta("agenda_cancelar", Map.of("compromisso_id", "60")), ferramenta("agenda_cancelar", Map.of("compromisso_id", -1)),
				ferramenta("agenda_cancelar", Map.of("compromisso_id", Long.MAX_VALUE)), ferramenta("agenda_cancelar", Map.of("compromisso_id", 1.5)),
				ferramenta("responder", resp("ok", false)));
		equipeDiz("agenda cancela");
		assertThat(jdbc.sql("SELECT situacao FROM agenda_compromisso WHERE id = " + id).query(String.class).single()).isEqualTo("marcado");
		assertThat(aoGrupo()).hasSize(1);
		assertThat(log.tudo()).doesNotContain("falha no comando");
	}

	// ---------- resumo da manhã ----------

	@Test
	void resumo_com_duas_instancias_simultaneas_sai_uma_vez_no_grupo_e_uma_no_dono() throws Exception {
		semearAg("INSERT INTO agenda_numero (numero_id, agenda_id) VALUES (" + numB + ", 1)");
		config(numB, "grupo_interno_jid", GRUPO_INTERNO);
		telefones.adicionar(DONO, null);
		marcadoNaSegunda(70, "Maria");
		agora(19, 8, 30, 0);
		var pool = Executors.newFixedThreadPool(2);
		try {
			var barreira = new CyclicBarrier(2);
			var futuros = new ArrayList<Future<Integer>>();
			for (int i = 0; i < 2; i++) {
				futuros.add(pool.submit(() -> {
					barreira.await();
					return resumo.voltarEmCadaCliente();
				}));
			}
			int total = 0;
			for (var f : futuros) {
				total += f.get();
			}
			assertThat(total).as("grupo + dono, uma vez cada").isEqualTo(2);
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(aoGrupo()).hasSize(1);
		assertThat(aoDono()).hasSize(1);
		assertThat(resumo.voltarEmCadaCliente()).isZero();
	}

	@Test
	void resumo_virada_de_dia_no_fuso_da_agenda_e_um_por_dia() {
		marcadoNaSegunda(70, "Maria");
		agora(19, 7, 40, 0);
		assertThat(resumo.voltar()).isEqualTo(1);
		// segunda 23:40 em SP (já terça em UTC): passada a hora e o teto: nada
		relogio.definir(Instant.parse("2026-10-20T02:40:00Z"));
		assertThat(resumo.voltar()).as("23:40 de segunda em SP").isZero();
		// terça 07:20 em SP (10:20Z): ainda antes de 07:30
		relogio.definir(Instant.parse("2026-10-20T10:20:00Z"));
		assertThat(resumo.voltar()).isZero();
		// terça 07:40 em SP: o do novo dia sai, uma vez
		relogio.definir(Instant.parse("2026-10-20T10:40:00Z"));
		assertThat(resumo.voltar()).isEqualTo(1);
		assertThat(resumo.voltar()).isZero();
		assertThat(aoGrupo()).hasSize(2);
		assertThat(aoGrupo().getLast()).contains("Terça");
	}

	@Test
	void resumo_teto_de_2_horas_para_hora_normal() {
		marcadoNaSegunda(70, "Maria");
		agora(19, 9, 29, 59);
		assertThat(resumo.voltar()).as("dentro das 2 h").isEqualTo(1);
		semearAg("DELETE FROM agenda_aviso_do_dia");
		agora(19, 9, 30, 1);
		assertThat(resumo.voltar()).as("passou de 2 h").isZero();
	}

	@Test
	void resumo_com_hora_configurada_a_noite_ainda_sai_dentro_das_2_horas() {
		marcadoNaSegunda(70, "Maria");
		avisos.salvar(null, "22:30");
		agora(19, 22, 40, 0);
		assertThat(resumo.voltar()).as("22:40 com resumo_hora 22:30 (teto até 00:30 do dia seguinte)").isEqualTo(1);
	}

	@Test
	void resumo_com_hora_23_30_ainda_sai_as_23_40() {
		marcadoNaSegunda(70, "Maria");
		avisos.salvar(null, "23:30");
		agora(19, 23, 40, 0);
		assertThat(resumo.voltar()).as("o teto de 2 h não pode virar a meia-noite e matar o resumo").isEqualTo(1);
	}

	// ---------- janela do dono ----------

	@Test
	void dono_nunca_recebe_aviso_fora_de_08_a_20() {
		telefones.adicionar(DONO, null);
		long c = marcadoNaSegunda(90, "Maria");
		long e1 = evento(c);
		long e2 = evento(c);
		long e3 = evento(c);
		long e4 = evento(c);
		long e5 = evento(c);
		agora(16, 7, 59, 59);
		grupoAviso.avisarSe("marcado_ia", e1, numA, "e1 7:59:59");
		assertThat(aoDono()).isEmpty();
		agora(16, 8, 0, 0);
		grupoAviso.avisarSe("marcado_ia", e2, numA, "e2 8:00");
		assertThat(aoDono()).containsExactly("e2 8:00");
		agora(16, 19, 59, 59);
		grupoAviso.avisarSe("marcado_ia", e3, numA, "e3 19:59:59");
		assertThat(aoDono()).hasSize(2);
		agora(16, 20, 0, 0);
		grupoAviso.avisarSe("marcado_ia", e4, numA, "e4 20:00");
		assertThat(aoDono()).as("20:00 já é fora da janela").hasSize(2);
		agora(16, 20, 0, 1);
		grupoAviso.avisarSe("marcado_ia", e5, numA, "e5 20:00:01");
		assertThat(aoDono()).hasSize(2);
		agora(16, 3, 0, 0);
		grupoAviso.avisarSe("marcado_ia", evento(c), numA, "madrugada");
		assertThat(aoDono()).hasSize(2);
	}

	@Test
	void dono_com_numero_do_envio_desconectado_ou_evolution_500_nao_estoura() {
		telefones.adicionar(DONO, null);
		long c = marcadoNaSegunda(90, "Maria");
		evo.falhar("sendtext", "500");
		grupoAviso.avisarSe("marcado_ia", evento(c), numA, "com a Evolution fora");
		assertThat(log.tudo()).doesNotContain(DONO);
		assertThat(aoDono()).hasSize(1);
		long antes = sendTexts();
		grupoAviso.avisarSe("marcado_ia", evento(c), numA, "outro evento");
		assertThat(sendTexts()).isGreaterThan(antes);
	}

	@Test
	void log_do_resumo_e_dos_avisos_nao_tem_telefone_do_dono_nem_nome_de_contato() {
		telefones.adicionar(DONO, null);
		marcadoNaSegunda(70, "Zuleide-Secreta");
		agora(19, 8, 30, 0);
		assertThat(resumo.voltar()).isEqualTo(2);
		assertThat(log.tudo()).doesNotContain(DONO).doesNotContain("Zuleide-Secreta");
	}
}
