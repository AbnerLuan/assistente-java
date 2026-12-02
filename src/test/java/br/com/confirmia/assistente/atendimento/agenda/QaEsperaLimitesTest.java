package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agenda.Autor;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.Origem;
import br.com.confirmia.assistente.agenda.PedidoDeEspera;
import br.com.confirmia.assistente.agenda.PedidoDeMarcacao;
import br.com.confirmia.assistente.agenda.Tipo;

/**
 * QA da AG6, limites: a antecedência de 2 h no minuto exato, o horário que não cabe na vaga por 1 minuto, {@code valido_ate} na virada do dia no fuso da agenda (e não em UTC), o teto do número
 * cheio, e referências inválidas na entrada do domínio (recurso de outra agenda, serviço de outra agenda, conversa inexistente).
 */
class QaEsperaLimitesTest extends BaseDaEspera {

	// --- antecedência de 2 h ---

	@Test
	void cag6_7_horario_exatamente_a_duas_horas_ainda_e_ofertado() {
		long ana = conversaDe(CLI, "Ana");
		entrar(ana, dias(), periodos());
		liberar(ocupar(quintaProxima(15, 0)));
		relogio.definir(LocalDateTime.of(2026, 10, 22, 13, 0, 0));

		assertThat(lacoDaEspera.voltarEmCadaCliente()).as("15:00 às 13:00:00: exatamente 2 h").isEqualTo(1);
		assertThat(ofertasRecebidas(CLI)).hasSize(1);
	}

	@Test
	void cag6_7_horario_a_um_segundo_de_duas_horas_nao_e_ofertado_e_a_vaga_e_descartada() {
		long ana = conversaDe(CLI, "Ana");
		var a = entrar(ana, dias(), periodos());
		liberar(ocupar(quintaProxima(15, 0)));
		relogio.definir(LocalDateTime.of(2026, 10, 22, 13, 0, 1));

		assertThat(lacoDaEspera.voltarEmCadaCliente()).isZero();
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(ofertasEmAberto()).isZero();
		assertThat(situacaoDaEntrada(a.id())).isEqualTo("ativa");
		assertThat(vagasPendentes()).as("fora do alcance: a vaga é descartada, não fica na fila para sempre").isZero();
	}

	@Test
	void cag6_7_vaga_que_termina_antes_do_alcance_e_descartada_sem_oferta() {
		long ana = conversaDe(CLI, "Ana");
		entrar(ana, dias(), periodos());
		liberar(ocupar(quintaProxima(15, 0)));
		relogio.definir(LocalDateTime.of(2026, 10, 22, 15, 30, 0));
		assertThat(lacoDaEspera.voltarEmCadaCliente()).isZero();
		assertThat(vagasPendentes()).isZero();
		relogio.definir(LocalDateTime.of(2026, 10, 23, 9, 0, 0));
		assertThat(lacoDaEspera.voltarEmCadaCliente()).as("passado: nunca é ofertado depois").isZero();
	}

	// --- cabe inteiro na vaga ---

	private void servico(long id, String nome, int duracao) {
		semearAg("INSERT INTO agenda_servico (id, agenda_id, nome, duracao_min, ia_pode_marcar) VALUES (" + id + ", 1, '" + nome + "', " + duracao + ", true)",
				"INSERT INTO agenda_servico_recurso (agenda_id, servico_id, recurso_id) VALUES (1, " + id + ", 1)");
	}

	private long ocuparCom(long servicoId, Instant inicio) {
		return operacoesDaAgenda.marcar(new PedidoDeMarcacao(1, servicoId, null, inicio, null, Map.of(Tipo.PROFISSIONAL, 1L),
				new PedidoDeMarcacao.Contato(null, "Ocupante", "5542988880000"), Origem.PAINEL, false, false, "", null, Autor.painel(7))).id();
	}

	private br.com.confirmia.assistente.agenda.Entrada entrarNoServico(long conversa, long servicoId) {
		relogio.avancar(Duration.ofSeconds(1));
		return espera.entrar(new PedidoDeEspera(1, servicoId, null, conversa, dias(), periodos(), Origem.PAINEL));
	}

