package br.com.confirmia.assistente.agentes;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;

import br.com.confirmia.assistente.central.infra.RepositorioDaCentral;

/**
 * CA11b.14 e D10 (db.py:770-868, garantia 2): o {@code RepositorioDaCentral} faz as consultas do Python, inclusive o
 * {@code ON CONFLICT DO NOTHING}, o {@code DELETE ... AND enviado_em IS NULL} e o {@code coalesce(marcado_em, ?)}, e os expurgos
 * apagam so os marcados ha mais de 90 dias (lembretes) e 400 dias (revisoes). A chamada diaria nao entra (spec 03).
 *
 * <p>
 * Interface de producao esperada ({@code central/RepositorioDaCentral}): {@code reservarLembrete(long, String, long)} devolve
 * boolean; {@code liberarLembrete(long, String)}, {@code marcarLembreteEnviado(long, String)},
 * {@code marcarLembreteNaCentral(long, String)}, {@code lembretesReservadosDesde(String)} (contagem), {@code expurgarLembretes()}
 * (apagadas); e para revisoes {@code reservarRevisao(String, String, long)}, {@code liberarRevisao}, {@code marcarRevisaoEnviada},
 * {@code marcarRevisaoNaCentral}, {@code expurgarRevisoes()}.
 */
@Timeout(180)
class ExpurgoDaCentralTest extends BaseDaRotina {

	@Autowired
	private RepositorioDaCentral repo;

	private static int n(Object contagem) {
		return ((Number) contagem).intValue();
	}

	private String dias(long d) {
		return agoraMais(-d * 86_400);
	}

	// port: test_expurgo_* (db.py:824-830) e CA11b.14
	@Test
	void ca11b_14_expurgar_lembretes_apaga_so_os_marcados_ha_mais_de_90_dias() {
		semearReserva(1, "A", dias(120), dias(120), dias(91));
		semearReserva(2, "A", dias(120), dias(120), dias(90) + "");
		semearReserva(3, "A", dias(100), dias(100), dias(89));
		semearReserva(4, "A", dias(200), dias(200), null);
		semearReserva(5, "A", dias(1), dias(1), dias(1));
		semearReserva(6, "A", dias(500), null, dias(500));
		assertThat(n(repo.expurgarLembretes())).isEqualTo(2);
		var restam = jdbc.sql("SELECT pendencia_id FROM central_lembrete ORDER BY pendencia_id").query(Long.class).list();
		assertThat(restam).containsExactly(2L, 3L, 4L, 5L);
		// os sem marcado_em ficam, e o expurgo e idempotente
		assertThat(n(repo.expurgarLembretes())).isZero();
	}

	@Test
	void ca11b_14_expurgar_revisoes_apaga_so_os_marcados_ha_mais_de_400_dias() {
		semearReservaRev("2024-01", GERADA, dias(500), dias(500), dias(401));
		semearReservaRev("2024-02", GERADA, dias(500), dias(500), dias(400));
		semearReservaRev("2024-03", GERADA, dias(450), dias(450), dias(399));
		semearReservaRev("2024-04", GERADA, dias(450), dias(450), null);
		semearReservaRev("2026-09", GERADA, dias(1), dias(1), dias(1));
		assertThat(n(repo.expurgarRevisoes())).isEqualTo(1);
		assertThat(jdbc.sql("SELECT competencia FROM central_revisao ORDER BY competencia").query(String.class).list())
				.containsExactly("2024-02", "2024-03", "2024-04", "2026-09");
	}

	@Test
	void ca11b_14_um_expurgo_nunca_toca_a_tabela_do_outro() {
		semearReserva(1, "A", dias(500), dias(500), dias(500));
		semearReservaRev("2024-01", GERADA, dias(500), dias(500), dias(500));
		assertThat(n(repo.expurgarLembretes())).isEqualTo(1);
		assertThat(reservasRev()).isEqualTo(1);
		assertThat(n(repo.expurgarRevisoes())).isEqualTo(1);
		assertThat(reservas()).isZero();
	}

	// o relogio injetado manda: a idade e calculada pelo Clock, nunca pelo Instant.now()
	@Test
	void ca11b_14_a_idade_vem_do_clock_injetado() {
		semearReserva(1, "A", em(0), em(0), em(0));
		assertThat(n(repo.expurgarLembretes())).isZero();
		relogio.avancar(java.time.Duration.ofDays(91));
		assertThat(n(repo.expurgarLembretes())).isEqualTo(1);
	}

