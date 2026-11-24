package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import br.com.confirmia.assistente.base.whatsapp.Envio;
import br.com.confirmia.assistente.numeros.EvolutionFalsa;

/**
 * CA08.3, conexão recusada (httpx.ConnectError): a URL da Evolution é uma porta fechada do loopback. Falha certa, não
 * incerta: a conexão nem abriu, a mensagem não saiu, e o envio não entra nos envios em dúvida.
 */
@Timeout(60)
class ConexaoRecusadaTest extends BaseDeEnvio {

	private static final String PORTA_FECHADA = EvolutionFalsa.urlFechada();
	private static final String DESTINO = "5500000000002@s.whatsapp.net";

	@DynamicPropertySource
	static void evolutionFora(DynamicPropertyRegistry registro) {
		registro.add("assistente.evolution-url", () -> PORTA_FECHADA);
	}

	@Test
	void ca08_3_conexao_recusada_nao_e_incerta_nem_recusada_e_nao_entra_em_duvida() {
		var canal = canal(idPrincipal);
		var ref = new Envio[1];
		assertThatCode(() -> ref[0] = enviar(canal, idPrincipal, DESTINO, "sem Evolution", null)).doesNotThrowAnyException();

		assertThat(ref[0].ok()).isFalse();
		assertThat(ref[0].waMsgId()).isNull();
		assertThat(ref[0].incerto()).isFalse();
		assertThat(ref[0].recusado()).isFalse();
		assertThat(log.tem("ERROR", "Falha ao enviar mensagem pela Evolution (instância " + principal() + ") para " + DESTINO))
				.isTrue();
		assertThat(enviadasRegistradas(idPrincipal)).isEmpty();
		assertThat(emDuvida.quantos()).isZero();
		assertThat(emDuvida.ecoEmDuvida(idPrincipal, DESTINO, "sem Evolution")).isFalse();
		assertThat(locks.quantos()).isZero();
		assertThat(travas.quantas()).isZero();
	}

	@Test
	void ca08_3_conexao_recusada_em_baixar_midia_lanca_e_em_ids_do_bot_devolve_o_que_tem() {
		var canal = canal(idPrincipal);
		org.assertj.core.api.Assertions.assertThatThrownBy(() -> canal.baixarMidia(chaveDaMensagem("X")))
				.isInstanceOf(Exception.class);
		// com o telefone gravado nem consulta a Evolution
		assertThat(canal.idsDoBot()).containsExactly(JID1);
	}
}
