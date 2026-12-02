package br.com.confirmia.assistente.agenda;

import static br.com.confirmia.assistente.agenda.AgendaDeTeste.SP;
import static br.com.confirmia.assistente.agenda.AgendaDeTeste.h;
import static br.com.confirmia.assistente.agenda.AgendaDeTeste.terca;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.teste.PostgresDeTeste;

/** QA da AG1: limites de horário, fuso, retenção, transições, unicode e ids malformados. */
class QaLimitesDaAgendaTest {

	private static final String TODOS_OS_DIAS_DIA_INTEIRO = tudo("00:00", "23:59");
	private static final String TODOS_OS_DIAS_8_18 = tudo("08:00", "18:00");

	private static String tudo(String de, String ate) {
		var partes = new ArrayList<String>();
		for (String d : List.of("seg", "ter", "qua", "qui", "sex", "sab", "dom")) {
			partes.add("\"" + d + "\":[[\"" + de + "\",\"" + ate + "\"]]");
		}
		return "{" + String.join(",", partes) + "}";
	}

	private static String codigo(Runnable acao) {
		return AgendaDeTeste.erro(acao).codigo();
	}

	/** Uma agenda no fuso e expediente dados, antecedência 0, serviço de {@code duracao} min com a Carla. */
	private static AgendaDeTeste agendaEm(String fuso, String expediente, int horizonte, int duracao, int intervalo) {
		var t = new AgendaDeTeste(PostgresDeTeste.migrado(), 1, true);
		var base = Agenda.padrao("Agenda QA", fuso, expediente);
		var a = new Agenda(null, base.nome(), fuso, expediente, false, "marca", 0, horizonte, 30, 3, 3, 2, "equilibrio", 2, 720, true, "17:00", null, true,
				null, null);
		t.agendaId = t.configuracao.salvarAgenda(a).id();
		t.carlaId = t.recurso(Tipo.PROFISSIONAL, "Carla", 0);
		t.corteId = t.servico("Servico", duracao, null, null, intervalo, true, t.carlaId);
		return t;
	}

	private static List<Instant> inicios(List<Opcao> o) {
		return o.stream().map(Opcao::inicio).toList();
	}

	// --- relógio e limites ---

	@Test
	void QA_limite_no_exato_agora_e_no_passado_e_um_segundo_depois_vale_para_a_equipe() {
		var t = AgendaDeTeste.nova();
		assertThat(codigo(() -> t.operacoes.marcar(t.pedidoDoPainel(t.relogio.instant())))).isEqualTo("no_passado");
		var c = t.operacoes.marcar(t.pedidoDoPainel(t.relogio.instant().plusSeconds(1)));
		assertThat(c.inicio()).isEqualTo(t.relogio.instant().plusSeconds(1));
	}

	@Test
	void QA_limite_a_ia_marca_exatamente_na_antecedencia_e_nao_meia_hora_antes() {
		var t = AgendaDeTeste.nova();
		// agora 10:00 + 120 min = 12:00
		assertThat(codigo(() -> t.operacoes.marcar(t.pedidoDaIa(h("2026-10-12T11:30"))))).isEqualTo("fora_da_oferta");
		assertThat(t.operacoes.marcar(t.pedidoDaIa(h("2026-10-12T12:00"))).inicio()).isEqualTo(h("2026-10-12T12:00"));
	}

	@Test
	void QA_limite_horizonte_ultimo_dia_vale_e_o_seguinte_nao() {
		var t = AgendaDeTeste.nova();
		// hoje 12/10 + 30 dias = 11/11 (quarta)
		assertThat(t.operacoes.marcar(t.pedidoDaIa(h("2026-11-11T17:00"))).inicio()).isEqualTo(h("2026-11-11T17:00"));
		assertThat(codigo(() -> t.operacoes.marcar(t.pedidoDaIa(h("2026-11-12T09:00"))))).isEqualTo("fora_da_oferta");
		var opcoes = t.motor.horariosLivres(
				new ConsultaDeHorarios(t.agendaId, t.corteId, t.relogio.instant(), t.relogio.instant().plus(Duration.ofDays(60)), null, null, 500));
		assertThat(opcoes).isNotEmpty().allSatisfy(o -> assertThat(o.inicio()).isBefore(h("2026-11-12T00:00")));
	}