	@Test
	void cag6_3_servico_de_61_minutos_nao_cabe_na_vaga_de_60_e_o_de_60_cabe() {
		servico(2, "Longo", 61);
		long ana = conversaDe(CLI, "Ana");
		long bia = conversaDe(CLI2, "Bia");
		var longo = entrarNoServico(ana, 2);
		var corte = entrarNoServico(bia, 1);
		liberar(ocupar(quintaProxima(15, 0)));

		assertThat(lacoDaEspera.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(enviadasAo(CLI)).as("1 minuto a mais que a vaga: nada").isEmpty();
		assertThat(situacaoDaEntrada(longo.id())).isEqualTo("ativa");
		assertThat(ofertasRecebidas(CLI2)).as("o de 60 min cabe exato").hasSize(1);
		assertThat(situacaoDaEntrada(corte.id())).isEqualTo("ofertada");
	}

	@Test
	void cag6_3_vaga_de_59_minutos_nao_serve_ao_corte_de_60() {
		servico(3, "Curto", 59);
		long ana = conversaDe(CLI, "Ana");
		long bia = conversaDe(CLI2, "Bia");
		var corte = entrarNoServico(ana, 1);
		var curto = entrarNoServico(bia, 3);
		liberar(ocuparCom(3, quintaProxima(15, 0)));

		assertThat(lacoDaEspera.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(enviadasAo(CLI)).as("falta 1 minuto").isEmpty();
		assertThat(situacaoDaEntrada(corte.id())).isEqualTo("ativa");
		assertThat(ofertasRecebidas(CLI2)).hasSize(1);
		assertThat(situacaoDaEntrada(curto.id())).isEqualTo("ofertada");
		assertThat(
				jdbc.sql("SELECT fim - inicio = interval '59 minutes' FROM agenda_compromisso WHERE wa_msg_id LIKE 'espera:%'").query(Boolean.class).single())
				.isTrue();
	}

	// --- valido_ate e o fuso da agenda ---

	@Test
	void cag6_8_valido_ate_vence_na_meia_noite_de_sao_paulo_nao_na_de_utc() {
		long ana = conversaDe(CLI, "Ana");
		var a = entrar(ana, dias(), periodos());
		assertThat(a.validoAte()).isEqualTo(java.time.LocalDate.of(2026, 11, 14));

		// 14/11 23:30 em SP = 15/11 02:30 UTC: em SP ainda é o último dia
		relogio.definir(LocalDateTime.of(2026, 11, 14, 23, 30, 0));
		lacoDaEspera.voltarEmCadaCliente();
		assertThat(situacaoDaEntrada(a.id())).as("ainda é 14/11 em São Paulo").isEqualTo("ativa");

		relogio.definir(LocalDateTime.of(2026, 11, 15, 0, 0, 1));
		lacoDaEspera.voltarEmCadaCliente();
		assertThat(situacaoDaEntrada(a.id())).as("virou 15/11 em São Paulo").isEqualTo("expirada");
	}

	@Test
	void cag6_8_no_ultimo_dia_de_validade_ainda_recebe_oferta_e_no_dia_seguinte_nao() {
		long ana = conversaDe(CLI, "Ana");
		long bia = conversaDe(CLI2, "Bia");
		var a = entrar(ana, dias(), periodos());
		var b = entrar(bia, dias(), periodos());
		semearAg("UPDATE agenda_espera SET valido_ate = '2026-10-22' WHERE id = " + a.id(),
				"UPDATE agenda_espera SET valido_ate = '2026-10-21' WHERE id = " + b.id());
		liberar(ocupar(quintaProxima(15, 0)));
		relogio.definir(LocalDateTime.of(2026, 10, 22, 8, 30, 0));

		assertThat(lacoDaEspera.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(ofertasRecebidas(CLI)).as("valido_ate = hoje: vale").hasSize(1);
		assertThat(enviadasAo(CLI2)).as("valido_ate = ontem: não").isEmpty();
		assertThat(situacaoDaEntrada(b.id())).isEqualTo("expirada");
	}

	@Test
	void cag6_8_vencer_entradas_e_idempotente_e_nao_mexe_na_ofertada() {
		long ana = conversaDe(CLI, "Ana");
		var a = entrar(ana, dias(), periodos());
		liberar(ocupar(quintaProxima(15, 0)));
		lacoDaEspera.voltarEmCadaCliente();
		assertThat(situacaoDaEntrada(a.id())).isEqualTo("ofertada");
		assertThat(espera.vencerEntradas(java.time.LocalDate.of(2027, 1, 1))).as("a ofertada tem o pendente na mão: não vence por data").isZero();
		assertThat(situacaoDaEntrada(a.id())).isEqualTo("ofertada");
		assertThat(espera.vencerEntradas(java.time.LocalDate.of(2027, 1, 1))).isZero();
	}

	// --- teto ---

	@Test
	void cag6_7_com_40_envios_no_dia_nenhuma_oferta_sai_e_a_vaga_espera() {
		Instant hoje = emSp(15, 9, 0);
		for (int i = 0; i < 40; i++) {
			long dummy = compromisso("Antigo " + i, null, null, emSp(1, 8, 0).plus(Duration.ofMinutes(i)), "atendido");
			semearAg("INSERT INTO agenda_envio (numero_id, compromisso_id, tipo, referencia_inicio, reservada_em, estado) VALUES (" + numA + ", " + dummy
					+ ", 'confirmacao', '" + emSp(1, 8, 0).plus(Duration.ofMinutes(i)) + "', '" + hoje + "', 'enviada')");
		}
		long ana = conversaDe(CLI, "Ana");
		var a = entrar(ana, dias(), periodos());
		liberar(ocupar(quintaProxima(15, 0)));

		assertThat(lacoDaEspera.voltarEmCadaCliente()).isZero();
		assertThat(voltaDaEspera(600)).isZero();
		assertThat(enviadasAo(CLI)).isEmpty();
		assertThat(ofertasEmAberto()).as("teto cheio: nada de pendente segurando horário").isZero();
		assertThat(situacaoDaEntrada(a.id())).isEqualTo("ativa");
		assertThat(vagasPendentes()).isEqualTo(1);
	}

	// --- referências inválidas no domínio ---

	@Test
	void cag6_8_entrada_com_recurso_ou_servico_de_outra_agenda_e_recusada() {
		semearAg(
				"INSERT INTO agenda (id, nome, fuso, expediente_json, ativa, modo_ia, criado_em, atualizado_em) VALUES (2, 'Outra', 'America/Sao_Paulo', '{}', false, 'marca', now(), now())",
				"INSERT INTO agenda_recurso (id, agenda_id, tipo, nome) VALUES (20, 2, 'profissional', 'Da outra')",
				"INSERT INTO agenda_servico (id, agenda_id, nome, duracao_min, ia_pode_marcar) VALUES (20, 2, 'Servico da outra', 30, true)");
		long ana = conversaDe(CLI, "Ana");
		assertThatThrownBy(() -> espera.entrar(new PedidoDeEspera(1, 1, 20L, ana, dias(), periodos(), Origem.PAINEL))).isInstanceOfSatisfying(
				ErroDaAgenda.class,
				e -> assertThat(e.codigo()).isEqualTo("recurso_invalido"));
		assertThatThrownBy(() -> espera.entrar(new PedidoDeEspera(1, 20, null, ana, dias(), periodos(), Origem.PAINEL))).isInstanceOfSatisfying(
				ErroDaAgenda.class,
				e -> assertThat(e.codigo()).isEqualTo("nao_encontrado"));
		assertThatThrownBy(() -> espera.entrar(new PedidoDeEspera(1, 1, null, 987654321L, dias(), periodos(), Origem.PAINEL))).isInstanceOfSatisfying(
				ErroDaAgenda.class,
				e -> assertThat(e.codigo()).isEqualTo("nao_encontrado"));
		assertThatThrownBy(() -> espera.entrar(new PedidoDeEspera(2, 1, null, ana, dias(), periodos(), Origem.PAINEL))).isInstanceOf(ErroDaAgenda.class);
		assertThat(contarDaAgenda("agenda_espera")).isZero();
	}

	@Test
	void cag6_8_servico_que_a_ia_nao_marca_recusa_a_entrada_da_ia_mas_aceita_a_do_painel() {
		semearAg("INSERT INTO agenda_servico (id, agenda_id, nome, duracao_min, ia_pode_marcar) VALUES (4, 1, 'So equipe', 30, false)");
		long ana = conversaDe(CLI, "Ana");
		assertThatThrownBy(() -> espera.entrar(new PedidoDeEspera(1, 4, null, ana, dias(), periodos(), Origem.IA))).isInstanceOfSatisfying(ErroDaAgenda.class,
				e -> assertThat(e.codigo()).isEqualTo("servico_nao_marcavel_pela_ia"));
		assertThat(espera.entrar(new PedidoDeEspera(1, 4, null, ana, dias(DayOfWeek.MONDAY), periodos(), Origem.PAINEL)).id()).isPositive();
	}

	@Test
	void cag6_8_o_sistema_nunca_entra_na_lista() {
		long ana = conversaDe(CLI, "Ana");
		assertThatThrownBy(() -> espera.entrar(new PedidoDeEspera(1, 1, null, ana, dias(), periodos(), Origem.SISTEMA))).isInstanceOf(RuntimeException.class);
		assertThat(contarDaAgenda("agenda_espera")).isZero();
	}
}
