package br.com.confirmia.assistente.atendimento.retomada;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/**
 * CAV.6 (tetos contra banimento: por dia, por hora, espaçamento, 6 por contato em 30 dias) e CAV.7 (freio por 3 falhas seguidas e por número
 * desconectado). A Evolution é a falsa: {@code falhar}/{@code sendTextDoDestino} dão o 400 e o 500 do sendText; nada sai de verdade.
 */
@TestPropertySource(properties = "assistente.retomada.ativo=true")
@Timeout(600)
class TetosEFreioDaRetomadaTest extends BaseDaRetomada {

	private static final LocalDateTime SEGUNDA_9H = LocalDateTime.of(2026, 10, 12, 9, 0);
	private static final LocalDateTime TERCA_0900 = LocalDateTime.of(2026, 10, 13, 9, 0);
	private static final LocalDateTime QUARTA_12H = LocalDateTime.of(2026, 10, 14, 12, 0);
	/** "Agora" dos testes cujas conversas vêm de {@code SEGUNDA_9H}: terça 17:00, 8 h depois de a 1ª tentativa vencer (a vencida há mais de 24 h é pulada, VR/revisão do PR 57). */
	private static final LocalDateTime TERCA_17H = LocalDateTime.of(2026, 10, 13, 17, 0);

	private List<String> jids(int n) {
		var l = new ArrayList<String>();
		for (int i = 0; i < n; i++) {
			l.add(jidN(10 + i));
		}
		return l;
	}

	private void conversas(int n, LocalDateTime ultimaDaIa) {
		for (String jid : jids(n)) {
			retomavel(numA, jid, ultimaDaIa);
		}
	}

	private long enviosPara(String jid) {
		return envios().stream().filter(e -> jid.equals(e.number()) || jid.replace(SUFIXO, "").equals(e.number())).count();
	}

	// ---------------- CAV.6: por dia ----------------

	@Test
	void cav6_1_31_conversas_vencem_no_mesmo_dia_saem_30_e_a_31a_sai_na_janela_seguinte() {
		conversas(31, SEGUNDA_9H);
		// todas vencem na terça 09:00 + sorteio (até 09:30); uma volta por minuto basta para o espaçamento de 45 s
		var terca = new java.util.TreeSet<>(grade(TERCA_0900, TERCA_0900.plusMinutes(75), Duration.ofMinutes(1)));
		terca.addAll(grade(TERCA_0900.plusMinutes(80), TERCA_0900.withHour(19), Duration.ofMinutes(20)));
		var saidasDaTerca = andarPor(terca);
		assertThat(saidasDaTerca).as("o teto de 30 por número por dia").hasSize(30);
		assertThat(envios()).hasSize(30);
		assertThat(new HashSet<>(envios().stream().map(Enviado::number).toList())).as("30 contatos diferentes").hasSize(30);
		assertThat(reservas()).isEqualTo(30);
		// a 31ª sai na janela seguinte (quarta), e só ela
		LocalDateTime quarta = TERCA_0900.plusDays(1);
		var saidasDaQuarta = andarPor(grade(quarta.minusMinutes(5), quarta.plusHours(3), Duration.ofMinutes(1)));
		assertThat(saidasDaQuarta).hasSize(1);
		assertThat(saidasDaQuarta.getFirst()).isAfterOrEqualTo(quarta);
		assertThat(envios()).hasSize(31);
		assertThat(new HashSet<>(envios().stream().map(Enviado::number).toList())).hasSize(31);
	}

	@Test
	void cav6_2_o_teto_por_dia_do_cliente_vem_da_coluna_retomadas_por_dia() {
		limite("retomadas_por_dia", 2);
		conversas(5, SEGUNDA_9H);
		var terca = andarPor(grade(TERCA_0900, TERCA_0900.plusHours(3), Duration.ofMinutes(1)));
		assertThat(terca).hasSize(2);
		var quarta = andarPor(grade(TERCA_0900.plusDays(1), TERCA_0900.plusDays(1).plusHours(3), Duration.ofMinutes(1)));
		assertThat(quarta).as("o teto vale por dia: mais dois no dia seguinte").hasSize(2);
	}

	@Test
	void cav6_3_teto_por_dia_zero_nada_sai_e_nada_e_cancelado_ao_subir_o_teto_sai() {
		limite("retomadas_por_dia", 0);
		conversas(2, SEGUNDA_9H);
		assertThat(andarPor(grade(TERCA_0900, TERCA_0900.plusHours(8), Duration.ofMinutes(30)))).isEmpty();
		assertThat(reservas()).isZero();
		limite("retomadas_por_dia", "NULL");
		relogio.definir(TERCA_0900.plusHours(9));
		assertThat(laco.voltar()).as("com a coluna nula vale o padrão (30)").isEqualTo(1);
	}

