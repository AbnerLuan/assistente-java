package br.com.confirmia.assistente.base.equipe.cobranca.asaas;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import tools.jackson.databind.json.JsonMapper;

/** Spec A, D10 e D13, CAA.17: o status do Asaas vira o estado do pagamento e o decimal vira centavos, conferido. */
class MapaDoAsaasTest {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	@ParameterizedTest
	@CsvSource({"PENDING,pendente", "AWAITING_RISK_ANALYSIS,pendente", "CONFIRMED,pago", "RECEIVED,pago", "RECEIVED_IN_CASH,pago", "OVERDUE,atrasado",
			"REFUNDED,estornado",
			"CHARGEBACK_REQUESTED,contestado", "CHARGEBACK_DISPUTE,contestado", "AWAITING_CHARGEBACK_REVERSAL,contestado"})
	void o_mapa_de_status(String status, String estado) {
		assertThat(MapaDoAsaas.estadoDoPagamento(status)).contains(estado);
	}

	@Test
	void status_desconhecido_nao_tem_estado() {
		assertThat(MapaDoAsaas.estadoDoPagamento("STATUS_NOVO_DO_FUTURO")).isEmpty();
	}

	@ParameterizedTest
	@CsvSource({"297.00,29700", "297.1,29710", "297,29700", "0.01,1", "1e2,10000", "12.50,1250"})
	void decimal_em_centavos(String texto, long centavos) {
		assertThat(MapaDoAsaas.centavos(JSON.readTree(texto))).isEqualTo(centavos);
		assertThat(MapaDoAsaas.centavos(JSON.readTree("\"" + texto + "\""))).as("como texto").isEqualTo(centavos);
	}

	@ParameterizedTest
	@CsvSource({"297.001", "0", "-5.00", "0.001", "99999999999999999999.99", "abc", "null"})
	void valor_recusado(String texto) {
		assertThatThrownBy(() -> MapaDoAsaas.centavos(JSON.readTree(texto.equals("abc") ? "\"abc\"" : texto))).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void centavos_voltam_como_decimal_de_duas_casas() {
		assertThat(MapaDoAsaas.decimal(29_700).toPlainString()).isEqualTo("297.00");
		assertThat(MapaDoAsaas.decimal(5).toPlainString()).isEqualTo("0.05");
	}

	@Test
	void forma_de_pagamento() {
		assertThat(MapaDoAsaas.forma("CREDIT_CARD")).isEqualTo("cartao");
		assertThat(MapaDoAsaas.forma("PIX")).isEqualTo("pix");
		assertThat(MapaDoAsaas.forma("BOLETO")).isEqualTo("boleto");
		assertThat(MapaDoAsaas.forma("UNDEFINED")).isEqualTo("indefinida");
		assertThat(MapaDoAsaas.forma(null)).isEqualTo("indefinida");
	}
}
