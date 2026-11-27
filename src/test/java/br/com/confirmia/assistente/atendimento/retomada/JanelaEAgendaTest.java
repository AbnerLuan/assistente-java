package br.com.confirmia.assistente.atendimento.retomada;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.TestPropertySource;

/**
 * CAV.2: a janela e a agenda da retomada {@code [1, 3, 7]} (09:00-19:00 seg-sáb, America/Sao_Paulo). O relógio anda minuto a minuto nas bordas; o
 * esperado é escrito de novo aqui, a partir do texto da spec, sem chamar a agenda da produção (só o sorteio derivado, que é dado de entrada).
 */
@TestPropertySource(properties = "assistente.retomada.ativo=true")
@Timeout(600)
class JanelaEAgendaTest extends BaseDaRetomada {

	private static final Set<LocalDate> SEM_FERIADOS = Set.of();
	private static final String SEGUNDA_A_SABADO = "[\"seg\",\"ter\",\"qua\",\"qui\",\"sex\",\"sab\"]";

	/** Procura (numa conversa nova a cada rodada) um instante da última mensagem da IA cuja 1ª tentativa sai no instante pedido. */
	private record Plantada(long conversa, LocalDateTime inicio, int sorteio) {
	}

	private Plantada plantar(LocalDateTime de, LocalDateTime ate, Predicate<LocalDateTime[]> serve) {
		for (int n = 10; n < 90; n++) {
			long c = semearConversa(numA, jidN(n), "Maria", "ia");
			for (LocalDateTime inicio = de; !inicio.isAfter(ate); inicio = inicio.plusMinutes(1)) {
				int s = sorteioDe(c, inicio, 1);
				LocalDateTime sai = esperado(inicio.plusDays(1), s, SEG_SAB, SEM_FERIADOS);
				if (serve.test(new LocalDateTime[]{inicio, sai})) {
					semearMensagem(c, "user", "oi, quanto custa?", F.format(inicio.minusMinutes(30)));
					semearMensagem(c, "assistant", "Olá! Posso ajudar.", F.format(inicio));
					return new Plantada(c, inicio, s);
				}
			}
			jdbc.sql("DELETE FROM conversa WHERE id = ?").param(c).update();
		}
		throw new AssertionError("nenhuma combinação de conversa e minuto serve ao cenário de borda");
	}

	@Test
	void cav2_1_a_sequencia_1_3_7_sai_nos_instantes_da_spec_e_nunca_fora_da_janela() {
		long c = retomavel(CLI);
		LocalDateTime venc1 = SEGUNDA_1830.plusDays(1);
		LocalDateTime sai1 = esperado(venc1, sorteioDe(c, SEGUNDA_1830, 1), SEG_SAB, SEM_FERIADOS);
		LocalDateTime sai2 = esperado(SEGUNDA_1830.plusDays(3), sorteioDe(c, SEGUNDA_1830, 2), SEG_SAB, SEM_FERIADOS);
		LocalDateTime sai3 = esperado(SEGUNDA_1830.plusDays(7), sorteioDe(c, SEGUNDA_1830, 3), SEG_SAB, SEM_FERIADOS);
		// a spec: a 1ª sai na terça entre 18:30 e 19:00, ou na quarta a partir das 09:00 se o sorteio passar da janela
		assertThat(sai1).isIn(LocalDateTime.of(2026, 10, 13, 18, 30).plusMinutes(sorteioDe(c, SEGUNDA_1830, 1)), LocalDateTime.of(2026, 10, 14, 9, 0));
		var saidas = andarPor(grade(SEGUNDA_1830, SEGUNDA_1830.plusDays(8), Duration.ofMinutes(30), sai1, sai2, sai3));
		assertThat(saidas).containsExactly(sai1, sai2, sai3);
		assertThat(textosEnviados()).containsExactly("Oi! Ainda posso te ajudar?", "Passando para saber se ficou alguma dúvida 🙂",
				"Última mensagem por aqui, qualquer coisa é só chamar.");
		for (LocalDateTime t : saidas) {
			assertThat(aberta(t, SEG_SAB, SEM_FERIADOS)).as("saiu fora da janela: " + t).isTrue();
			assertThat(t.getDayOfWeek()).isNotEqualTo(DayOfWeek.SUNDAY);
		}
		assertThat(reservas("enviada")).isEqualTo(3);
	}

