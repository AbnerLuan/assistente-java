package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agenda.Autor;
import br.com.confirmia.assistente.agenda.ErroDaAgenda;
import br.com.confirmia.assistente.agenda.Oferta;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;

/**
 * QA da AG6, concorrência: a mesma pessoa entrando muitas vezes ao mesmo tempo; o "sim" repetido em paralelo; aceitar durante o cancelamento ou a saída pelo painel; dois laços com a expiração do
 * pendente. Invariantes: nunca dois compromissos no mesmo horário, nunca entrada {@code atendida} com o compromisso cancelado por uma saída, nunca exceção que não seja de domínio.
 */
class QaEsperaConcorrenciaTest extends BaseDaEspera {

	private static final String INICIO_SQL = "wa_msg_id LIKE 'espera:%'";

	private <T> List<Object> emPar(List<Callable<T>> tarefas) throws Exception {
		var largada = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(tarefas.size());
		try {
			var futuros = new ArrayList<Future<Object>>();
			for (Callable<T> t : tarefas) {
				futuros.add(pool.submit(ContextoDoCliente.propagar((Callable<Object>) () -> {
					largada.await();
					try {
						return t.call();
					}
					catch (ErroDaAgenda erro) {
						return erro;
					}
				})));
			}
			largada.countDown();
			var saidas = new ArrayList<Object>();
			for (var f : futuros) {
				saidas.add(f.get(90, TimeUnit.SECONDS));
			}
			return saidas;
		}
		finally {
			pool.shutdownNow();
		}
	}

	/** Zera a fila entre as rodadas de um mesmo teste: ninguém espera e nenhuma vaga resta. */
	private void limparAFila() {
		semearAg("UPDATE agenda_espera SET situacao = 'saiu', ofertado_inicio = NULL, ofertado_ate = NULL WHERE situacao IN ('ativa', 'ofertada')",
				"UPDATE agenda_vaga SET processada_em = now() WHERE processada_em IS NULL",
				// a Ana com marcado futuro do serviço encerraria a entrada da rodada seguinte como atendida (DG6.6): a rodada começa sem compromisso vivo
				"DELETE FROM agenda_ocupacao WHERE compromisso_id IN (SELECT id FROM agenda_compromisso WHERE situacao IN ('marcado', 'pendente', 'confirmado'))",
				"UPDATE agenda_compromisso SET situacao = 'cancelado' WHERE situacao IN ('marcado', 'pendente', 'confirmado')");
	}

	private long ocupacoes() {
		return contarDaAgenda("agenda_ocupacao");
	}

	@Test
	void cag6_8_a_mesma_pessoa_entrando_dez_vezes_ao_mesmo_tempo_cria_uma_entrada_so() throws Exception {
		long ana = conversaDe(CLI, "Ana");
		var tarefas = new ArrayList<Callable<Object>>();
		for (int i = 0; i < 10; i++) {
			tarefas.add(() -> espera.entrar(new br.com.confirmia.assistente.agenda.PedidoDeEspera(1, 1, null, ana, dias(), periodos(),
					br.com.confirmia.assistente.agenda.Origem.PAINEL)));
		}
		var saidas = emPar(tarefas);
		long criadas = saidas.stream().filter(o -> o instanceof br.com.confirmia.assistente.agenda.Entrada).count();
		assertThat(criadas).isEqualTo(1);
		assertThat(saidas.stream().filter(o -> o instanceof ErroDaAgenda).map(o -> ((ErroDaAgenda) o).codigo())).as("as outras recebem ja_na_lista")
				.allMatch("ja_na_lista"::equals);
		assertThat(contarDaAgenda("agenda_espera")).isEqualTo(1);
	}

