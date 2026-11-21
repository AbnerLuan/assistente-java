package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * CA12.18: realertas (transferencia.py:250-342). Cadência por alerta_sem_resposta_min, no máximo 2, nunca colados;
 * alertas_enviados sobe ANTES do envio com o evento aviso_equipe; o atendente cancela; retomar_depois_da_queda.
 *
 * <p>
 * Divergência spec x Python (o Python manda): a spec escreve "um realerta aos 20 min e outro aos 30 min de espera"; o Python
 * (test_ca07_4_realerta_apos_o_prazo_e_o_dobro_e_nenhum_depois) dá o realerta aos 10 min e o outro aos 20 min (espera >=
 * prazo x (alertas_enviados + 1)). Estes testes seguem o Python.
 */
@Timeout(240)
class RealertasTest extends BaseDoAtendimento {

	private static final String MOTIVO = "cliente quer cancelar o pedido";

	private long transferenciaComAviso(String jid, String nome, int alertaMin) {
		config(numA, "grupo_interno_jid", GRUPO_INTERNO, "alerta_sem_resposta_min", alertaMin);
		postar("atend-a", msg(jid).texto("quero cancelar").push(nome));
		esperarMensagens(numA, jid, 1);
		long c = conversaId(numA, jid);
		assertThat(estado.transferir(c, MOTIVO, "ia")).isTrue();
		assertThat(transferencias.avisar(c, null, null)).isTrue();
		return c;
	}

	private List<String> aoGrupo() {
		return envios().stream().filter(e -> e.number().equals(GRUPO_INTERNO)).map(Enviado::text).toList();
	}

	private void passar(long minutos, long segundos) {
		relogio.avancar(Duration.ofMinutes(minutos).plusSeconds(segundos));
	}

	// port: test_spec07_transferencia_alertas.py::test_ca07_4_realerta_apos_o_prazo_e_o_dobro_e_nenhum_depois
	@Test
	void ca12_18_realerta_aos_10_e_aos_20_min_e_nenhum_depois_sempre_pela_instancia_do_numero() {
		long c = transferenciaComAviso(CLI, "Maria", 10);
		assertThat(aoGrupo()).hasSize(1);
		passar(9, 59);
		assertThat(realertas.realertar()).isZero();
		passar(0, 1);
		assertThat(realertas.realertar()).isEqualTo(1);
		assertThat(aoGrupo().get(1)).startsWith("⏰ Ainda aguardando (há 10 min)\n🔔 Cliente aguardando atendimento\n").contains("Motivo: " + MOTIVO);
		assertThat(num(linhaDe(c).get("alertas_enviados"))).isEqualTo(1);
		passar(9, 0);
		assertThat(realertas.realertar()).isZero();
		passar(1, 0);
		assertThat(realertas.realertar()).isEqualTo(1);
		assertThat(aoGrupo().get(2)).startsWith("⏰ Ainda aguardando (há 20 min)\n");
		assertThat(num(linhaDe(c).get("alertas_enviados"))).isEqualTo(2);
		for (int i = 0; i < 5; i++) {
			passar(30, 0);
			assertThat(realertas.realertar()).isZero();
		}
		assertThat(aoGrupo()).hasSize(3);
		assertThat(todosOsEnvios().stream().filter(e -> e.number().equals(GRUPO_INTERNO)).map(Enviado::instancia).distinct().toList())
			.containsExactly("atend-a");
	}

	@Test
	void ca12_18_a_espera_no_texto_e_o_inteiro_truncado_e_o_prazo_e_o_configurado() {
		transferenciaComAviso(CLI, "Maria", 5);
		passar(5, 59);
		assertThat(realertas.realertar()).isEqualTo(1);
		assertThat(aoGrupo().get(1)).startsWith("⏰ Ainda aguardando (há 5 min)\n");
		passar(4, 1);
		assertThat(realertas.realertar()).as("só 4 min desde o último aviso: nunca colados").isZero();
		passar(1, 0);
		assertThat(realertas.realertar()).isEqualTo(1);
		assertThat(aoGrupo().get(2)).startsWith("⏰ Ainda aguardando (há 11 min)\n");
	}

	// port: test_spec07_transferencia_alertas.py::test_v1_realerta_grava_o_evento_da_cadencia
	@Test
	void ca12_18_o_contador_sobe_junto_com_o_evento_aviso_equipe_de_origem_sistema() {
		long c = transferenciaComAviso(CLI, "Maria", 10);
		passar(10, 0);
		realertas.realertar();
		var ev = eventos(c).getLast();
		assertThat(ev.get("tipo")).isEqualTo("aviso_equipe");
		assertThat(ev.get("origem")).isEqualTo("sistema");
		assertThat(ev.get("dados_json")).isEqualTo("{\"realerta\": 1, \"espera_min\": 10}");
		assertThat(ev.get("criado_em")).isEqualTo("2026-10-12T10:10:00");
	}