	@Test
	void QA_limite_bloqueio_encostado_nao_atrapalha_e_sobreposto_sim() {
		var t = AgendaDeTeste.nova();
		var b = t.operacoes.bloquear(new PedidoDeBloqueio(t.agendaId, null, terca("10:00"), terca("11:00"), "x", Autor.painel(7)));
		var livres = inicios(t.livres(t.corteId, terca("09:00"), terca("18:00"), 50));
		assertThat(livres).contains(terca("09:00"), terca("11:00")).doesNotContain(terca("09:30"), terca("10:00"), terca("10:30"));
		assertThat(t.operacoes.marcar(t.pedidoDaIa(terca("09:00"))).inicio()).isEqualTo(terca("09:00"));
		assertThat(t.operacoes.marcar(t.pedidoDaIa(terca("11:00"))).inicio()).isEqualTo(terca("11:00"));
		assertThat(codigo(() -> t.operacoes.marcar(t.pedidoDaIa(terca("10:30"))))).isEqualTo("fora_da_oferta");
		t.operacoes.removerBloqueio(b.id(), Autor.painel(7));
		assertThat(codigo(() -> t.operacoes.removerBloqueio(b.id(), Autor.painel(7)))).isEqualTo("nao_encontrado");
		assertThat(inicios(t.livres(t.corteId, terca("09:00"), terca("18:00"), 50))).contains(terca("10:00").plusSeconds(0)).doesNotContain(terca("09:30"));
	}

	@Test
	void QA_limite_bloqueio_fim_igual_ao_inicio_e_motivo_longo_sao_recusados_com_erro_por_campo() {
		var t = AgendaDeTeste.nova();
		var igual = (ErrosDeValidacao) catchThrowable(
				() -> t.operacoes.bloquear(new PedidoDeBloqueio(t.agendaId, null, terca("10:00"), terca("10:00"), "x", Autor.painel(7))));
		assertThat(igual.campos()).containsKey("fim");
		var longo = (ErrosDeValidacao) catchThrowable(
				() -> t.operacoes.bloquear(new PedidoDeBloqueio(t.agendaId, null, terca("10:00"), terca("11:00"), "m".repeat(81), Autor.painel(7))));
		assertThat(longo.campos()).containsKey("motivo");
		assertThat(t.operacoes.bloquear(new PedidoDeBloqueio(t.agendaId, null, terca("10:00"), terca("11:00"), "😀".repeat(80), Autor.painel(7))).motivo()
				.codePointCount(0, 160))
				.isEqualTo(80);
	}

	private static Throwable catchThrowable(Runnable r) {
		try {
			r.run();
		}
		catch (Throwable e) {
			return e;
		}
		throw new AssertionError("era esperado erro");
	}

	@Test
	void QA_limite_ocupacao_adjacente_nao_conflita_e_um_segundo_de_sobreposicao_conflita() {
		var t = AgendaDeTeste.nova();
		t.operacoes.marcar(t.pedidoDoPainel(terca("15:00")));
		assertThat(t.operacoes.marcar(t.pedidoDoPainel(terca("16:00"))).id()).isPositive();
		assertThat(t.operacoes.marcar(t.pedidoDoPainel(terca("14:00"))).id()).isPositive();
		assertThat(codigo(() -> t.operacoes.marcar(t.pedidoDoPainel(terca("14:00").plusSeconds(1))))).isEqualTo("horario_ocupado");
	}

	@Test
	void QA_limite_encaixe_sobre_encaixe_e_cancelar_o_original_nao_libera_o_horario_para_marcacao_normal() {
		var t = AgendaDeTeste.nova();
		var a = t.operacoes.marcar(t.pedidoDoPainel(terca("15:00")));
		var enc = t.com(t.pedidoDoPainel(terca("15:00")), null, true, false, null, null);
		t.operacoes.marcar(enc);
		t.operacoes.marcar(enc);
		assertThat(t.contar("agenda_compromisso")).isEqualTo(3);
		t.operacoes.cancelar(a.id(), Autor.painel(7));
		assertThat(codigo(() -> t.operacoes.marcar(t.pedidoDoPainel(terca("15:00"))))).as("os encaixes ainda ocupam").isEqualTo("horario_ocupado");
	}

	// --- meia-noite, expediente e duração ---

	@Test
	void QA_meia_noite_expediente_dia_inteiro_ultima_opcao_cabe_antes_das_23_59() {
		var t = agendaEm("America/Sao_Paulo", TODOS_OS_DIAS_DIA_INTEIRO, 30, 60, 0);
		var opcoes = inicios(t.livres(t.corteId, terca("00:00"), h("2026-10-14T00:00"), 100));
		assertThat(opcoes).contains(terca("00:00"), terca("22:30")).doesNotContain(terca("23:00"), terca("23:30"));
		assertThat(codigo(() -> t.operacoes.marcar(t.pedidoDaIa(terca("23:00"))))).isEqualTo("fora_da_oferta");
	}