	@Test
	void cav2_2_a_borda_das_09_00_e_inclusiva_a_tentativa_atrasada_sai_as_09_00_e_nao_as_08_59() {
		// o sorteio empurra a tentativa para depois das 19:00 da quinta: a primeira volta com a janela aberta é a das 09:00 em ponto da sexta
		// (a tentativa que venceu há mais de 24 h seria pulada, então o vencimento é de quinta à noite)
		long c = semearConversa(numA, CLI, "Maria", "ia");
		LocalDateTime inicio = null;
		for (int k = 1; k <= 29 && inicio == null; k++) {
			LocalDateTime candidato = LocalDateTime.of(2026, 10, 15, 19, 0).minusMinutes(k).minusDays(1);
			if (sorteioDe(c, candidato, 1) >= k) {
				inicio = candidato;
			}
		}
		assertThat(inicio).as("há um minuto cujo sorteio passa das 19:00").isNotNull();
		semearMensagem(c, "user", "oi", F.format(inicio.minusMinutes(30)));
		semearMensagem(c, "assistant", "Olá!", F.format(inicio));
		LocalDateTime sexta = LocalDateTime.of(2026, 10, 16, 0, 0);
		var saidas = andarPor(grade(sexta.withHour(8).withMinute(50), sexta.withHour(9).withMinute(10), Duration.ofMinutes(1)));
		assertThat(saidas).containsExactly(sexta.withHour(9));
		assertThat(contar("retomada_envio", "")).isEqualTo(1);
	}

	@Test
	void cav2_2_b_a_borda_das_19_00_e_exclusiva_a_ultima_tentativa_do_dia_sai_as_18_59_e_a_seguinte_so_as_09_00() {
		retomavel(CLI);
		retomavel(numA, CLI2, SEGUNDA_1830);
		retomavel(numA, jidN(12), SEGUNDA_1830);
		LocalDateTime quinta = LocalDateTime.of(2026, 10, 15, 18, 0);
		// três vencidas; o espaçamento de 45 s deixa uma por minuto: 18:57, 18:58, 18:59; a quarta voltaria às 19:00 e a janela já fechou
		var saidas = andarPor(grade(quinta.withMinute(57), quinta.withHour(19).withMinute(10), Duration.ofMinutes(1)));
		assertThat(saidas).containsExactly(quinta.withMinute(57), quinta.withMinute(58), quinta.withMinute(59));
		retomavel(numA, jidN(13), SEGUNDA_1830);
		assertThat(andarPor(grade(quinta.withHour(19), quinta.withHour(23), Duration.ofMinutes(10)))).isEmpty();
		var amanha = LocalDateTime.of(2026, 10, 16, 8, 55);
		assertThat(andarPor(grade(amanha, amanha.withHour(9).withMinute(5), Duration.ofMinutes(1)))).containsExactly(amanha.withHour(9).withMinute(0));
	}

	@Test
	void cav2_3_a_borda_das_19_00_e_exclusiva_o_que_cairia_as_19_00_vai_para_as_09_00_do_dia_seguinte() {
		var p = plantar(SEGUNDA_1830.toLocalDate().atTime(18, 0), SEGUNDA_1830.toLocalDate().atTime(18, 59),
				x -> x[0].plusDays(1).plusMinutes(sorteioDe(semearedId(), x[0], 1)).equals(LocalDateTime.of(2026, 10, 13, 19, 0)));
		LocalDateTime terca = LocalDateTime.of(2026, 10, 13, 0, 0);
		assertThat(p.inicio().plusDays(1).plusMinutes(p.sorteio())).isEqualTo(terca.withHour(19));
		var saidas = andarPor(grade(terca.withHour(18), LocalDateTime.of(2026, 10, 14, 10, 0), Duration.ofMinutes(5)));
		assertThat(saidas).as("às 19:00 em ponto a janela já está fechada").containsExactly(LocalDateTime.of(2026, 10, 14, 9, 0));
	}