	// port: test_spec07_transferencia_alertas.py::test_realerta_contagem_persiste_no_reinicio
	@Test
	void ca12_18_a_contagem_persiste_no_banco_uma_segunda_passada_no_mesmo_minuto_nao_repete() {
		long c = transferenciaComAviso(CLI, "Maria", 10);
		passar(10, 0);
		assertThat(realertas.realertar()).isEqualTo(1);
		assertThat(realertas.realertar()).isZero();
		assertThat(realertas.realertar()).isZero();
		assertThat(num(linhaDe(c).get("alertas_enviados"))).isEqualTo(1);
		assertThat(aoGrupo()).hasSize(2);
	}

	// port: test_spec07_transferencia_alertas.py::test_realerta_marca_antes_de_enviar_cancelado_no_meio_nao_duplica
	@Test
	void ca12_18_alertas_enviados_sobe_antes_do_envio_com_o_evento_ja_gravado() {
		long c = transferenciaComAviso(CLI, "Maria", 10);
		passar(10, 0);
		var vistos = new CopyOnWriteArrayList<String>();
		evo.antesDeResponderSendText((p, id) -> {
			vistos.add(num(linhaDe(c).get("alertas_enviados")) + "/" + eventos(c).stream().filter(e -> "aviso_equipe".equals(e.get("tipo"))).count());
		});
		assertThat(realertas.realertar()).isEqualTo(1);
		assertThat(vistos).as("durante o POST: contador já em 1 e evento já gravado").containsExactly("1/1");
	}

	// port: test_spec07_transferencia_alertas.py::test_realerta_com_envio_falhando_nao_repete
	@Test
	void ca12_18_o_envio_que_falha_nao_devolve_a_contagem_e_nao_se_repete() {
		long c = transferenciaComAviso(CLI, "Maria", 10);
		passar(10, 0);
		evo.falhar("sendtext", "500");
		assertThat(realertas.realertar()).isZero();
		assertThat(log.tem("ERROR", "não saiu")).as(log.tudo()).isTrue();
		assertThat(num(linhaDe(c).get("alertas_enviados"))).isEqualTo(1);
		// A Evolution falsa registra também o POST que respondeu 500: 1 aviso que saiu + 1 tentativa que falhou.
		assertThat(aoGrupo()).as("o aviso original e a tentativa que falhou").hasSize(2);
		assertThat(enviadasRegistradas(numA)).as("só o aviso original foi confirmado").hasSize(1);
		evo.curar("sendtext");
		assertThat(realertas.realertar()).isZero();
		assertThat(aoGrupo()).as("não se repete depois de curar").hasSize(2);
		assertThat(enviadasRegistradas(numA)).hasSize(1);
	}

	// port: test_qa_spec07_alertas.py::test_qa_atendente_durante_o_envio_do_aviso_seguinte_nao_realerta
	@Test
	void ca12_18_o_atendente_entre_a_leitura_e_o_envio_cancela_o_realerta() throws Exception {
		long c = transferenciaComAviso(CLI, "Maria", 10);
		passar(10, 0);
		var segurando = new CountDownLatch(1);
		var soltar = new CountDownLatch(1);
		var t = new Thread(() -> locks.comLock(numA, GRUPO_INTERNO, () -> {
			segurando.countDown();
			try {
				soltar.await(20, TimeUnit.SECONDS);
			}
			catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			return null;
		}));
		t.start();
		assertThat(segurando.await(10, TimeUnit.SECONDS)).isTrue();
		var resultado = new java.util.concurrent.atomic.AtomicReference<Object>();
		var passada = new Thread(() -> resultado.set(realertas.realertar()));
		passada.start();
		esperarAte(() -> num(linhaDe(c).get("alertas_enviados")) == 1, 10);
		atendenteDiz("cheguei");
		esperarMensagens(numA, CLI, 2);
		soltar.countDown();
		passada.join(15_000);
		t.join(15_000);
		assertThat(((Number) resultado.get()).intValue()).isZero();
		assertThat(aoGrupo()).as("só o aviso original").hasSize(1);
		assertThat(linhaDe(c).get("aguardando_humano_desde")).isNull();
	}

