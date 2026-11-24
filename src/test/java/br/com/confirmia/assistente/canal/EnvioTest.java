package br.com.confirmia.assistente.canal;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

import br.com.confirmia.assistente.base.whatsapp.Envio;

/** D4: o Envio compara só ok e waMsgId; incerto e recusado ficam fora do equals (field(compare=False) do Python). */
class EnvioTest {

	@Test
	void ca08_2_envio_compara_so_ok_e_wa_msg_id() {
		assertThat(new Envio(true, "BOT1")).isEqualTo(new Envio(true, "BOT1", true, true));
		assertThat(new Envio(false, null)).isEqualTo(new Envio(false, null, true, false));
		assertThat(new Envio(false, null, false, true)).isEqualTo(new Envio(false, null, true, false));
		assertThat(new Envio(true, "BOT1").hashCode()).isEqualTo(new Envio(true, "BOT1", true, true).hashCode());
	}

	@Test
	void ca08_2_envio_com_ok_ou_id_diferente_nao_e_igual() {
		assertThat(new Envio(true, "BOT1")).isNotEqualTo(new Envio(true, "BOT2"));
		assertThat(new Envio(true, null)).isNotEqualTo(new Envio(false, null));
		assertThat(new Envio(true, "BOT1")).isNotEqualTo(new Envio(false, "BOT1"));
	}

	@Test
	void ca08_2_os_campos_incerto_e_recusado_continuam_legiveis() {
		var e = new Envio(false, null, true, false);
		assertThat(e.ok()).isFalse();
		assertThat(e.waMsgId()).isNull();
		assertThat(e.incerto()).isTrue();
		assertThat(e.recusado()).isFalse();
		var curto = new Envio(true, "BOT9");
		assertThat(curto.incerto()).isFalse();
		assertThat(curto.recusado()).isFalse();
	}
}