	@Test
	void QA_meia_noite_compromisso_que_vira_o_dia_ocupa_o_dia_seguinte_ate_00_30() {
		var t = agendaEm("America/Sao_Paulo", TODOS_OS_DIAS_DIA_INTEIRO, 30, 60, 0);
		var c = t.operacoes.marcar(t.pedidoDoPainel(terca("23:30")));
		assertThat(c.fim()).isEqualTo(h("2026-10-14T00:30"));
		var quarta = inicios(t.livres(t.corteId, h("2026-10-14T00:00"), h("2026-10-15T00:00"), 100));
		assertThat(quarta).doesNotContain(h("2026-10-14T00:00")).contains(h("2026-10-14T00:30"));
		assertThat(codigo(() -> t.operacoes.marcar(t.pedidoDoPainel(h("2026-10-14T00:15"))))).isEqualTo("horario_ocupado");
	}

	@Test
	void QA_meia_noite_intervalo_depois_atravessa_a_virada_e_libera_exatamente_as_00_00() {
		var t = agendaEm("America/Sao_Paulo", TODOS_OS_DIAS_DIA_INTEIRO, 30, 60, 30);
		t.operacoes.marcar(t.pedidoDoPainel(terca("22:30")));
		var quarta = inicios(t.livres(t.corteId, h("2026-10-14T00:00"), h("2026-10-15T00:00"), 100));
		assertThat(quarta).contains(h("2026-10-14T00:00"));
		assertThat(inicios(t.livres(t.corteId, terca("23:00"), h("2026-10-14T00:00"), 100))).as("23:00 e 23:30 ainda estão no intervalo")
				.doesNotContain(terca("23:00"), terca("23:30"));
	}

	@Test
	void QA_duracao_que_atravessa_o_fim_da_faixa_ou_o_almoco_nao_e_oferecida_mas_a_equipe_marca() {
		String exp = "{\"ter\":[[\"09:00\",\"12:00\"],[\"14:00\",\"18:00\"]]}";
		var t = agendaEm("America/Sao_Paulo", exp, 30, 90, 0);
		var opcoes = inicios(t.livres(t.corteId, terca("00:00"), h("2026-10-14T00:00"), 100));
		assertThat(opcoes).containsExactlyInAnyOrder(terca("09:00"), terca("09:30"), terca("10:00"), terca("10:30"), terca("14:00"), terca("14:30"),
				terca("15:00"), terca("15:30"),
				terca("16:00"), terca("16:30"));
		assertThat(codigo(() -> t.operacoes.marcar(t.pedidoDaIa(terca("11:00"))))).isEqualTo("fora_da_oferta");
		assertThat(codigo(() -> t.operacoes.marcar(t.pedidoDaIa(terca("17:00"))))).isEqualTo("fora_da_oferta");
		assertThat(t.operacoes.marcar(t.pedidoDoPainel(terca("11:00"))).fim()).isEqualTo(terca("12:30"));
	}

	// --- fusos ---

	@Test
	void QA_fuso_kiritimati_mais_14_hoje_e_o_dia_local() {
		var t = agendaEm("Pacific/Kiritimati", TODOS_OS_DIAS_8_18, 1, 60, 0);
		t.relogio.definir(Instant.parse("2026-12-10T10:30:00Z"));
		var opcoes = t.motor.horariosLivres(
				new ConsultaDeHorarios(t.agendaId, t.corteId, t.relogio.instant(), t.relogio.instant().plus(Duration.ofDays(10)), null, null, 50));
		var zona = ZoneId.of("Pacific/Kiritimati");
		assertThat(opcoes).isNotEmpty();
		assertThat(opcoes.get(0).texto()).isEqualTo("sexta, 11/12, às 08:00");
		assertThat(opcoes).allSatisfy(o -> assertThat(o.inicio().atZone(zona).getDayOfMonth()).isIn(11, 12));
	}

	@Test
	void QA_fuso_pago_pago_menos_11_ainda_e_quarta_as_23_30_utc_mais_10() {
		var t = agendaEm("Pacific/Pago_Pago", TODOS_OS_DIAS_8_18, 1, 60, 0);
		t.relogio.definir(Instant.parse("2026-12-10T10:30:00Z"));
		var opcoes = t.motor.horariosLivres(
				new ConsultaDeHorarios(t.agendaId, t.corteId, t.relogio.instant(), t.relogio.instant().plus(Duration.ofDays(10)), null, null, 50));
		assertThat(opcoes).isNotEmpty();
		assertThat(opcoes.get(0).texto()).isEqualTo("quinta, 10/12, às 08:00");
		assertThat(opcoes).allSatisfy(o -> assertThat(o.inicio().atZone(ZoneId.of("Pacific/Pago_Pago")).getDayOfMonth()).isEqualTo(10));
	}