	@Test
	void cag6_6_o_sim_repetido_em_paralelo_marca_uma_vez_so() throws Exception {
		long ana = conversaDe(CLI, "Ana");
		entrar(ana, dias(), periodos());
		liberar(ocupar(quintaProxima(15, 0)));
		assertThat(lacoDaEspera.voltarEmCadaCliente()).isEqualTo(1);
		Oferta oferta = espera.ofertaAberta(ana, 1, quintaProxima(15, 0)).orElseThrow();

		var tarefas = new ArrayList<Callable<Object>>();
		for (int i = 0; i < 4; i++) {
			tarefas.add(() -> espera.aceitar(oferta, false, Autor.ia()));
		}
		var saidas = emPar(tarefas);

		assertThat(saidas.stream().filter(o -> !(o instanceof ErroDaAgenda) && !(o instanceof br.com.confirmia.assistente.agenda.Compromisso)))
				.as("só sucesso ou erro de domínio").isEmpty();
		assertThat(saidas.stream().filter(o -> o instanceof br.com.confirmia.assistente.agenda.Compromisso).count()).as("ao menos um aceite")
				.isGreaterThanOrEqualTo(1);
		assertThat(jdbc.sql("SELECT situacao FROM agenda_compromisso WHERE " + INICIO_SQL).query(String.class).single()).isEqualTo("marcado");
		assertThat(jdbc.sql("SELECT count(*) FROM agenda_evento WHERE tipo = 'aprovado' AND compromisso_id = ?").param(oferta.compromissoId()).query(Long.class)
				.single())
				.as("uma aprovação só").isEqualTo(1);
		assertThat(ocupacoes()).isEqualTo(1);
		assertThat(contarDaAgenda("agenda_compromisso")).as("nenhum compromisso novo").isEqualTo(2);
	}

	@Test
	void cag6_6_aceitar_enquanto_a_equipe_cancela_nunca_deixa_ocupacao_orfa_nem_marcado_sem_ocupacao() throws Exception {
		long ana = conversaDe(CLI, "Ana");
		for (int rodada = 0; rodada < 8; rodada++) {
			limparAFila();
			var inicio = quintaProxima(9 + rodada, 0);
			entrar(ana, dias(), periodos());
			liberar(ocupar(inicio));
			assertThat(voltaDaEspera(400)).as("rodada " + rodada).isEqualTo(1);
			Oferta oferta = espera.ofertaAberta(ana, 1, inicio).orElseThrow();

			var saidas = emPar(List.<Callable<Object>>of(() -> espera.aceitar(oferta, false, Autor.ia()),
					() -> operacoesDaAgenda.cancelar(oferta.compromissoId(), Autor.painel(7))));
			assertThat(saidas.stream().filter(o -> o instanceof Throwable && !(o instanceof ErroDaAgenda))).isEmpty();

			String situacao = jdbc.sql("SELECT situacao FROM agenda_compromisso WHERE id = ?").param(oferta.compromissoId()).query(String.class).single();
			long ocupa = jdbc.sql("SELECT count(*) FROM agenda_ocupacao WHERE compromisso_id = ?").param(oferta.compromissoId()).query(Long.class).single();
			String eventos = jdbc.sql("SELECT string_agg(tipo || '/' || origem, ',' ORDER BY id) FROM agenda_evento WHERE compromisso_id = ?")
					.param(oferta.compromissoId()).query(String.class)
					.single();
			assertThat(ocupa)
					.as("rodada " + rodada + ": ocupação só com o compromisso vivo (situação " + situacao + ", eventos " + eventos + ", saídas " + saidas + ")")
					.isEqualTo(situacao.equals("cancelado") ? 0 : 1);
			assertThat(situacao).isIn("marcado", "cancelado");
			// depois de acomodado, a conferência deixa a entrada coerente com o compromisso
			lacoDaEspera.voltarEmCadaCliente();
			espera.reconciliar(relogio.instant());
			String entrada = jdbc
					.sql("SELECT situacao FROM agenda_espera WHERE conversa_id = ? AND situacao IN ('atendida','ativa','ofertada') ORDER BY id DESC LIMIT 1")
					.param(ana)
					.query(String.class).optional().orElse("-");
			if (situacao.equals("marcado")) {
				assertThat(entrada).as("rodada " + rodada + ": marcado => atendida").isEqualTo("atendida");
			}
		}
	}