	// D10: ON CONFLICT DO NOTHING, reservado_em = agora() local, a chave nao depende da conversa
	@Test
	void ca11b_14_reservar_e_unico_e_guarda_o_reservado_em_local_e_a_conversa() {
		Object nova = repo.reservarLembrete(7L, LEMB_RESERVA, dono.id());
		Object repetida = repo.reservarLembrete(7L, LEMB_RESERVA, dono.id() + 1000);
		assertThat(nova).isEqualTo(true);
		assertThat(repetida).isEqualTo(false);
		var r = reserva();
		assertThat(r.get("reservado_em")).isEqualTo(em(0));
		assertThat(num(r.get("conversa_id"))).isEqualTo(dono.id());
		assertThat(reservas()).isEqualTo(1);
		assertThat(repo.reservarRevisao("2026-09", GERADA, dono.id())).isEqualTo(true);
		assertThat(repo.reservarRevisao("2026-09", GERADA, 999L)).isEqualTo(false);
		assertThat(reservasRev()).isEqualTo(1);
	}

	// D10: o DELETE so apaga com enviado_em nulo
	@Test
	void ca11b_14_liberar_so_apaga_a_reserva_sem_enviado_em() {
		repo.reservarLembrete(7L, LEMB_RESERVA, dono.id());
		repo.liberarLembrete(7L, LEMB_RESERVA);
		assertThat(reserva()).isNull();
		repo.reservarLembrete(7L, LEMB_RESERVA, dono.id());
		repo.marcarLembreteEnviado(7L, LEMB_RESERVA);
		repo.liberarLembrete(7L, LEMB_RESERVA);
		assertThat(reserva()).isNotNull();
		assertThat(reserva().get("enviado_em")).isEqualTo(em(0));
		repo.reservarRevisao("2026-09", GERADA, dono.id());
		repo.marcarRevisaoEnviada("2026-09", GERADA);
		repo.liberarRevisao("2026-09", GERADA);
		assertThat(reservaRev()).isNotNull();
		repo.reservarRevisao("2026-10", GERADA, dono.id());
		repo.liberarRevisao("2026-10", GERADA);
		assertThat(reservaRev("2026-10", GERADA)).isNull();
	}

	// D10: coalesce(marcado_em, ?): a segunda marcacao nao muda o instante
	@Test
	void ca11b_14_marcar_na_central_usa_coalesce_e_nao_sobrescreve() {
		repo.reservarLembrete(7L, LEMB_RESERVA, dono.id());
		String primeiro = em(0);
		repo.marcarLembreteNaCentral(7L, LEMB_RESERVA);
		relogio.avancar(java.time.Duration.ofMinutes(5));
		repo.marcarLembreteNaCentral(7L, LEMB_RESERVA);
		assertThat(reserva().get("marcado_em")).isEqualTo(primeiro);
		repo.reservarRevisao("2026-09", GERADA, dono.id());
		repo.marcarRevisaoNaCentral("2026-09", GERADA);
		String revPrimeiro = (String) reservaRev().get("marcado_em");
		relogio.avancar(java.time.Duration.ofMinutes(5));
		repo.marcarRevisaoNaCentral("2026-09", GERADA);
		assertThat(reservaRev().get("marcado_em")).isEqualTo(revPrimeiro);
	}

	// db.py:810: reservado_em >= desde (a janela movel de uma hora)
	@Test
	void ca11b_14_lembretes_reservados_desde_conta_a_janela_inclusiva() {
		semearReserva(1, "A", em(-3601), null, null);
		semearReserva(2, "A", em(-3600), null, null);
		semearReserva(3, "A", em(-10), null, null);
		assertThat(n(repo.lembretesReservadosDesde(em(-3600)))).isEqualTo(2);
		assertThat(n(repo.lembretesReservadosDesde(em(1)))).isZero();
	}

	// garantia 2: valores com aspas e SQL nunca viram SQL (parametros)
	@Test
	void ca11b_14_chaves_com_aspas_e_sql_sao_parametros() {
		String c = "2026-09'; DROP TABLE central_revisao; --";
		repo.reservarRevisao(c, GERADA, dono.id());
		assertThat(reservaRev(c, GERADA)).isNotNull();
		assertThat(n(repo.expurgarRevisoes())).isZero();
		assertThat(reservasRev()).isEqualTo(1);
	}
}
