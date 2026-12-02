package br.com.confirmia.assistente.atendimento.agenda;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.agenda.FiltroDaOferta;
import br.com.confirmia.assistente.base.cliente.ContextoDoCliente;

/**
 * CAG6.2: nunca duas ofertas do mesmo horário em aberto. Com três entradas compatíveis e dois laços simultâneos há exatamente uma oferta (um pendente, uma entrada ofertada, uma mensagem),
 * sem trava nova: a restrição de exclusão do banco e a reivindicação da entrada garantem.
 */
class OfertaUnicaTest extends BaseDaEspera {

	@Test
	void cag6_2_tres_entradas_e_dois_lacos_ao_mesmo_tempo_dao_uma_oferta_so() throws Exception {
		long a = conversaDe(CLI, "Ana");
		long b = conversaDe(CLI2, "Bia");
		long c = conversaDe(CLI3, "Carlos");
		entrar(a, dias(), periodos());
		entrar(b, dias(), periodos());
		entrar(c, dias(), periodos());
		liberar(ocupar(quintaProxima(15, 0)));

		var largada = new CountDownLatch(1);
		var pool = Executors.newFixedThreadPool(2);
		try {
			Future<Integer> um = pool.submit(() -> {
				largada.await();
				return lacoDaEspera.voltarEmCadaCliente();
			});
			Future<Integer> dois = pool.submit(() -> {
				largada.await();
				return lacoDaEspera.voltarEmCadaCliente();
			});
			largada.countDown();
			int total = um.get(90, TimeUnit.SECONDS) + dois.get(90, TimeUnit.SECONDS);
			assertThat(total).as("só uma oferta em todo o par de voltas").isEqualTo(1);
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(ofertasEmAberto()).isEqualTo(1);
		assertThat(jdbc.sql("SELECT count(*) FROM agenda_espera WHERE situacao = 'ofertada'").query(Long.class).single()).isEqualTo(1);
		assertThat(ofertasRecebidas(CLI).size() + ofertasRecebidas(CLI2).size() + ofertasRecebidas(CLI3).size()).isEqualTo(1);
		assertThat(contarDaAgenda("agenda_ocupacao")).isEqualTo(1);
	}

	@Test
	void cag6_2_duas_chamadas_do_ofertar_na_mesma_vaga_criam_uma_oferta() throws Exception {
		long a = conversaDe(CLI, "Ana");
		long b = conversaDe(CLI2, "Bia");
		entrar(a, dias(), periodos());
		entrar(b, dias(), periodos());
		liberar(ocupar(quintaProxima(15, 0)));
		long vaga = espera.vagasPendentes(10).getFirst().id();

		var largada = new CountDownLatch(1);
		var pool = Executors.newFixedThreadPool(2);
		try {
			Future<Boolean> um = pool.submit(ContextoDoCliente.propagar((Callable<Boolean>) () -> {
				largada.await();
				return espera.ofertar(vaga, relogio.instant(), FiltroDaOferta.TODOS).oferta().isPresent();
			}));
			Future<Boolean> dois = pool.submit(ContextoDoCliente.propagar((Callable<Boolean>) () -> {
				largada.await();
				return espera.ofertar(vaga, relogio.instant(), FiltroDaOferta.TODOS).oferta().isPresent();
			}));
			largada.countDown();
			int ofertas = (um.get(90, TimeUnit.SECONDS) ? 1 : 0) + (dois.get(90, TimeUnit.SECONDS) ? 1 : 0);
			assertThat(ofertas).as("a segunda chamada acha o horário tomado e a segunda entrada leva outro, nunca o mesmo").isLessThanOrEqualTo(1);
		}
		finally {
			pool.shutdownNow();
		}
		assertThat(ofertasEmAberto()).isEqualTo(1);
		assertThat(contarDaAgenda("agenda_ocupacao")).isEqualTo(1);
	}
}