	@Test
	void cav6_4_o_teto_por_dia_e_por_numero_o_outro_numero_tem_o_seu() {
		limite("retomadas_por_dia", 1);
		ligarRetomada(numB, TENTATIVAS, "09:00", "19:00", "[\"seg\",\"ter\",\"qua\",\"qui\",\"sex\",\"sab\"]");
		retomavel(numA, jidN(10), SEGUNDA_9H);
		retomavel(numA, jidN(11), SEGUNDA_9H);
		retomavel(numB, jidN(12), SEGUNDA_9H);
		retomavel(numB, jidN(13), SEGUNDA_9H);
		var saidas = andarPor(grade(TERCA_0900, TERCA_0900.plusHours(3), Duration.ofMinutes(1)));
		assertThat(saidas).as("um por número").hasSize(2);
		assertThat(contar("retomada_envio r JOIN conversa c ON c.id = r.conversa_id", "c.numero_id = ?", numA)).isEqualTo(1);
		assertThat(contar("retomada_envio r JOIN conversa c ON c.id = r.conversa_id", "c.numero_id = ?", numB)).isEqualTo(1);
	}

	// ---------------- CAV.6: espaçamento 45 a 180 s ----------------

	@Test
	void cav6_5_entre_duas_retomadas_do_numero_passam_ao_menos_45_s_e_o_sorteio_e_pedido_de_45_a_180() {
		conversas(3, SEGUNDA_9H);
		relogio.definir(TERCA_17H);
		assertThat(laco.voltar()).isEqualTo(1);
		assertThat(sorteio.chamadas).extracting(c -> c.a() + "-" + c.b()).containsExactly("45-180");
		assertThat(doBanco("SELECT proximo_envio_em IS NOT NULL FROM retomada_config")).as("o espaçamento fica no banco, não em memória").isEqualTo("t");
		relogio.definir(TERCA_17H.plusSeconds(44));
		assertThat(laco.voltar()).as("44 s depois").isZero();
		relogio.definir(TERCA_17H.plusSeconds(45));
		assertThat(laco.voltar()).as("45 s depois").isEqualTo(1);
		assertThat(sorteio.chamadas).hasSize(2);
	}

	@Test
	void cav6_6_com_o_sorteio_no_extremo_180_a_proxima_so_sai_aos_180_s() {
		sorteio.intervalo = 180;
		conversas(2, SEGUNDA_9H);
		relogio.definir(TERCA_17H);
		assertThat(laco.voltar()).isEqualTo(1);
		relogio.definir(TERCA_17H.plusSeconds(179));
		assertThat(laco.voltar()).isZero();
		relogio.definir(TERCA_17H.plusSeconds(180));
		assertThat(laco.voltar()).isEqualTo(1);
	}

	@Test
	void cav6_7_o_espacamento_sobrevive_a_um_novo_laco_nao_ha_estado_em_memoria() {
		conversas(2, SEGUNDA_9H);
		relogio.definir(TERCA_17H);
		assertThat(laco.voltar()).isEqualTo(1);
		// "reinicia": outro caminho de chamada (o percurso dos clientes) na mesma hora: o espaço está no banco
		assertThat(br.com.confirmia.assistente.base.teste.ForaDoContexto.chamar(laco::voltarEmCadaCliente)).isZero();
		relogio.definir(TERCA_17H.plusSeconds(45));
		assertThat(br.com.confirmia.assistente.base.teste.ForaDoContexto.chamar(laco::voltarEmCadaCliente)).isEqualTo(1);
	}

	// ---------------- CAV.6: mensagens por hora do cliente ----------------

	@Test
	void cav6_8_no_teto_de_mensagens_por_hora_a_tentativa_e_adiada_e_nao_cancelada() {
		limite("mensagens_por_hora", 0);
		retomavel(CLI);
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isZero();
		assertThat(reservas()).as("adiada: nenhuma reserva nasceu e a tentativa 1 continua devida").isZero();
		assertThat(contar("aviso_de_limite", "")).as("o aviso do teto foi registrado").isEqualTo(1);
		limite("mensagens_por_hora", 200);
		assertThat(laco.voltar()).as("liberado o teto, é a mesma tentativa 1").isEqualTo(1);
		assertThat(textosEnviados()).containsExactly("Oi! Ainda posso te ajudar?");
		assertThat(contar("retomada_envio", "tentativa = 1")).isEqualTo(1);
	}

