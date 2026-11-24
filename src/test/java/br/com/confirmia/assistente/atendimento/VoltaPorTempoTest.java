package br.com.confirmia.assistente.atendimento;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * CA12.13: a volta à IA por tempo (estado.py:194-220) e a atomicidade da D6 (voltar_por_timeout com um mudar_estado no meio
 * não grava dois eventos).
 */
@Timeout(240)
class VoltaPorTempoTest extends BaseDoAtendimento {

	/** Cliente fala, atendente responde, e o relógio anda {@code minutos}. */
	private long humanoHa(int minutos, int retorno) {
		config(numA, "retorno_ia_min", retorno);
		clienteDiz("oi");
		esperarMensagens(numA, CLI, 1);
		atendenteDiz("oi, sou o atendente");
		esperarMensagens(numA, CLI, 2);
		assertThat(estadoDe(numA, CLI)).isEqualTo("humano");
		relogio.avancar(Duration.ofMinutes(minutos));
		return conversaId(numA, CLI);
	}

	private void clientePergunta(int n) {
		postar("atend-a", msg(CLI).texto("?"));
		esperarMensagens(numA, CLI, n);
		// a mensagem já está gravada, mas o estado muda depois, ainda sob o lock da conversa: espera o tratamento acabar
		esperarAte(() -> locks.quantos() == 0, 15);
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_6_com_31_min_volta_para_a_ia
	@Test
	void ca12_13_com_31_min_volta_com_o_evento_de_timeout_e_nada_e_enviado() {
		long c = humanoHa(31, 30);
		clientePergunta(3);
		assertThat(estadoDe(numA, CLI)).isEqualTo("ia");
		var ev = eventos(c).getLast();
		assertThat(ev.get("tipo")).isEqualTo("estado_alterado");
		assertThat(ev.get("de")).isEqualTo("humano");
		assertThat(ev.get("para")).isEqualTo("ia");
		assertThat(ev.get("origem")).isEqualTo("timeout");
		assertThat(ev.get("dados_json")).isEqualTo("{\"retorno_ia_min\": 30}");
		assertThat(log.tem("INFO", "Atendimento: conversa " + c + " voltou para a IA (sem o atendente há 30 min)")).as(log.tudo()).isTrue();
		assertThat(envios()).isEmpty();
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_6_com_30_min_exatos_volta
	@Test
	void ca12_13_com_30_min_exatos_volta() {
		humanoHa(30, 30);
		clientePergunta(3);
		assertThat(estadoDe(numA, CLI)).isEqualTo("ia");
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_6_com_29_min_continua_humano
	@Test
	void ca12_13_com_29_min_continua_humano_sem_evento_de_timeout() {
		long c = humanoHa(29, 30);
		clientePergunta(3);
		assertThat(estadoDe(numA, CLI)).isEqualTo("humano");
		assertThat(eventos(c)).hasSize(1);
		assertThat(linhaDe(c).get("responder_em")).isNull();
	}

	@Test
	void ca12_13_com_29_min_e_59_s_continua_e_com_30_min_e_0_s_volta_segundo_a_segundo() {
		long c = humanoHa(29, 30);
		relogio.avancar(Duration.ofSeconds(59));
		clientePergunta(3);
		assertThat(estadoDe(numA, CLI)).isEqualTo("humano");
		relogio.avancar(Duration.ofSeconds(1));
		clientePergunta(4);
		assertThat(estadoDe(numA, CLI)).isEqualTo("ia");
		assertThat(eventos(c).getLast().get("origem")).isEqualTo("timeout");
	}

	@Test
	void ca12_13_o_retorno_usa_o_valor_configurado() {
		humanoHa(6, 5);
		clientePergunta(3);
		assertThat(estadoDe(numA, CLI)).isEqualTo("ia");
		assertThat(eventos(conversaId(numA, CLI)).getLast().get("dados_json")).isEqualTo("{\"retorno_ia_min\": 5}");
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_6_aguardando_humano_nao_volta
	@Test
	void ca12_13_com_aguardando_humano_desde_nao_volta() {
		long c = humanoHa(0, 30);
		aguardando(c, "2026-10-12T10:00:00", "cancelamento", 0);
		relogio.avancar(Duration.ofHours(3));
		clientePergunta(3);
		assertThat(estadoDe(numA, CLI)).isEqualTo("humano");
		assertThat(linhaDe(c).get("aguardando_humano_desde")).isNotNull();
	}

	// port: test_spec06_ia_respondendo.py::test_ca06_6_painel_passando_para_humano_conta_como_referencia
	@Test
	void ca12_13_a_passagem_para_humano_pelo_painel_conta_como_referencia() {
		long c = humanoHa(0, 30);
		estado.mudarEstado(c, "ia", "painel");
		relogio.avancar(Duration.ofHours(2));
		estado.mudarEstado(c, "humano", "painel");
		relogio.avancar(Duration.ofMinutes(5));
		clientePergunta(3);
		assertThat(estadoDe(numA, CLI)).isEqualTo("humano");
		relogio.avancar(Duration.ofMinutes(25));
		clientePergunta(4);
		assertThat(estadoDe(numA, CLI)).as("30 min depois da passagem pelo painel").isEqualTo("ia");
	}

	@Test
	void ca12_13_a_referencia_e_a_maior_entre_o_ultimo_humano_e_o_ultimo_evento_para_humano() {
		long c = humanoHa(0, 30);
		// evento para humano mais antigo que a mensagem do atendente: vale a mensagem
		jdbc.sql("UPDATE atendimento_evento SET criado_em = '2026-10-12T08:00:00' WHERE conversa_id = ?").param(c).update();
		relogio.avancar(Duration.ofMinutes(31));
		assertThat(estado.voltarPorTimeout(c, configs.config(numA))).isTrue();
	}

	// port: test_spec06_ia_respondendo.py::test_timeout_nao_mexe_em_silenciada
	@Test
	void ca12_13_silenciada_nao_volta() {
		config(numA, "retorno_ia_min", 1);
		clienteDiz("oi");
		esperarMensagens(numA, CLI, 1);
		long c = conversaId(numA, CLI);
		estado.mudarEstado(c, "silenciada", "painel");
		relogio.avancar(Duration.ofHours(2));
		clientePergunta(2);
		assertThat(estadoDe(numA, CLI)).isEqualTo("silenciada");
		assertThat(estado.voltarPorTimeout(c, configs.config(numA))).isFalse();
	}

	@Test
	void ca12_13_estado_ia_ou_conversa_sem_linha_nao_volta_nem_lanca() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		assertThat(estado.voltarPorTimeout(c, configs.config(numA))).isFalse();
		assertThat(estado.voltarPorTimeout(987_654, configs.config(numA))).isFalse();
		long sem = semearConversa(numA, CLI2, "Pedro", "humano");
		assertThat(estado.voltarPorTimeout(sem, configs.config(numA))).as("humano sem referência nenhuma").isFalse();
	}

	@Test
	void ca12_13_o_timeout_vale_mesmo_com_o_modo_desligado() {
		humanoHa(31, 30);
		assertThat(configs.config(numA)).isNotNull();
		clientePergunta(3);
		assertThat(estadoDe(numA, CLI)).isEqualTo("ia");
	}

	@Test
	void ca12_13_o_timeout_de_um_numero_nao_mexe_na_conversa_do_mesmo_cliente_no_outro() {
		humanoHa(31, 30);
		long b = semearConversa(numB, CLI, "Maria", "humano");
		semearEvento(b, "estado_alterado", "ia", "humano", "painel", "{}", "2026-10-12T09:00:00");
		clientePergunta(3);
		assertThat(estadoDe(numA, CLI)).isEqualTo("ia");
		assertThat(estadoDe(numB, CLI)).isEqualTo("humano");
	}

	// ---- D6: atomicidade (uma transação por função) ----

	// novo: a atomicidade da D6
	@RepeatedTest(15)
	void ca12_13_voltar_por_timeout_com_um_mudar_estado_no_meio_nao_grava_dois_eventos() {
		long c = semearConversa(numA, "55" + (1000000000L + (long) (Math.random() * 8_000_000_000L)) + SUFIXO, "Maria", "humano");
		jdbc.sql("UPDATE atendimento_conversa SET ultimo_humano_em = '2026-10-12T09:00:00' WHERE conversa_id = ?").param(c).update();
		var cfg = configs.config(numA);
		List<Callable<Object>> tarefas = new ArrayList<>();
		for (int i = 0; i < 3; i++) {
			tarefas.add(() -> estado.voltarPorTimeout(c, cfg));
			tarefas.add(() -> estado.mudarEstado(c, "ia", "painel"));
		}
		emParalelo(tarefas);
		var paraIa = eventos(c).stream().filter(e -> "ia".equals(e.get("para"))).toList();
		assertThat(paraIa).as("uma só transição humano -> ia").hasSize(1);
		assertThat(estadoDe(numA, (String) jdbc.sql("SELECT jid FROM conversa WHERE id = ?").param(c).query(String.class).single()))
				.isEqualTo("ia");
		assertThat(eventos(c)).hasSize(1);
	}
}