	// port: test_spec07_transferencia_alertas.py::test_ca07_5_atendente_responde_e_os_realertas_param
	@Test
	void ca12_18_o_atendente_respondendo_para_os_realertas() {
		long c = transferenciaComAviso(CLI, "Maria", 10);
		passar(10, 0);
		assertThat(realertas.realertar()).isEqualTo(1);
		atendenteDiz("Oi Maria, me passa o número do pedido?");
		esperarMensagens(numA, CLI, 2);
		assertThat(linhaDe(c).get("aguardando_humano_desde")).isNull();
		assertThat(num(linhaDe(c).get("alertas_enviados"))).isZero();
		for (int i = 0; i < 4; i++) {
			passar(15, 0);
			assertThat(realertas.realertar()).isZero();
		}
		assertThat(aoGrupo()).hasSize(2);
		assertThat(configs.temConversaAguardando(numA)).isFalse();
	}

	// port: test_spec07_transferencia_alertas.py::test_volta_a_ia_com_aguardando_para_os_realertas / test_conversa_silenciada_nao_recebe_realerta
	@Test
	void ca12_18_voltar_a_ia_ou_silenciar_encerra_a_espera_e_nao_realerta() {
		long a = transferenciaComAviso(CLI, "Maria", 10);
		estado.mudarEstado(a, "ia", "painel");
		passar(30, 0);
		assertThat(realertas.realertar()).isZero();
		assertThat(aoGrupo()).hasSize(1);
		long b = semearConversa(numA, CLI2, "Pedro", "ia");
		estado.transferir(b, "x", "ia");
		transferencias.avisar(b, null, null);
		bloqueios.bloquear(numA, CLI2, null);
		passar(30, 0);
		assertThat(realertas.realertar()).isZero();
		assertThat(aoGrupo()).hasSize(2);
	}

	// port: test_spec07_transferencia_alertas.py::test_ca07_3 (sem grupo, os realertas não fazem nada)
	@Test
	void ca12_18_sem_grupo_configurado_nada_sai_e_a_contagem_nao_sobe() {
		postar("atend-a", msg(CLI).texto("oi").push("Maria"));
		esperarMensagens(numA, CLI, 1);
		long c = conversaId(numA, CLI);
		estado.transferir(c, MOTIVO, "ia");
		passar(60, 0);
		assertThat(realertas.realertar()).isZero();
		assertThat(envios()).isEmpty();
		assertThat(num(linhaDe(c).get("alertas_enviados"))).isZero();
	}

	// port: test_qa_spec07_alertas.py::test_qa_dois_realertar_concorrentes_nao_duplicam
	@Test
	void ca12_18_dois_realertar_concorrentes_nao_duplicam() {
		long c = transferenciaComAviso(CLI, "Maria", 10);
		passar(10, 0);
		List<Callable<Object>> tarefas = new ArrayList<>();
		for (int i = 0; i < 6; i++) {
			tarefas.add(() -> realertas.realertar());
		}
		var resultados = emParalelo(tarefas);
		int total = resultados.stream().mapToInt(o -> ((Number) o).intValue()).sum();
		assertThat(total).isEqualTo(1);
		assertThat(aoGrupo()).hasSize(2);
		assertThat(num(linhaDe(c).get("alertas_enviados"))).isEqualTo(1);
		assertThat(eventos(c).stream().filter(e -> "aviso_equipe".equals(e.get("tipo"))).count()).isEqualTo(1);
	}

	// port: test_qa_spec07_alertas.py::test_qa_realertas_sempre_espacados_pelo_prazo
	@Test
	void ca12_18_entre_dois_avisos_passa_pelo_menos_o_prazo_andando_de_minuto_em_minuto() {
		long c = transferenciaComAviso(CLI, "Maria", 10);
		var momentos = new ArrayList<String>();
		momentos.add("2026-10-12T10:00:00");
		for (int i = 0; i < 60; i++) {
			passar(1, 0);
			int antes = aoGrupo().size();
			realertas.realertar();
			if (aoGrupo().size() > antes) {
				momentos.add(java.time.LocalDateTime.ofInstant(relogio.instant(), br.com.confirmia.assistente.nucleo.RelogioDeTeste.ZONA)
					.withNano(0).toString());
			}
		}
		assertThat(momentos).hasSize(3);
		assertThat(java.time.Duration.between(java.time.LocalDateTime.parse(momentos.get(0)), java.time.LocalDateTime.parse(momentos.get(1))).toMinutes())
			.isGreaterThanOrEqualTo(10);
		assertThat(java.time.Duration.between(java.time.LocalDateTime.parse(momentos.get(1)), java.time.LocalDateTime.parse(momentos.get(2))).toMinutes())
			.isGreaterThanOrEqualTo(10);
		assertThat(num(linhaDe(c).get("alertas_enviados"))).isEqualTo(2);
	}