	@Test
	void cav6_9_o_teto_por_hora_conta_as_proprias_retomadas_e_libera_quando_a_hora_passa() {
		limite("mensagens_por_hora", 2);
		conversas(3, SEGUNDA_9H);
		relogio.definir(TERCA_17H);
		assertThat(laco.voltar()).isEqualTo(1);
		relogio.avancar(Duration.ofMinutes(1));
		assertThat(laco.voltar()).isEqualTo(1);
		relogio.avancar(Duration.ofMinutes(1));
		assertThat(laco.voltar()).as("duas mensagens na última hora: o teto é 2").isZero();
		relogio.avancar(Duration.ofMinutes(30));
		assertThat(laco.voltar()).isZero();
		relogio.avancar(Duration.ofMinutes(31));
		assertThat(laco.voltar()).as("a hora passou: a terceira sai").isEqualTo(1);
	}

	@Test
	void cav6_10_mensagens_de_outras_origens_na_ultima_hora_tambem_contam_no_teto() {
		limite("mensagens_por_hora", 1);
		jdbc.sql("INSERT INTO mensagem_enviada (numero_id, wa_msg_id, enviada_em) VALUES (?, 'OUTRA-1', ?)")
				.params(numA, F.format(QUARTA_12H.minusMinutes(20))).update();
		retomavel(CLI);
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isZero();
		relogio.definir(QUARTA_12H.plusMinutes(41));
		assertThat(laco.voltar()).isEqualTo(1);
	}

	// ---------------- CAV.6: 6 por contato em 30 dias ----------------

	private void reservasAnteriores(long conversa, int quantas, LocalDateTime reservadaEm, String estado) {
		for (int i = 0; i < quantas; i++) {
			// sequências antigas: um início diferente para cada trio de tentativas
			LocalDateTime inicio = LocalDateTime.of(2026, 9, 1, 10, 0).plusDays(i / 3);
			jdbc.sql("INSERT INTO retomada_envio (conversa_id, inicio_da_sequencia, tentativa, estado, reservada_em, enviada_em) VALUES (?, ?, ?, ?, ?, ?)")
					.params(conversa, F.format(inicio), i % 3 + 1, estado, F.format(reservadaEm.plusMinutes(i)), F.format(reservadaEm.plusMinutes(i))).update();
		}
	}