	@Test
	void QA_fuso_com_horario_de_verao_dia_da_lacuna_nao_oferece_hora_inexistente() {
		var t = agendaEm("America/New_York", "{\"dom\":[[\"01:00\",\"04:00\"]]}", 30, 30, 0);
		t.relogio.definir(Instant.parse("2026-03-01T12:00:00Z"));
		var ny = ZoneId.of("America/New_York");
		var de = java.time.LocalDate.of(2026, 3, 8).atStartOfDay(ny).toInstant();
		var ate = java.time.LocalDate.of(2026, 3, 9).atStartOfDay(ny).toInstant();
		var textos = t.motor.horariosLivres(new ConsultaDeHorarios(t.agendaId, t.corteId, de, ate, null, null, 50)).stream().map(Opcao::texto).toList();
		assertThat(textos).containsExactlyInAnyOrder("domingo, 08/03, às 01:00", "domingo, 08/03, às 01:30", "domingo, 08/03, às 03:00",
				"domingo, 08/03, às 03:30");
	}

	// --- motor: entradas extremas ---

	@Test
	void QA_motor_janela_invertida_quantidade_zero_ou_negativa_e_janela_enorme() {
		var t = AgendaDeTeste.nova();
		assertThat(t.motor.horariosLivres(new ConsultaDeHorarios(t.agendaId, t.corteId, terca("18:00"), terca("09:00"), null, null, 5))).isEmpty();
		assertThat(t.motor.horariosLivres(new ConsultaDeHorarios(t.agendaId, t.corteId, terca("09:00"), terca("09:00"), null, null, 5))).isEmpty();
		assertThat(t.motor.horariosLivres(new ConsultaDeHorarios(t.agendaId, t.corteId, terca("09:00"), terca("18:00"), null, null, 0))).isEmpty();
		assertThat(t.motor.horariosLivres(new ConsultaDeHorarios(t.agendaId, t.corteId, terca("09:00"), terca("18:00"), null, null, -3))).isEmpty();
		assertThat(t.motor.horariosLivres(
				new ConsultaDeHorarios(t.agendaId, t.corteId, terca("09:00"), t.relogio.instant().plus(Duration.ofDays(36500)), null, null, Integer.MAX_VALUE)))
				.isNotEmpty().allSatisfy(o -> assertThat(o.inicio()).isBefore(h("2026-11-12T00:00")));
	}

	@Test
	void QA_motor_instant_max_nao_estoura_excecao_do_java() {
		var t = AgendaDeTeste.nova();
		assertThat(t.motor.horariosLivres(new ConsultaDeHorarios(t.agendaId, t.corteId, t.relogio.instant(), Instant.MAX, null, null, 3)))
				.hasSizeLessThanOrEqualTo(3);
	}

	// --- ids malformados ---

	@Test
	void QA_ids_zero_negativos_e_enormes_devolvem_nao_encontrado() {
		var t = AgendaDeTeste.nova();
		var autor = Autor.painel(7);
		for (long id : new long[]{0, -1, Long.MAX_VALUE, Long.MIN_VALUE}) {
			assertThat(codigo(() -> t.operacoes.cancelar(id, autor))).isEqualTo("nao_encontrado");
			assertThat(codigo(() -> t.operacoes.aprovar(id, autor))).isEqualTo("nao_encontrado");
			assertThat(codigo(() -> t.operacoes.remarcar(id, terca("16:00"), null, autor))).isEqualTo("nao_encontrado");
			assertThat(codigo(() -> t.operacoes.removerBloqueio(id, autor))).isEqualTo("nao_encontrado");
			assertThat(codigo(() -> t.motor.horariosLivres(new ConsultaDeHorarios(id, t.corteId, terca("09:00"), terca("18:00"), null, null, 3))))
					.isEqualTo("nao_encontrado");
			assertThat(codigo(() -> t.motor.horariosLivres(new ConsultaDeHorarios(t.agendaId, id, terca("09:00"), terca("18:00"), null, null, 3))))
					.isEqualTo("nao_encontrado");
			assertThat(codigo(() -> t.operacoes.marcar(t.pedido(id, terca("16:00"), Origem.PAINEL)))).isEqualTo("nao_encontrado");
			assertThat(codigo(() -> t.configuracao.ativar(id))).isEqualTo("nao_encontrado");
		}
	}