	// port: test_qa_spec07_alertas.py::test_qa_dois_clientes_transferidos_no_mesmo_ciclo
	@Test
	void ca12_18_dois_clientes_aguardando_cada_um_com_o_seu_realerta_e_so_os_seus_dados() {
		transferenciaComAviso(CLI, "Maria", 10);
		postar("atend-a", msg(CLI2).texto("segredo do Pedro").push("Pedro"));
		esperarMensagens(numA, CLI2, 1);
		long c2 = conversaId(numA, CLI2);
		estado.transferir(c2, "outro motivo", "ia");
		transferencias.avisar(c2, null, null);
		passar(10, 0);
		assertThat(realertas.realertar()).isEqualTo(2);
		var realertas2 = aoGrupo().stream().filter(t -> t.startsWith("⏰")).toList();
		assertThat(realertas2).hasSize(2);
		assertThat(realertas2.stream().filter(t -> t.contains("Maria") && !t.contains("Pedro")).count()).isEqualTo(1);
		assertThat(realertas2.stream().filter(t -> t.contains("Pedro") && t.contains("segredo do Pedro") && !t.contains("Maria")).count()).isEqualTo(1);
	}

	@Test
	void ca12_18_o_numero_sem_grupo_nao_realerta_no_grupo_do_outro() {
		config(numB, "grupo_interno_jid", GRUPO_INTERNO, "alerta_sem_resposta_min", 10);
		postar("atend-a", msg(CLI).texto("oi").push("Maria"));
		esperarMensagens(numA, CLI, 1);
		estado.transferir(conversaId(numA, CLI), MOTIVO, "ia");
		passar(30, 0);
		assertThat(realertas.realertar()).isZero();
		assertThat(envios()).isEmpty();
	}

	// ---- retomar_depois_da_queda ----

	// port: test_spec07_transferencia_alertas.py::test_v1_queda_longa_recomeca_a_cadencia_da_subida
	@Test
	void ca12_18_retomar_depois_da_queda_grava_avisos_retomados_e_a_cadencia_recomeca_da_subida() {
		long c = transferenciaComAviso(CLI, "Maria", 10);
		passar(180, 0);
		assertThat(num(realertas.retomarDepoisDaQueda("2026-10-12T13:00:00", "2026-10-12T10:00:00"))).isEqualTo(1);
		var ev = eventos(c).getLast();
		assertThat(ev.get("tipo")).isEqualTo("avisos_retomados");
		assertThat(ev.get("origem")).isEqualTo("sistema");
		assertThat(ev.get("dados_json")).isEqualTo("{\"fora_desde\": \"2026-10-12T10:00:00\"}");
		assertThat(ev.get("criado_em")).isEqualTo("2026-10-12T13:00:00");
		assertThat(log.tem("INFO", "Atendimento: realertas de 1 conversa(s) aguardando recomeçam a contar da subida")).as(log.tudo()).isTrue();
		passar(9, 0);
		assertThat(realertas.realertar()).isZero();
		passar(1, 0);
		assertThat(realertas.realertar()).isEqualTo(1);
		assertThat(aoGrupo().getLast()).startsWith("⏰ Ainda aguardando (há 190 min)");
		passar(9, 0);
		assertThat(realertas.realertar()).isZero();
		passar(1, 0);
		assertThat(realertas.realertar()).isEqualTo(1);
		assertThat(num(linhaDe(c).get("alertas_enviados"))).isEqualTo(2);
	}

	@Test
	void ca12_18_retomar_so_conta_conversas_aguardando_com_menos_de_2_realertas_e_aceita_vivo_em_nulo() {
		long a = transferenciaComAviso(CLI, "Maria", 10);
		long b = semearConversa(numA, CLI2, "Pedro", "ia");
		estado.transferir(b, "x", "ia");
		jdbc.sql("UPDATE atendimento_conversa SET alertas_enviados = 2 WHERE conversa_id = ?").param(b).update();
		long c = semearConversa(numA, CLI3, "Ana", "humano");
		assertThat(num(realertas.retomarDepoisDaQueda("2026-10-12T12:00:00", null))).isEqualTo(1);
		assertThat(eventos(a).getLast().get("dados_json")).isEqualTo("{\"fora_desde\": null}");
		assertThat(eventos(b).stream().filter(e -> "avisos_retomados".equals(e.get("tipo")))).isEmpty();
		assertThat(eventos(c)).isEmpty();
		assertThat(num(realertas.retomarDepoisDaQueda("2026-10-12T12:00:00", null))).as("de novo: mais um evento").isEqualTo(1);
	}

	@Test
	void ca12_18_sem_ninguem_aguardando_a_retomada_devolve_zero_e_nao_loga() {
		assertThat(num(realertas.retomarDepoisDaQueda("2026-10-12T12:00:00", null))).isZero();
		assertThat(log.tem("INFO", "recomeçam a contar da subida")).isFalse();
	}
}