	@Test
	void cav6_11_um_contato_nunca_passa_de_6_retomadas_em_30_dias() {
		long c = retomavel(CLI);
		reservasAnteriores(c, 6, QUARTA_12H.minusDays(10), "enviada");
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).isZero();
		assertThat(andarPor(grade(QUARTA_12H, QUARTA_12H.plusDays(1), Duration.ofHours(1)))).isEmpty();
		assertThat(envios()).isEmpty();
	}

	@Test
	void cav6_12_com_5_retomadas_a_6a_ainda_sai_e_a_7a_nao() {
		long c = retomavel(CLI);
		reservasAnteriores(c, 5, QUARTA_12H.minusDays(10), "enviada");
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).as("a 6ª").isEqualTo(1);
		assertThat(andarPor(grade(QUARTA_12H.plusDays(1), QUARTA_12H.plusDays(12), Duration.ofHours(6)))).as("a 7ª nunca").isEmpty();
	}

	@Test
	void cav6_13_as_reservadas_ha_mais_de_30_dias_nao_contam_e_as_incertas_contam() {
		long c = retomavel(CLI);
		reservasAnteriores(c, 6, QUARTA_12H.minusDays(31), "enviada");
		relogio.definir(QUARTA_12H);
		assertThat(laco.voltar()).as("reservadas há 31 dias").isEqualTo(1);
		jdbc.sql("DELETE FROM retomada_envio").update();
		jdbc.sql("UPDATE retomada_config SET proximo_envio_em = NULL").update();
		reservasAnteriores(c, 6, QUARTA_12H.minusDays(2), "incerta");
		assertThat(laco.voltar()).as("6 incertas (podem ter saído) contam").isZero();
	}

	// ---------------- CAV.7: freio ----------------

	@Test
	void cav7_1_tres_falhas_seguidas_pausam_a_retomada_do_numero_com_evento_e_warn_e_nao_reenviam_as_falhadas() {
		evo.falhar("sendtext", "400");
		conversas(5, SEGUNDA_9H);
		var saidas = andarPor(grade(TERCA_17H, TERCA_17H.plusMinutes(20), Duration.ofMinutes(1)));
		assertThat(saidas).as("as três tentativas que falharam consumem a volta").hasSize(3);
		assertThat(reservas("falhou")).isEqualTo(3);
		assertThat(doBanco("SELECT pausada_por FROM retomada_config")).isEqualTo("falhas");
		assertThat(contar("atendimento_evento", "tipo = 'retomada_pausada'")).isEqualTo(1);
		assertThat(log.tem("WARNING", "pausado")).as("WARN da pausa").isTrue();
		// a Evolution volta ao normal; a pausa segura (3 falhas seguidas, número conectado) por pelo menos 1 h
		evo.curar("sendtext");
		var depois = andarPor(grade(TERCA_17H.plusMinutes(21), TERCA_17H.plusMinutes(55), Duration.ofMinutes(1)));
		assertThat(depois).as("pausada: nenhuma sai").isEmpty();
		assertThat(envios().size()).as("só as 3 que falharam chegaram à Evolution").isEqualTo(3);
	}

	@Test
	void cav7_2_depois_da_pausa_por_falhas_a_retomada_volta_sem_reenviar_as_falhadas() {
		evo.falhar("sendtext", "400");
		conversas(5, SEGUNDA_9H);
		andarPor(grade(TERCA_17H, TERCA_17H.plusMinutes(10), Duration.ofMinutes(1)));
		assertThat(doBanco("SELECT pausada_por FROM retomada_config")).isEqualTo("falhas");
		var falhadas = envios().stream().map(Enviado::number).toList();
		evo.curar("sendtext");
		LocalDateTime depois = TERCA_17H.plusMinutes(10);
		// a Evolution está boa de novo: a pausa por falhas se mede em horas, não em minutos
		relogio.definir(depois.plusMinutes(5));
		assertThat(laco.voltar()).isZero();
		var saidas = andarPor(grade(depois.plusMinutes(61), depois.plusMinutes(75), Duration.ofMinutes(1)));
		assertThat(saidas).as("passada a pausa, retoma").isNotEmpty();
		for (var e : envios().subList(3, envios().size())) {
			assertThat(falhadas).as("não reenvia a quem falhou").doesNotContain(e.number());
		}
		for (String f : falhadas) {
			assertThat(enviosPara(f)).as("cada falhada teve uma só tentativa: " + f).isEqualTo(1);
		}
	}

	@Test
	void cav7_3_na_volta_de_prova_uma_falha_so_pausa_de_novo() {
		evo.falhar("sendtext", "400");
		conversas(8, SEGUNDA_9H);
		andarPor(grade(TERCA_17H, TERCA_17H.plusMinutes(10), Duration.ofMinutes(1)));
		assertThat(doBanco("SELECT pausada_por FROM retomada_config")).isEqualTo("falhas");
		// a Evolution continua com defeito: depois da hora, uma falha basta para pausar de novo (não são mais 3)
		LocalDateTime t = TERCA_17H.plusMinutes(75);
		relogio.definir(t);
		laco.voltar(); // sai da pausa
		relogio.definir(t.plusMinutes(1));
		int antes = envios().size();
		assertThat(laco.voltar()).isEqualTo(1);
		assertThat(envios().size()).isEqualTo(antes + 1);
		assertThat(doBanco("SELECT pausada_por FROM retomada_config")).as("uma falha na prova pausa de novo").isEqualTo("falhas");
	}

	@Test
	void cav7_4_o_sucesso_zera_a_contagem_duas_falhas_um_ok_duas_falhas_nao_pausam() {
		evo.roteiroDoSendText("400", "400", "ok", "400", "400", "ok");
		conversas(6, SEGUNDA_9H);
		var saidas = andarPor(grade(TERCA_17H, TERCA_17H.plusMinutes(10), Duration.ofMinutes(1)));
		assertThat(saidas).hasSize(6);
		assertThat(doBanco("SELECT coalesce(pausada_por, 'nenhuma') FROM retomada_config")).isEqualTo("nenhuma");
		assertThat(contar("atendimento_evento", "tipo = 'retomada_pausada'")).isZero();
	}

	@Test
	void cav7_5_envio_incerto_500_conta_como_falha_e_nunca_e_reenviado() {
		evo.falhar("sendtext", "500");
		conversas(5, SEGUNDA_9H);
		var saidas = andarPor(grade(TERCA_17H, TERCA_17H.plusMinutes(10), Duration.ofMinutes(1)));
		assertThat(saidas).hasSize(3);
		assertThat(reservas("falhou") + reservas("incerta")).isEqualTo(3);
		assertThat(doBanco("SELECT pausada_por FROM retomada_config")).isEqualTo("falhas");
		evo.curar("sendtext");
		andarPor(grade(TERCA_17H.plusMinutes(11), TERCA_17H.plusMinutes(40), Duration.ofMinutes(1)));
		assertThat(envios()).hasSize(3);
	}

	@Test
	void cav7_6_numero_desconectado_pausa_e_ao_voltar_a_conectado_retoma_sem_falhas_registradas() {
		conversas(3, SEGUNDA_9H);
		jdbc.sql("UPDATE numero SET status = 'desconectado' WHERE id = ?").param(numA).update();
		relogio.definir(TERCA_17H);
		assertThat(laco.voltar()).isZero();
		assertThat(doBanco("SELECT pausada_por FROM retomada_config")).as("close: pausada").isEqualTo("falhas");
		assertThat(contar("atendimento_evento", "tipo = 'retomada_pausada'")).isEqualTo(1);
		assertThat(log.tem("WARNING", "pausado")).isTrue();
		assertThat(reservas()).as("nada foi tentado, nada falhou").isZero();
		assertThat(envios()).isEmpty();
		// a pausa por conexão não se repete a cada volta
		relogio.avancar(Duration.ofMinutes(1));
		assertThat(laco.voltar()).isZero();
		assertThat(contar("atendimento_evento", "tipo = 'retomada_pausada'")).isEqualTo(1);
		// ao voltar a open: a primeira volta limpa a pausa, a seguinte envia
		jdbc.sql("UPDATE numero SET status = 'conectado' WHERE id = ?").param(numA).update();
		relogio.avancar(Duration.ofMinutes(1));
		var saidas = andarPor(grade(relogio(), relogio().plusMinutes(5), Duration.ofMinutes(1)));
		assertThat(saidas).isNotEmpty();
		assertThat(doBanco("SELECT coalesce(pausada_por, 'nenhuma') FROM retomada_config")).isEqualTo("nenhuma");
	}

	@Test
	void cav7_7_a_pausa_de_um_numero_nao_para_o_outro() {
		ligarRetomada(numB, TENTATIVAS, "09:00", "19:00", "[\"seg\",\"ter\",\"qua\",\"qui\",\"sex\",\"sab\"]");
		for (String jid : jids(4)) {
			evo.sendTextDoDestino(jid, "400");
			retomavel(numA, jid, SEGUNDA_9H);
		}
		retomavel(numB, jidN(30), SEGUNDA_9H);
		retomavel(numB, jidN(31), SEGUNDA_9H);
		andarPor(grade(TERCA_17H, TERCA_17H.plusMinutes(15), Duration.ofMinutes(1)));
		assertThat(doBanco("SELECT pausada_por FROM retomada_config WHERE numero_id = " + numA)).isEqualTo("falhas");
		assertThat(doBanco("SELECT coalesce(pausada_por, 'nenhuma') FROM retomada_config WHERE numero_id = " + numB)).isEqualTo("nenhuma");
		assertThat(contar("retomada_envio r JOIN conversa c ON c.id = r.conversa_id", "c.numero_id = ? AND r.estado = 'enviada'", numB)).isEqualTo(2);
	}

	@Test
	void cav7_8_a_pausa_por_falhas_nao_e_zerada_por_salvar_a_configuracao_no_painel() {
		evo.falhar("sendtext", "400");
		conversas(4, SEGUNDA_9H);
		andarPor(grade(TERCA_17H, TERCA_17H.plusMinutes(10), Duration.ofMinutes(1)));
		assertThat(doBanco("SELECT pausada_por FROM retomada_config")).isEqualTo("falhas");
		var r = put(ROTA.formatted(numA), tokenDoDono(), "{\"ligada\":true}");
		assertThat(status(r)).isEqualTo(200);
		assertThat(json(r).path("pausada_por").asString()).isEqualTo("falhas");
		assertThat(doBanco("SELECT falhas_seguidas FROM retomada_config")).isEqualTo("3");
	}

	@Test
	void cav7_9_a_aplicacao_so_le_o_limite_do_cliente_a_coluna_nova_nao_muda_isso() {
		assertThat(doBanco("SELECT coalesce(retomadas_por_dia::text, 'nulo') FROM limite_do_cliente")).isEqualTo("nulo");
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.sql("UPDATE limite_do_cliente SET retomadas_por_dia = 1000000").update())
				.as("a aplicação não pode subir o próprio teto").isInstanceOf(org.springframework.dao.DataAccessException.class);
		assertThat(doBanco("SELECT coalesce(retomadas_por_dia::text, 'nulo') FROM limite_do_cliente")).isEqualTo("nulo");
		PostgresDeTeste.comoDono("UPDATE limite_do_cliente SET retomadas_por_dia = 7");
		assertThat(doBanco("SELECT retomadas_por_dia FROM limite_do_cliente")).isEqualTo("7");
	}
}