	@Test
	void QA_servico_de_outra_agenda_do_mesmo_cliente_e_nao_encontrado() {
		var t = AgendaDeTeste.nova();
		long outraAgenda = t.configuracao.salvarAgenda(Agenda.padrao("Outra", "America/Sao_Paulo", AgendaDeTeste.SEG_A_SEX)).id();
		long carla2 = t.configuracao.salvarRecurso(new Recurso(null, outraAgenda, Tipo.PROFISSIONAL, "Bia", null, 0, true)).id();
		long servico2 = t.configuracao.salvarServico(new Servico(null, outraAgenda, "S2", 30, null, null, 0, true, "", true, List.of(carla2))).id();
		assertThat(codigo(() -> t.operacoes.marcar(t.pedido(servico2, terca("15:00"), Origem.PAINEL)))).isEqualTo("nao_encontrado");
		assertThat(codigo(() -> t.motor.horariosLivres(new ConsultaDeHorarios(t.agendaId, servico2, terca("09:00"), terca("18:00"), null, null, 3))))
				.isEqualTo("nao_encontrado");
		assertThat(codigo(() -> t.operacoes.bloquear(new PedidoDeBloqueio(t.agendaId, carla2, terca("10:00"), terca("11:00"), "x", Autor.painel(7)))))
				.isEqualTo("recurso_invalido");
	}

	@Test
	void QA_conversa_inexistente_ou_de_outro_cliente_devolve_erro_de_dominio_e_nao_excecao_de_sql() {
		var banco = PostgresDeTeste.migrado();
		banco.semearComoDono(2, "INSERT INTO cliente (id, nome) VALUES (2, 'Cliente B')");
		var a = new AgendaDeTeste(banco, 1, true);
		a.montar();
		a.semearConversa(1, 1, "5500000000101@s.whatsapp.net");
		var b = new AgendaDeTeste(banco, 2, true);
		b.montar();
		var comConversaDeA = b.com(b.pedidoDoPainel(terca("15:00")), null, false, false, "wa-x", 1L);
		assertThat(codigo(() -> b.operacoes.marcar(comConversaDeA))).isEqualTo("nao_encontrado");
		var inexistente = b.com(b.pedidoDoPainel(terca("15:00")), null, false, false, "wa-y", 999_999L);
		assertThat(codigo(() -> b.operacoes.marcar(inexistente))).isEqualTo("nao_encontrado");
		assertThat(b.contar("agenda_compromisso")).isZero();
		assertThat(b.contar("agenda_ocupacao")).isZero();
	}

	// --- transições ---

	@Test
	void QA_transicoes_toda_acao_em_todo_estado_segue_a_tabela_e_a_invalida_nao_deixa_rastro() {
		for (String estado : List.of("pendente", "marcado", "confirmado", "atendido", "faltou", "cancelado")) {
			String[] acoes = {"aprovar", "confirmar", "remarcar", "cancelar", "atendido", "faltou"};
			var t = AgendaDeTeste.nova();
			var autor = Autor.painel(7);
			var ids = new ArrayList<Long>();
			for (int i = 0; i < acoes.length; i++) {
				var pedido = t.com(t.pedidoDoPainel(terca("09:00").plus(Duration.ofHours(i * 2L))), null, false, estado.equals("pendente"), null, null);
				ids.add(t.operacoes.marcar(pedido).id());
			}
			boolean passado = estado.equals("atendido") || estado.equals("faltou");
			if (passado) {
				t.relogio.avancar(Duration.ofDays(3));
			}
			for (long id : ids) {
				switch (estado) {
					case "confirmado" -> t.operacoes.confirmar(id, autor);
					case "atendido" -> t.operacoes.marcarAtendido(id, autor);
					case "faltou" -> t.operacoes.marcarFalta(id, autor);
					case "cancelado" -> t.operacoes.cancelar(id, autor);
					default -> {
					}
				}
			}
			Map<String, Situacao> esperado = switch (estado) {
				case "pendente" -> Map.of("aprovar", Situacao.MARCADO, "remarcar", Situacao.PENDENTE, "cancelar", Situacao.CANCELADO);
				case "marcado" -> Map.of("confirmar", Situacao.CONFIRMADO, "remarcar", Situacao.MARCADO, "cancelar", Situacao.CANCELADO);
				case "confirmado" -> Map.of("remarcar", Situacao.MARCADO, "cancelar", Situacao.CANCELADO);
				case "atendido" -> Map.of("faltou", Situacao.FALTOU);
				case "faltou" -> Map.of("atendido", Situacao.ATENDIDO);
				default -> Map.of();
			};
			for (int i = 0; i < acoes.length; i++) {
				String acao = acoes[i];
				long id = ids.get(i);
				long eventos = t.consultar("SELECT count(*) FROM agenda_evento WHERE compromisso_id = " + id);
				long ocup = t.consultar("SELECT count(*) FROM agenda_ocupacao WHERE compromisso_id = " + id);
				Situacao antes = t.repositorio.compromisso(id, false).orElseThrow().situacao();
				Runnable run = () -> {
					switch (acao) {
						case "aprovar" -> t.operacoes.aprovar(id, autor);
						case "confirmar" -> t.operacoes.confirmar(id, autor);
						case "remarcar" -> t.operacoes.remarcar(id, h("2026-10-27T10:00"), null, autor);
						case "cancelar" -> t.operacoes.cancelar(id, autor);
						case "atendido" -> t.operacoes.marcarAtendido(id, autor);
						default -> t.operacoes.marcarFalta(id, autor);
					}
				};
				String rotulo = estado + " + " + acao;
				if (esperado.containsKey(acao)) {
					run.run();
					assertThat(t.repositorio.compromisso(id, false).orElseThrow().situacao()).as(rotulo).isEqualTo(esperado.get(acao));
					assertThat(t.consultar("SELECT count(*) FROM agenda_evento WHERE compromisso_id = " + id)).as(rotulo + ": um evento")
							.isEqualTo(eventos + 1);
				}
				else {
					assertThat(codigo(run)).as(rotulo).isEqualTo("transicao_invalida");
					assertThat(t.repositorio.compromisso(id, false).orElseThrow().situacao()).as(rotulo + ": situação intacta").isEqualTo(antes);
					assertThat(t.consultar("SELECT count(*) FROM agenda_evento WHERE compromisso_id = " + id)).as(rotulo + ": sem evento").isEqualTo(eventos);
					assertThat(t.consultar("SELECT count(*) FROM agenda_ocupacao WHERE compromisso_id = " + id)).as(rotulo + ": ocupações intactas")
							.isEqualTo(ocup);
				}
			}
		}
	}

