package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import br.com.confirmia.assistente.base.whatsapp.Envio;

/**
 * CA08.3 (D4): nenhuma falha do sendText lança; todas gravam o ERROR de canal.py:209 e nada em mensagem_enviada. A
 * classificação: 4xx e 3xx são "recusado" (certeza de que não saiu); 5xx, timeout de leitura e queda depois de conectar são
 * "incerto" e entram nos envios em dúvida. A conexão recusada está em {@link ConexaoRecusadaTest}.
 * Fonte: canal.py:199-216, test_envio_falho_devolve_envio_false_sem_excecao.
 */
@Timeout(90)
class FalhasDoEnvioTest extends BaseComEvolution {

	private static final String DESTINO = "5500000000002@s.whatsapp.net";

	// port: test_envio_falho_devolve_envio_false_sem_excecao
	@ParameterizedTest
	@CsvSource({"400,true,false", "404,true,false", "302,true,false", "500,false,true", "recusada,false,true"})
	void ca08_3_falha_do_envio_classifica_recusado_e_incerto(String modo, boolean recusado, boolean incerto) {
		evo.falhar("sendtext", modo);
		var canal = canal(idPrincipal);
		long inicio = System.nanoTime();
		var ref = new Envio[1];
		assertThatCode(() -> ref[0] = enviar(canal, idPrincipal, DESTINO, "vai falhar", null)).doesNotThrowAnyException();
		var envio = ref[0];

		assertThat(envio.ok()).isFalse();
		assertThat(envio.waMsgId()).isNull();
		assertThat(envio.recusado()).as("recusado").isEqualTo(recusado);
		assertThat(envio.incerto()).as("incerto").isEqualTo(incerto);
		assertThat(envio).isEqualTo(new Envio(false, null));
		assertThat(log.tem("ERROR", "Falha ao enviar mensagem pela Evolution (instância " + principal() + ") para " + DESTINO))
				.as(log.tudo()).isTrue();
		assertThat(enviadasRegistradas(idPrincipal)).isEmpty();
		assertThat(emDuvida.quantos()).as("envios em dúvida").isEqualTo(incerto ? 1 : 0);
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, DESTINO, "vai falhar")).isEqualTo(incerto);
		// sem retry: um pedido só
		assertThat(evo.chamadas("sendtext")).hasSize(1);
		assertThat(System.nanoTime() - inicio).isLessThan(10_000_000_000L);
	}

	@Test
	void ca08_3_a_redirecao_302_nao_e_seguida() {
		evo.falhar("sendtext", "302");
		var envio = enviar(canal(idPrincipal), idPrincipal, DESTINO, "oi", null);
		assertThat(envio.recusado()).isTrue();
		assertThat(evo.chamadas("sendtext")).hasSize(1);
		assertThat(evo.pedidos()).noneMatch(p -> p.caminho().equals("/outro"));
	}

	@Test
	void ca08_3_a_falha_registra_o_envio_em_duvida_com_o_numero_o_jid_e_o_texto() {
		evo.falhar("sendtext", "500");
		autorizadaEm(idPrincipal, DESTINO);
		enviar(canal(idPrincipal), idPrincipal, DESTINO, "texto do envio em dúvida", null);
		// só casa no mesmo número, no mesmo chat e com o mesmo texto
		long beta = numeroBeta();
		assertThat(emDuvida.ecoEmDuvida(beta, DESTINO, "texto do envio em dúvida")).isFalse();
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, CLIENTE, "texto do envio em dúvida")).isFalse();
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, DESTINO, "outro texto")).isFalse();
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, DESTINO, "texto do envio em dúvida")).isTrue();
	}

	// CA08.3: o timeout de leitura é de 15 s (canal.py:30, TIMEOUT_ENVIO). Leva ~15 s de relógio real.
	@Test
	void ca08_3_timeout_de_leitura_desiste_em_15_segundos_e_o_envio_fica_em_duvida() {
		evo.falhar("sendtext", "timeout");
		long inicio = System.nanoTime();
		var envio = enviar(canal(idPrincipal), idPrincipal, DESTINO, "demora", null);
		double segundos = (System.nanoTime() - inicio) / 1e9;

		assertThat(envio.ok()).isFalse();
		assertThat(envio.incerto()).isTrue();
		assertThat(envio.recusado()).isFalse();
		assertThat(segundos).as("desiste em 15 s, antes dos 20 s da falsa").isBetween(14.0, 19.5);
		assertThat(log.tem("ERROR", "Falha ao enviar mensagem pela Evolution (instância " + principal() + ") para " + DESTINO))
				.isTrue();
		assertThat(emDuvida.quantos()).isEqualTo(1);
		assertThat(enviadasRegistradas(idPrincipal)).isEmpty();
	}

	@Test
	void ca08_3_falha_nao_deixa_lock_nem_trava_de_envio_presos() {
		evo.falhar("sendtext", "500");
		enviar(canal(idPrincipal), idPrincipal, DESTINO, "oi", null);
		assertThat(locks.quantos()).isZero();
		assertThat(travas.quantas()).isZero();
		// o envio seguinte (Evolution de volta) sai normalmente
		evo.curar("sendtext");
		assertThat(enviar(canal(idPrincipal), idPrincipal, DESTINO, "de novo", null).ok()).isTrue();
	}
}