	@Test
	void cag6_6_aceitar_enquanto_a_pessoa_sai_da_lista_nunca_os_dois_dao_certo() throws Exception {
		long ana = conversaDe(CLI, "Ana");
		for (int rodada = 0; rodada < 12; rodada++) {
			limparAFila();
			var inicio = quintaProxima(9 + (rodada % 8), 0);
			if (rodada >= 8) {
				inicio = emSp(29, 9 + (rodada - 8), 0);
			}
			var entrada = entrar(ana, dias(), periodos());
			final var ini = inicio;
			liberar(ocupar(ini));
			assertThat(voltaDaEspera(400)).as("rodada " + rodada).isEqualTo(1);
			Oferta oferta = espera.ofertaAberta(ana, 1, ini).orElseThrow();

			var saidas = emPar(List.<Callable<Object>>of(() -> espera.aceitar(oferta, false, Autor.ia()), () -> {
				espera.sair(entrada.id(), Autor.painel(7));
				return "saiu";
			}));
			boolean aceitou = saidas.get(0) instanceof br.com.confirmia.assistente.agenda.Compromisso;
			boolean saiu = "saiu".equals(saidas.get(1));
			assertThat(saidas.stream().filter(o -> o instanceof Throwable && !(o instanceof ErroDaAgenda))).isEmpty();
			String situacao = jdbc.sql("SELECT situacao FROM agenda_compromisso WHERE id = ?").param(oferta.compromissoId()).query(String.class).single();
			String estadoDaEntrada = situacaoDaEntrada(entrada.id());
			assertThat(aceitou && saiu).as("rodada " + rodada + ": aceitou E saiu; compromisso final " + situacao + ", entrada final " + estadoDaEntrada)
					.isFalse();
			if (aceitou) {
				assertThat(situacao).as("rodada " + rodada + ": quem recebeu 'marcado' continua marcado").isEqualTo("marcado");
			}
			if (saiu) {
				assertThat(situacao).as("rodada " + rodada + ": quem saiu não fica com horário").isEqualTo("cancelado");
			}
		}
	}

	@Test
	void cag6_2_dois_lacos_e_a_expiracao_ao_mesmo_tempo_mantem_uma_oferta_e_nunca_repete_mensagem() throws Exception {
		long ana = conversaDe(CLI, "Ana");
		long bia = conversaDe(CLI2, "Bia");
		long carlos = conversaDe(CLI3, "Carlos");
		var a = entrar(ana, dias(), periodos());
		entrar(bia, dias(), periodos());
		entrar(carlos, dias(), periodos());
		liberar(ocupar(quintaProxima(15, 0)));
		assertThat(lacoDaEspera.voltarEmCadaCliente()).isEqualTo(1);
		assertThat(situacaoDaEntrada(a.id())).isEqualTo("ofertada");

		relogio.avancar(Duration.ofMinutes(31));
		emPar(List.<Callable<Object>>of(() -> lacoDaEspera.voltarEmCadaCliente(), () -> lacoDaEspera.voltarEmCadaCliente(),
				() -> operacoesDaAgenda.expirarVencidos()));
		for (int i = 0; i < 3; i++) {
			voltaDaEspera(400);
		}

		assertThat(ofertasEmAberto()).as("exatamente uma oferta em aberto").isEqualTo(1);
		assertThat(ocupacoes()).isEqualTo(1);
		assertThat(jdbc.sql("SELECT count(*) FROM agenda_espera WHERE situacao = 'ofertada'").query(Long.class).single()).isEqualTo(1);
		assertThat(ofertasRecebidas(CLI)).as("a Ana não recebe o mesmo início de novo").hasSize(1);
		assertThat(ofertasRecebidas(CLI2).size() + ofertasRecebidas(CLI3).size()).as("um só da fila recebeu").isEqualTo(1);
		assertThat(situacaoDaEntrada(a.id())).isEqualTo("ativa");
		assertThat(jdbc.sql(
				"SELECT count(*) FROM (SELECT referencia_inicio, espera_id FROM agenda_envio WHERE tipo = 'oferta_da_espera' GROUP BY 1, 2 HAVING count(*) > 1) x")
				.query(Long.class).single()).as("nenhuma reserva duplicada").isZero();
	}
}