	@Test
	void QA_remarcar_para_o_mesmo_horario_e_aceito_para_equipe_e_para_ia() {
		var t = AgendaDeTeste.nova();
		var c = t.operacoes.marcar(t.pedidoDoPainel(terca("15:00")));
		assertThat(t.operacoes.remarcar(c.id(), terca("15:00"), null, Autor.painel(7)).inicio()).isEqualTo(terca("15:00"));
		assertThat(t.operacoes.remarcar(c.id(), terca("15:00"), null, Autor.ia()).inicio()).isEqualTo(terca("15:00"));
		assertThat(t.consultar("SELECT count(*) FROM agenda_ocupacao WHERE compromisso_id = " + c.id())).isEqualTo(1);
	}

	@Test
	void QA_cancelar_duas_vezes_grava_um_so_evento() {
		var t = AgendaDeTeste.nova();
		var c = t.operacoes.marcar(t.pedidoDoPainel(terca("15:00")));
		t.operacoes.cancelar(c.id(), Autor.painel(7));
		assertThat(codigo(() -> t.operacoes.cancelar(c.id(), Autor.painel(7)))).isEqualTo("transicao_invalida");
		assertThat(t.consultar("SELECT count(*) FROM agenda_evento WHERE tipo = 'cancelado'")).isEqualTo(1);
	}

	@Test
	void QA_remarcar_compromisso_de_servico_desativado_e_recusado_como_no_marcar() {
		var t = AgendaDeTeste.nova();
		var c = t.operacoes.marcar(t.pedidoDoPainel(terca("15:00")));
		t.configuracao.salvarServico(new Servico(t.corteId, t.agendaId, "Corte", 60, null, null, 0, true, "", false, List.of(t.carlaId)));
		assertThat(codigo(() -> t.operacoes.marcar(t.pedidoDoPainel(terca("16:00"))))).isEqualTo("nao_encontrado");
		assertThat(AgendaDeTeste.erro(() -> t.operacoes.remarcar(c.id(), terca("16:00"), null, Autor.painel(7))).codigo())
				.as("DA10: serviço ativo para todas as origens")
				.isEqualTo("nao_encontrado");
	}

	// --- texto e unicode ---

	private static final String EMOJI = "😀";

