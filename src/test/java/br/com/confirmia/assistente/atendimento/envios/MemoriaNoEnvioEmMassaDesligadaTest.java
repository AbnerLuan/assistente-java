package br.com.confirmia.assistente.atendimento.envios;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/** Spec M, M3 com a chave da memória desligada (o padrão): o lote aceita o texto como sempre e o envio sai igual, com o {@code {nome}} literal. */
@Timeout(300)
class MemoriaNoEnvioEmMassaDesligadaTest extends BaseDoEnvioEmMassa {

	@Test
	void cam3_2_com_a_chave_desligada_o_texto_do_lote_sai_igual_e_nada_e_recusado() {
		semearConversa(numA, jidDe(tel(1)), "Maria", "ia");
		String texto = "Oi, {nome}! {interesse}";
		long lote = novoLote("texto", texto, "numeros", tels(1, 1));
		for (int i = 0; i < 4; i++) {
			em(300);
		}
		assertThat(estados(lote)).containsOnly("enviado");
		assertThat(textosEnviados()).containsExactly(texto);
	}
}
