package br.com.confirmia.assistente.atendimento.nicho;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;

import br.com.confirmia.assistente.atendimento.ConfigDoAtendimento.Config;
import br.com.confirmia.assistente.base.equipe.ia.CamadasDaIa;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/** O WARN de "nicho sem modelo" sai no máximo uma vez por hora por número (como o aviso sem provedor), e não por pedido. */
class RegrasDoNichoAvisoTest {

	private final ListAppender<ILoggingEvent> log = new ListAppender<>();
	private final AtomicLong relogio = new AtomicLong();
	private RegrasDoNicho regras;

	@BeforeEach
	void ligar() {
		log.start();
		((Logger) LoggerFactory.getLogger(RegrasDoNicho.class)).addAppender(log);
		var camadas = mock(CamadasDaIa.class);
		when(camadas.segmentoPublicado(anyString())).thenReturn(Optional.empty());
		when(camadas.segmentoPublicado("estetica"))
				.thenReturn(Optional.of(new CamadasDaIa.ModeloDoSegmento("estetica", 1, "Estética", "regras do segmento", "i",
						"[]", "[]", "m", "{}")));
		regras = new RegrasDoNicho(new PropriedadesDoNicho(true, "classpath*:nichos"), camadas, relogio::get);
	}

	@AfterEach
	void desligar() {
		((Logger) LoggerFactory.getLogger(RegrasDoNicho.class)).detachAppender(log);
	}

	private static Config config(long numeroId, String nicho) {
		return new Config(numeroId, "ia_primeiro", null, null, 0, 0, 0, null, null, 0, 0, null, 0, null, null, null, null, null, null, null, nicho, 1, null);
	}

	@Test
	void um_warn_por_numero_por_hora_e_o_outro_numero_tem_o_seu() {
		for (int i = 0; i < 5; i++) {
			assertThat(regras.doNumero(config(1, "sumiu"))).isNull();
		}
		assertThat(log.list).hasSize(1);
		regras.doNumero(config(2, "sumiu"));
		assertThat(log.list).hasSize(2);
		relogio.addAndGet(3_599L * 1_000_000_000L);
		regras.doNumero(config(1, "sumiu"));
		assertThat(log.list).hasSize(2);
		relogio.addAndGet(2L * 1_000_000_000L);
		regras.doNumero(config(1, "sumiu"));
		assertThat(log.list).hasSize(3);
	}

	@Test
	void numero_com_modelo_nao_avisa_e_devolve_as_regras() {
		assertThat(regras.doNumero(config(1, "estetica"))).isNotBlank();
		assertThat(log.list).isEmpty();
	}
}
