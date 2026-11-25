package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import br.com.confirmia.assistente.base.teste.Propaga;

/**
 * CA08.10 (D8): envios em dúvida, em memória por (numero_id, identidade(jid) ou jid), com o texto e o instante monotônico;
 * vencem em 600 s (agora - t < 600). ecoEmDuvida consome um registro por eco e nunca casa texto vazio. Fonte: canal.py:43-96,
 * test_revisao_final_05_07.py (test_a_*) e test_qa_revisao_final.py.
 */
@Timeout(60)
class EnviosEmDuvidaTest extends BaseComEvolution {

	private static final String CHAT = "5500000000010@s.whatsapp.net";

	private void passar(long segundos) {
		relogio.monotonico().avancar(Duration.ofSeconds(segundos));
	}

	@Test
	void ca08_10_o_registro_casa_uma_vez_por_eco() {
		emDuvida.registrar(idPrincipal, CHAT, "Olá!");
		assertThat(emDuvida.quantos()).isEqualTo(1);
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, CHAT, "Olá!")).isTrue();
		assertThat(emDuvida.quantos()).isZero();
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, CHAT, "Olá!")).isFalse();
	}

	// port: test_a_cada_envio_reconhece_um_eco_so
	@Test
	void ca08_10_cada_envio_reconhece_um_eco_so_o_segundo_com_o_mesmo_texto_e_de_outra_origem() {
		emDuvida.registrar(idPrincipal, CHAT, "ok");
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, CHAT, "ok")).isTrue();
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, CHAT, "ok")).isFalse();
	}

	// port: test_a_registro_e_do_numero_e_do_chat
	@Test
	void ca08_10_o_registro_e_do_numero_e_do_chat() {
		long beta = numeroBeta();
		emDuvida.registrar(beta, CHAT, "Olá!");
		emDuvida.registrar(idPrincipal, TERCEIRO, "Olá!");
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, CHAT, "Olá!")).isFalse();
		assertThat(emDuvida.quantos()).isEqualTo(2);
		assertThat(emDuvida.ecoEmDuvida(beta, CHAT, "Olá!")).isTrue();
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, TERCEIRO, "Olá!")).isTrue();
	}

	@Test
	void ca08_10_o_texto_precisa_ser_exatamente_igual() {
		emDuvida.registrar(idPrincipal, CHAT, "Já vejo isso");
		for (String outro : new String[]{"já vejo isso", "Já vejo isso ", " Já vejo isso", "Já vejo isso!", "Ja vejo isso"}) {
			assertThat(emDuvida.ecoEmDuvida(idPrincipal, CHAT, outro)).as(outro).isFalse();
		}
		assertThat(emDuvida.quantos()).isEqualTo(1);
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, CHAT, "Já vejo isso")).isTrue();
	}

	@Test
	void ca08_10_a_chave_e_a_identidade_do_chat_com_aparelho_e_lid() {
		emDuvida.registrar(idPrincipal, "5500000000010:7@s.whatsapp.net", "com aparelho");
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, CHAT, "com aparelho")).isTrue();
		emDuvida.registrar(idPrincipal, "100000000000010:3@lid", "lid com aparelho");
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, "100000000000010@lid", "lid com aparelho")).isTrue();
		// grupo: sem identidade, vale o jid
		emDuvida.registrar(idPrincipal, GRUPO, "no grupo");
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, GRUPO2, "no grupo")).isFalse();
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, GRUPO, "no grupo")).isTrue();
	}

	// port: test_qa_rf_a_texto_vazio_nunca_casa
	@Test
	void ca08_10_texto_vazio_nunca_casa() {
		emDuvida.registrar(idPrincipal, CHAT, "");
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, CHAT, "")).isFalse();
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, CHAT, "algo")).isFalse();
		assertThat(emDuvida.quantos()).isEqualTo(1);
	}

	// port: test_a_registro_vence_em_10_minutos e test_qa_rf_a_eco_em_duvida_depois_do_prazo
	@Test
	void ca08_10_599_segundos_casa_e_600_nao() {
		emDuvida.registrar(idPrincipal, CHAT, "A");
		emDuvida.registrar(idPrincipal, CHAT, "B");
		passar(599);
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, CHAT, "A")).as("599 s").isTrue();
		passar(1);
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, CHAT, "B")).as("600 s").isFalse();
		assertThat(emDuvida.quantos()).isZero();
	}

	@Test
	void ca08_10_quantos_nao_conta_o_vencido() {
		emDuvida.registrar(idPrincipal, CHAT, "A");
		assertThat(emDuvida.quantos()).isEqualTo(1);
		passar(600);
		assertThat(emDuvida.quantos()).isZero();
	}

	@Test
	void ca08_10_o_prazo_conta_de_cada_registro_e_consome_o_mais_antigo_primeiro() {
		emDuvida.registrar(idPrincipal, CHAT, "um momento");
		passar(300);
		emDuvida.registrar(idPrincipal, CHAT, "um momento");
		passar(350); // o primeiro tem 650 s (vencido), o segundo 350 s
		assertThat(emDuvida.quantos()).isEqualTo(1);
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, CHAT, "um momento")).isTrue();
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, CHAT, "um momento")).isFalse();
	}

	// port: test_qa_rf_a_duas_iguais_em_duvida_dois_ecos_e_o_terceiro_e_atendente
	@Test
	void ca08_10_dois_registros_iguais_casam_dois_ecos_e_o_terceiro_nao() {
		emDuvida.registrar(idPrincipal, CHAT, "um momento");
		emDuvida.registrar(idPrincipal, CHAT, "um momento");
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, CHAT, "um momento")).isTrue();
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, CHAT, "um momento")).isTrue();
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, CHAT, "um momento")).isFalse();
	}

	@Test
	void ca08_10_unicode_e_texto_enorme() {
		String enorme = "🎉ação ".repeat(20_000);
		emDuvida.registrar(idPrincipal, CHAT, enorme);
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, CHAT, enorme + "x")).isFalse();
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, CHAT, enorme)).isTrue();
	}

	@Test
	void ca08_10_concorrencia_registra_e_consome_sem_perder_nem_duplicar() throws Exception {
		int n = 200;
		var pool = Executors.newFixedThreadPool(32);
		try {
			var registros = new ArrayList<Future<?>>();
			for (int i = 0; i < n; i++) {
				registros.add(pool.submit(Propaga.run(() -> emDuvida.registrar(idPrincipal, CHAT, "igual"))));
			}
			for (var f : registros) {
				f.get(20, TimeUnit.SECONDS);
			}
			assertThat(emDuvida.quantos()).isEqualTo(n);
			var casaram = new AtomicInteger();
			var largada = new CountDownLatch(1);
			var consumos = new ArrayList<Future<?>>();
			for (int i = 0; i < n + 50; i++) {
				consumos.add(pool.submit(Propaga.call(() -> {
					largada.await();
					if (emDuvida.ecoEmDuvida(idPrincipal, CHAT, "igual")) {
						casaram.incrementAndGet();
					}
					return null;
				})));
			}
			largada.countDown();
			for (var f : consumos) {
				f.get(20, TimeUnit.SECONDS);
			}
			assertThat(casaram.get()).as("cada registro casa exatamente um eco").isEqualTo(n);
			assertThat(emDuvida.quantos()).isZero();
		}
		finally {
			pool.shutdownNow();
		}
	}
}