	@Test
	void QA_unicode_limites_contam_pontos_de_codigo_e_nao_unidades_utf16() {
		var t = AgendaDeTeste.nova();
		var ok = t.com(t.pedidoDoPainel(terca("15:00")), null, false, false, null, null);
		var c = t.operacoes.marcar(new PedidoDeMarcacao(ok.agendaId(), ok.servicoId(), null, ok.inicio(), null, null,
				new PedidoDeMarcacao.Contato(null, EMOJI.repeat(120), "5500000000101"),
				Origem.PAINEL, false, false, EMOJI.repeat(300), null, ok.autor()));
		assertThat(c.contatoNome().codePointCount(0, c.contatoNome().length())).isEqualTo(120);
		var longo = new PedidoDeMarcacao(ok.agendaId(), ok.servicoId(), null, terca("16:00"), null, null,
				new PedidoDeMarcacao.Contato(null, EMOJI.repeat(121), null), Origem.PAINEL,
				false, false, "", null, ok.autor());
		assertThat(((ErrosDeValidacao) catchThrowable(() -> t.operacoes.marcar(longo))).campos()).containsKey("contato_nome");
		// a nota para a IA aceita 200 pontos de código: 150 emojis são 300 unidades UTF-16
		var servico = t.configuracao.salvarServico(new Servico(null, t.agendaId, "S", 30, null, null, 0, true, EMOJI.repeat(150), true, List.of(t.carlaId)));
		assertThat(servico.id()).isPositive();
		assertThatThrownBy(
				() -> t.configuracao.salvarServico(new Servico(null, t.agendaId, "S", 30, null, null, 0, true, EMOJI.repeat(201), true, List.of(t.carlaId))))
				.isInstanceOf(ErrosDeValidacao.class);
	}

	@Test
	void QA_unicode_nome_so_de_espacos_e_recusado_em_agenda_recurso_servico_e_contato() {
		var t = AgendaDeTeste.nova();
		assertThatThrownBy(() -> t.configuracao.salvarAgenda(Agenda.padrao("   ", "America/Sao_Paulo", AgendaDeTeste.SEG_A_SEX)))
				.isInstanceOf(ErrosDeValidacao.class);
		assertThatThrownBy(() -> t.configuracao.salvarRecurso(new Recurso(null, t.agendaId, Tipo.SALA, "   ", null, 0, true)))
				.isInstanceOf(ErrosDeValidacao.class);
		assertThatThrownBy(() -> t.configuracao.salvarServico(new Servico(null, t.agendaId, "\t ", 30, null, null, 0, true, "", true, List.of())))
				.isInstanceOf(ErrosDeValidacao.class);
		var p = t.pedidoDoPainel(terca("15:00"));
		var branco = new PedidoDeMarcacao(p.agendaId(), p.servicoId(), null, p.inicio(), null, null, new PedidoDeMarcacao.Contato(null, "   ", null),
				Origem.PAINEL, false, false, "", null, p.autor());
		assertThatThrownBy(() -> t.operacoes.marcar(branco)).isInstanceOf(ErrosDeValidacao.class);
	}

	@Test
	void QA_unicode_caractere_nulo_no_nome_vira_erro_de_validacao_e_nao_excecao_de_sql() {
		var t = AgendaDeTeste.nova();
		var p = t.pedidoDoPainel(terca("15:00"));
		var nulo = new PedidoDeMarcacao(p.agendaId(), p.servicoId(), null, p.inicio(), null, null, new PedidoDeMarcacao.Contato(null, "Ana\u0000Silva", null),
				Origem.PAINEL, false, false, "",
				null, p.autor());
		assertThatThrownBy(() -> t.operacoes.marcar(nulo)).isInstanceOf(ErrosDeValidacao.class);
		assertThat(t.contar("agenda_compromisso")).isZero();
	}

	@Test
	void QA_telefone_malformado_e_recusado_e_o_limite_8_a_20_digitos_vale() {
		var t = AgendaDeTeste.nova();
		int[] hora = {9};
		for (String ruim : List.of("1234567", "123456789012345678901", "5511 99999", "5511999990000 ", "+5511999990000", "١٢٣٤٥٦٧٨", "abcdefgh")) {
			var p = t.pedidoDoPainel(terca("15:00"));
			var pedido = new PedidoDeMarcacao(p.agendaId(), p.servicoId(), null, p.inicio(), null, null, new PedidoDeMarcacao.Contato(null, "Ana", ruim),
					Origem.PAINEL, false, false, "", null,
					p.autor());
			assertThat(((ErrosDeValidacao) catchThrowable(() -> t.operacoes.marcar(pedido))).campos()).as(ruim).containsKey("contato_telefone");
		}
		for (String bom : List.of("12345678", "12345678901234567890")) {
			var p = t.pedidoDoPainel(terca(String.format("%02d:00", hora[0]++)));
			var pedido = new PedidoDeMarcacao(p.agendaId(), p.servicoId(), null, p.inicio(), null, null, new PedidoDeMarcacao.Contato(null, "Ana", bom),
					Origem.PAINEL, false, false, "", null,
					p.autor());
			assertThat(t.operacoes.marcar(pedido).contatoTelefone()).isEqualTo(bom);
		}
	}