	private long semearedId() {
		return jdbc.sql("SELECT max(id) FROM conversa").query(Long.class).single();
	}

	@Test
	void cav2_4_o_ultimo_minuto_da_janela_18_59_ainda_envia() {
		var p = plantar(SEGUNDA_1830.toLocalDate().atTime(18, 0), SEGUNDA_1830.toLocalDate().atTime(18, 58),
				x -> x[1].equals(LocalDateTime.of(2026, 10, 13, 18, 59)));
		assertThat(p.inicio().plusDays(1).plusMinutes(p.sorteio())).isEqualTo(LocalDateTime.of(2026, 10, 13, 18, 59));
		var saidas = andarPor(grade(LocalDateTime.of(2026, 10, 13, 18, 0), LocalDateTime.of(2026, 10, 13, 19, 30), Duration.ofMinutes(5)));
		assertThat(saidas).containsExactly(LocalDateTime.of(2026, 10, 13, 18, 59));
	}

	@Test
	void cav2_5_vencimento_depois_das_19_00_espera_a_abertura_do_dia_seguinte_mais_o_sorteio() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		LocalDateTime inicio = LocalDateTime.of(2026, 10, 12, 19, 0);
		semearMensagem(c, "user", "oi", F.format(inicio.minusMinutes(30)));
		semearMensagem(c, "assistant", "Olá!", F.format(inicio));
		LocalDateTime sai = LocalDateTime.of(2026, 10, 14, 9, 0).plusMinutes(sorteioDe(c, inicio, 1));
		// vence na terça 19:00 (fechada): a abertura é a de quarta 09:00, mais o sorteio
		assertThat(esperado(inicio.plusDays(1), sorteioDe(c, inicio, 1), SEG_SAB, SEM_FERIADOS)).isEqualTo(sai);
		relogio.definir(inicio);
		var saidas = andarPor(grade(inicio, LocalDateTime.of(2026, 10, 14, 12, 0), Duration.ofMinutes(30), sai));
		assertThat(saidas).containsExactly(sai);
	}

	@Test
	void cav2_6_domingo_nunca_a_tentativa_que_vence_no_domingo_vai_para_a_segunda() {
		long c = semearConversa(numA, CLI, "Maria", "ia");
		LocalDateTime inicio = LocalDateTime.of(2026, 10, 10, 12, 0); // sábado
		semearMensagem(c, "user", "oi", F.format(inicio.minusMinutes(30)));
		semearMensagem(c, "assistant", "Olá!", F.format(inicio));
		LocalDateTime sai = LocalDateTime.of(2026, 10, 12, 9, 0).plusMinutes(sorteioDe(c, inicio, 1)); // vence domingo 12:00: abre na segunda
		assertThat(esperado(inicio.plusDays(1), sorteioDe(c, inicio, 1), SEG_SAB, SEM_FERIADOS)).isEqualTo(sai);
		relogio.definir(inicio.plusHours(1));
		var saidas = andarPor(grade(inicio.plusHours(1), LocalDateTime.of(2026, 10, 12, 12, 0), Duration.ofMinutes(10), sai));
		assertThat(saidas).containsExactly(sai);
		assertThat(sai.getDayOfWeek()).isEqualTo(DayOfWeek.MONDAY);
	}

	@Test
	void cav2_7_feriado_do_horario_json_nunca_envia_nesse_dia() {
		config(numA, "horario_json", "{\"feriados\":[\"2026-10-13\"]}");
		long c = retomavel(CLI);
		Set<LocalDate> feriados = Set.of(LocalDate.of(2026, 10, 13));
		LocalDateTime sai = esperado(SEGUNDA_1830.plusDays(1), sorteioDe(c, SEGUNDA_1830, 1), SEG_SAB, feriados);
		assertThat(sai.toLocalDate()).as("a terça é feriado: a 1ª sai na quarta").isEqualTo(LocalDate.of(2026, 10, 14));
		var saidas = andarPor(grade(SEGUNDA_1830, LocalDateTime.of(2026, 10, 14, 12, 0), Duration.ofMinutes(15), sai));
		assertThat(saidas).containsExactly(sai);
	}

	@Test
	void cav2_8_dois_feriados_seguidos_empurram_para_o_proximo_dia_aberto() {
		config(numA, "horario_json", "{\"feriados\":[\"2026-10-13\",\"2026-10-14\"]}");
		long c = retomavel(CLI);
		Set<LocalDate> feriados = Set.of(LocalDate.of(2026, 10, 13), LocalDate.of(2026, 10, 14));
		LocalDateTime sai = esperado(SEGUNDA_1830.plusDays(1), sorteioDe(c, SEGUNDA_1830, 1), SEG_SAB, feriados);
		assertThat(sai.toLocalDate()).isEqualTo(LocalDate.of(2026, 10, 15));
		var saidas = andarPor(grade(SEGUNDA_1830, LocalDateTime.of(2026, 10, 15, 12, 0), Duration.ofMinutes(15), sai));
		assertThat(saidas).containsExactly(sai);
	}

	@Test
	void cav2_9_dias_e_janela_configurados_so_segunda_e_quarta_das_10_as_12() {
		ligarRetomada(numA, TENTATIVAS, "10:00", "12:00", "[\"seg\",\"qua\"]");
		long c = semearConversa(numA, CLI, "Maria", "ia");
		LocalDateTime inicio = LocalDateTime.of(2026, 10, 12, 11, 0);
		semearMensagem(c, "user", "oi", F.format(inicio.minusMinutes(30)));
		semearMensagem(c, "assistant", "Olá!", F.format(inicio));
		relogio.definir(inicio);
		var saidas = andarPor(grade(inicio, LocalDateTime.of(2026, 10, 21, 0, 0), Duration.ofMinutes(5)));
		assertThat(saidas).isNotEmpty();
		for (LocalDateTime t : saidas) {
			assertThat(t.getDayOfWeek()).isIn(DayOfWeek.MONDAY, DayOfWeek.WEDNESDAY);
			assertThat(t.toLocalTime()).isBetween(java.time.LocalTime.of(10, 0), java.time.LocalTime.of(11, 59));
		}
	}

	@Test
	void cav2_10_o_fuso_do_numero_vale_janela_9_a_19_em_manaus_e_10_a_20_em_sao_paulo() {
		config(numA, "fuso", "America/Manaus");
		long c = semearConversa(numA, CLI, "Maria", "ia");
		LocalDateTime inicio = LocalDateTime.of(2026, 10, 12, 21, 30); // 20:30 em Manaus
		semearMensagem(c, "user", "oi", F.format(inicio.minusMinutes(30)));
		semearMensagem(c, "assistant", "Olá!", F.format(inicio));
		ZoneId sp = ZoneId.of("America/Sao_Paulo");
		ZoneId manaus = ZoneId.of("America/Manaus");
		LocalDateTime vencEmManaus = inicio.atZone(sp).withZoneSameInstant(manaus).toLocalDateTime().plusDays(1);
		LocalDateTime saiEmManaus = esperado(vencEmManaus, sorteioDe(c, inicio, 1), SEG_SAB, SEM_FERIADOS);
		LocalDateTime sai = saiEmManaus.atZone(manaus).withZoneSameInstant(sp).toLocalDateTime();
		// 20:30 em Manaus já é depois das 19:00: a abertura é a de quarta 09:00 de Manaus = 10:00 de São Paulo
		assertThat(sai.toLocalTime()).isAfterOrEqualTo(java.time.LocalTime.of(10, 0));
		relogio.definir(inicio);
		var saidas = andarPor(grade(inicio, LocalDateTime.of(2026, 10, 14, 14, 0), Duration.ofMinutes(15), sai,
				LocalDateTime.of(2026, 10, 14, 10, 0), LocalDateTime.of(2026, 10, 13, 20, 0)));
		assertThat(saidas).containsExactly(sai);
	}

	@Test
	void cav2_11_fuso_invalido_ou_horario_corrompido_nada_sai_e_a_volta_nao_cai() {
		retomavel(CLI);
		relogio.definir(SEGUNDA_1830.plusDays(2));
		config(numA, "fuso", "Marte/Fobos");
		assertThat(laco.voltar()).isZero();
		config(numA, "fuso", "America/Sao_Paulo");
		config(numA, "horario_json", "{\"feriados\":[\"31/12/2026\"]}");
		assertThat(laco.voltar()).isZero();
		jdbc.sql("UPDATE retomada_config SET janela_inicio = '9h', janela_fim = '19:00' WHERE numero_id = ?").param(numA).update();
		config(numA, "horario_json", "{}");
		assertThat(laco.voltar()).isZero();
		assertThat(envios()).isEmpty();
		assertThat(reservas()).isZero();
	}

	@Test
	void cav2_12_o_sorteio_e_derivado_estavel_e_de_0_a_30() {
		for (long conv = 1; conv <= 400; conv++) {
			int s = AgendaDaRetomada.sorteioEmMinutos(conv, "2026-10-12T18:30:00", 1);
			assertThat(s).isBetween(0, 30);
			assertThat(AgendaDaRetomada.sorteioEmMinutos(conv, "2026-10-12T18:30:00", 1)).as("mesmo insumo, mesmo sorteio").isEqualTo(s);
		}
		for (long extremo : List.of(0L, -1L, Long.MAX_VALUE, Long.MIN_VALUE)) {
			for (int tentativa : List.of(1, 2, 3, 0, -5, Integer.MAX_VALUE)) {
				assertThat(AgendaDaRetomada.sorteioEmMinutos(extremo, "x", tentativa)).isBetween(0, 30);
			}
		}
		assertThat(AgendaDaRetomada.sorteioEmMinutos(1, null, 1)).isBetween(0, 30);
	}

	/**
	 * O sorteio existe para as retomadas não saírem todas no mesmo minuto. Duas conversas que a IA respondeu no mesmo instante têm de poder receber
	 * deslocamentos diferentes. Com {@code Objects.hash(conversa, início, tentativa) mod 31} o fator 31 do hash some no módulo 31 e a conversa deixa de
	 * contar (só o estouro do int mexe no resultado).
	 */
	@Test
	void cav2_12_o_sorteio_varia_entre_conversas_com_o_mesmo_inicio() {
		Set<Integer> vistos = new HashSet<>();
		for (long conv = 1; conv <= 400; conv++) {
			vistos.add(AgendaDaRetomada.sorteioEmMinutos(conv, "2026-10-12T18:30:00", 1));
		}
		assertThat(vistos.size()).as("400 conversas com a última mensagem no mesmo minuto: quantos deslocamentos distintos (esperado: perto de 31)")
				.isGreaterThan(20);
	}

	@Test
	void cav2_12_o_sorteio_cobre_o_intervalo_inteiro_entre_instantes_diferentes() {
		Set<Integer> vistos = new HashSet<>();
		for (int h = 0; h < 24; h++) {
			for (int m = 0; m < 60; m++) {
				vistos.add(AgendaDaRetomada.sorteioEmMinutos(7, "2026-10-12T%02d:%02d:00".formatted(h, m), 1));
			}
		}
		assertThat(vistos.size()).as("deslocamentos distintos em 1440 instantes (esperado: perto de 31)").isGreaterThan(20);
	}

	@Test
	void cav2_13_o_laco_repetido_no_mesmo_minuto_nao_sorteia_de_novo_so_uma_saida() {
		long c = retomavel(CLI);
		LocalDateTime sai = esperado(SEGUNDA_1830.plusDays(1), sorteioDe(c, SEGUNDA_1830, 1), SEG_SAB, SEM_FERIADOS);
		relogio.definir(sai.minusMinutes(1));
		for (int i = 0; i < 30; i++) {
			assertThat(laco.voltar()).as("um minuto antes, em qualquer das voltas").isZero();
		}
		relogio.definir(sai);
		assertThat(laco.voltar()).isEqualTo(1);
		for (int i = 0; i < 10; i++) {
			assertThat(laco.voltar()).as("o espaçamento e a reserva seguram as voltas seguintes").isZero();
		}
		assertThat(envios()).hasSize(1);
	}
}