	@Test
	void QA_compromisso_livre_titulo_em_branco_ou_81_pontos_e_sem_recurso_sao_recusados() {
		var t = AgendaDeTeste.nova();
		Map<Tipo, Long> pro = Map.of(Tipo.PROFISSIONAL, t.carlaId);
		for (String titulo : new String[]{"   ", EMOJI.repeat(81), null}) {
			var p = new PedidoDeMarcacao(t.agendaId, null, titulo, terca("15:00"), terca("16:00"), pro, new PedidoDeMarcacao.Contato(null, "Ana", null),
					Origem.PAINEL, false, false, "", null,
					Autor.painel(7));
			assertThatThrownBy(() -> t.operacoes.marcar(p)).isInstanceOf(ErrosDeValidacao.class);
		}
		var semRecurso = new PedidoDeMarcacao(t.agendaId, null, "Reunião", terca("15:00"), terca("16:00"), Map.of(),
				new PedidoDeMarcacao.Contato(null, "Ana", null), Origem.PAINEL, false, false,
				"", null, Autor.painel(7));
		assertThatThrownBy(() -> t.operacoes.marcar(semRecurso)).isInstanceOf(ErrosDeValidacao.class);
		var ok = new PedidoDeMarcacao(t.agendaId, null, EMOJI.repeat(80), terca("15:00"), terca("16:00"), pro, new PedidoDeMarcacao.Contato(null, "Ana", null),
				Origem.PAINEL, false, false, "",
				null, Autor.painel(7));
		assertThat(t.operacoes.marcar(ok).titulo()).isEqualTo(EMOJI.repeat(80));
		var fimInvertido = new PedidoDeMarcacao(t.agendaId, null, "x", terca("17:00"), terca("17:00"), pro, new PedidoDeMarcacao.Contato(null, "Ana", null),
				Origem.PAINEL, false, false, "", null,
				Autor.painel(7));
		assertThat(((ErrosDeValidacao) catchThrowable(() -> t.operacoes.marcar(fimInvertido))).campos()).containsKey("fim");
	}

	// --- retenção e anonimização no limite ---

	@Test
	void QA_retencao_no_milissegundo_do_limite_fica_e_um_milissegundo_depois_sai_com_a_cascata() {
		var t = AgendaDeTeste.nova();
		var c = t.operacoes.marcar(t.pedidoDoPainel(terca("15:00")));
		var futuro = t.operacoes.marcar(t.pedidoDoPainel(h("2027-01-12T10:00")));
		var b = t.operacoes.bloquear(new PedidoDeBloqueio(t.agendaId, null, terca("10:00"), terca("11:00"), "x", Autor.painel(7)));
		Instant limiteDoCompromisso = c.fim().plus(Duration.ofDays(365));
		assertThat(t.retencao.expurgar(limiteDoCompromisso.minusMillis(1)).get("compromissos")).isZero();
		assertThat(t.retencao.expurgar(limiteDoCompromisso).get("compromissos")).as("fim exatamente no prazo fica").isZero();
		assertThat(t.contar("agenda_compromisso")).isEqualTo(2);
		var contagem = t.retencao.expurgar(limiteDoCompromisso.plusMillis(1));
		assertThat(contagem.get("compromissos")).isEqualTo(1L);
		assertThat(t.contar("agenda_compromisso")).isEqualTo(1);
		assertThat(t.consultar("SELECT count(*) FROM agenda_ocupacao WHERE compromisso_id = " + c.id())).isZero();
		assertThat(t.consultar("SELECT count(*) FROM agenda_evento WHERE compromisso_id = " + c.id())).isZero();
		assertThat(t.repositorio.compromisso(futuro.id(), false)).isPresent();
		assertThat(t.retencao.expurgar(limiteDoCompromisso.plusMillis(1)).values()).as("idempotente").containsOnly(0L);
		assertThat(b.id()).isPositive();
	}

	@Test
	void QA_anonimizar_titular_sem_formas_nem_conversa_nao_toca_em_nada_e_formas_hostis_sao_parametros() {
		var t = AgendaDeTeste.nova();
		t.operacoes.marcar(t.pedidoDoPainel(terca("15:00")));
		assertThat(t.retencao.anonimizarTitular(1, null, List.of())).isZero();
		assertThat(t.retencao.anonimizarTitular(1, null, List.of("x') OR 1=1 --"))).isZero();
		assertThat(t.consultar("SELECT count(*) FROM agenda_compromisso WHERE contato_nome = 'Ana Teste'")).isEqualTo(1);
		assertThat(t.retencao.anonimizarTitular(1, 999L, List.of())).isZero();
	}
}
